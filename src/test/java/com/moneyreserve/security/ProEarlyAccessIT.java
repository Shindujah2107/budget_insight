package com.moneyreserve.security;

import static com.moneyreserve.security.AdminTestSupport.data;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.moneyreserve.domain.AppRole;
import com.moneyreserve.domain.BiAppUser;
import com.moneyreserve.domain.BiBudgetPolicy;
import com.moneyreserve.domain.BiPremiumGrant;
import com.moneyreserve.repository.BiAppUserRepository;
import com.moneyreserve.repository.BiBudgetPolicyRepository;
import com.moneyreserve.repository.BiPremiumGrantRepository;
import com.moneyreserve.service.impl.BudgetPolicyProvider;
import com.moneyreserve.service.impl.PremiumEntitlements;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.ActiveProfiles;

/**
 * Pro early access (V1.37.0): Admin › Budget policy can make every customer Premium through a day.
 * A draft until published, then live and in the release history; off once the day has passed or
 * the field is cleared; admin grants keep working beside it.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@DisplayName("Pro early access")
class ProEarlyAccessIT {

  private static final String POLICY =
      "{\"needsPct\":50,\"wantsPct\":30,\"savingsPct\":20,\"trailingMonths\":3,\"defaultAlertPct\":80,"
          + "\"paceTolerancePct\":0,\"alertCategoryApproaching\":true,\"alertCategoryExceeded\":true,"
          + "\"alertBudgetExceeded\":true,\"whatChanged\":true";

  @Autowired private TestRestTemplate rest;
  @Autowired private BiBudgetPolicyRepository policies;
  @Autowired private BudgetPolicyProvider provider;
  @Autowired private PremiumEntitlements entitlements;
  @Autowired private BiPremiumGrantRepository grants;
  @Autowired private BiAppUserRepository users;
  private final LocalDate today = LocalDate.now(ZoneId.of("Asia/Colombo"));

  @AfterEach
  void off() {
    policies.findById(BiBudgetPolicy.ID).ifPresent(p -> {
      p.setProEarlyAccessUntil(null);
      p.setWhatChangedOn(false);
      policies.saveAndFlush(p);
    });
    provider.evict();
  }

  private JsonNode get(UUID customer, String path) throws Exception {
    HttpHeaders h = new HttpHeaders();
    h.setBearerAuth(TestTokens.bearer(customer));
    ResponseEntity<String> r = rest.exchange("/api/insights" + path, HttpMethod.GET, new HttpEntity<>(null, h), String.class);
    assertEquals(200, r.getStatusCode().value(), r.getBody());
    return data(r);
  }

  private void publish(AdminTestSupport admin, String until) throws Exception {
    ResponseEntity<String> draft =
        admin.config(HttpMethod.PUT, "/budget-policy", POLICY + (until == null ? "" : ",\"proEarlyAccessUntil\":\"" + until + "\"") + "}");
    assertEquals(200, draft.getStatusCode().value(), draft.getBody());
    ResponseEntity<String> published = admin.publishAll();
    assertEquals(201, published.getStatusCode().value(), published.getBody());
  }

  @Test
  @DisplayName("off by default; published, every customer is Premium through the day; then off again")
  void everyoneIsProUntilTheDay() throws Exception {
    UUID customer = UUID.randomUUID();
    AdminTestSupport admin = new AdminTestSupport(rest, UUID.randomUUID());
    admin.ensureOther();
    publish(admin, null);
    assertFalse(entitlements.hasPremium(customer, today), "off by default");
    JsonNode before = get(customer, "/premium");
    assertFalse(before.path("active").asBoolean());
    assertTrue(before.path("earlyAccessUntil").isNull());
    assertFalse(get(customer, "/what-changed/availability").path("available").asBoolean());

    LocalDate until = today.plusDays(30);
    ResponseEntity<String> draft =
        admin.config(HttpMethod.PUT, "/budget-policy", POLICY + ",\"proEarlyAccessUntil\":\"" + until + "\"}");
    assertEquals(until.toString(), data(draft).path("item").path("effective").path("proEarlyAccessUntil").asText());
    assertFalse(entitlements.hasPremium(customer, today), "a draft is not live");
    int version = data(admin.publishAll()).path("version").asInt();

    assertTrue(entitlements.hasPremium(customer, today));
    assertTrue(entitlements.hasPremium(customer, until), "through the last day");
    assertFalse(entitlements.hasPremium(customer, until.plusDays(1)), "over the day after");
    JsonNode now = get(customer, "/premium");
    assertTrue(now.path("active").asBoolean());
    assertEquals(until.toString(), now.path("endsOn").asText());
    assertEquals(until.toString(), now.path("earlyAccessUntil").asText());
    assertTrue(get(customer, "/what-changed/availability").path("available").asBoolean(), "Premium features open");
    String diff = data(admin.config(HttpMethod.GET, "/releases/" + version, null)).path("diff").toString();
    assertTrue(diff.contains("proEarlyAccessUntil"), "in the release history: " + diff);

    publish(admin, null);
    assertFalse(entitlements.hasPremium(customer, today), "cleared: off");
    assertFalse(get(customer, "/premium").path("active").asBoolean());
  }

  @Test
  @DisplayName("a past day is off; a customer's own grant still counts during and after early access")
  void pastDayAndGrants() throws Exception {
    AdminTestSupport admin = new AdminTestSupport(rest, UUID.randomUUID());
    admin.ensureOther();
    publish(admin, today.minusDays(1).toString());
    UUID customer = UUID.randomUUID();
    assertFalse(entitlements.hasPremium(customer, today), "ended yesterday");
    assertTrue(get(customer, "/premium").path("earlyAccessUntil").isNull());

    publish(admin, today.plusDays(10).toString());
    String digits = String.format("%07d", java.util.concurrent.ThreadLocalRandom.current().nextInt(10_000_000));
    UUID granted =
        users.save(
                BiAppUser.builder()
                    .id(UUID.randomUUID())
                    .phone("+9476" + digits)
                    .fullName("Early Access Customer")
                    .role(AppRole.CUSTOMER)
                    .verifiedAt(OffsetDateTime.now())
                    .createdAt(OffsetDateTime.now())
                    .updatedAt(OffsetDateTime.now())
                    .build())
            .getId();
    grants.saveAndFlush(
        BiPremiumGrant.builder()
            .id(UUID.randomUUID())
            .userId(granted)
            .startsOn(today.minusDays(1))
            .endsOn(today.plusDays(60))
            .reason("TESTER")
            .createdAt(OffsetDateTime.now())
            .createdBy(UUID.randomUUID())
            .build());
    JsonNode both = get(granted, "/premium");
    assertEquals(today.plusDays(60).toString(), both.path("endsOn").asText(), "the grant's own end");
    assertEquals(today.plusDays(10).toString(), both.path("earlyAccessUntil").asText());
    assertTrue(entitlements.hasPremium(granted, today.plusDays(30)), "after early access, the grant still counts");
    assertFalse(entitlements.hasPremium(customer, today.plusDays(30)));
  }
}
