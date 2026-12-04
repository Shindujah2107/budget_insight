package com.moneyreserve.security;

import static com.moneyreserve.security.AdminTestSupport.data;
import static com.moneyreserve.security.AdminTestSupport.json;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.moneyreserve.domain.AppRole;
import com.moneyreserve.domain.BiAppUser;
import com.moneyreserve.repository.BiAppUserRepository;
import com.moneyreserve.service.impl.PremiumEntitlements;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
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

/** Admin → Customers → Premium (V1.35.0): find by phone, grant, extend, revoke, history, entitlement. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@DisplayName("Budget Insights admin: Premium grants")
class AdminPremiumIT {

  private static final String BASE = "/api/insights/admin/premium";

  @Autowired private TestRestTemplate rest;
  @Autowired private BiAppUserRepository users;
  @Autowired private PremiumEntitlements entitlements;
  @Autowired private com.moneyreserve.repository.BiPremiumGrantRepository grants;
  @Autowired private com.moneyreserve.repository.BiPremiumGrantEventRepository events;
  private final LocalDate today = LocalDate.now(ZoneId.of("Asia/Colombo"));

  private BiAppUser customer() {
    String digits = String.format("%07d", ThreadLocalRandom.current().nextInt(10_000_000));
    return users.save(
        BiAppUser.builder()
            .id(UUID.randomUUID())
            .phone("+9477" + digits)
            .fullName("Premium Customer")
            .role(AppRole.CUSTOMER)
            .verifiedAt(OffsetDateTime.now())
            .createdAt(OffsetDateTime.now())
            .updatedAt(OffsetDateTime.now())
            .build());
  }

  private static String local(BiAppUser u) {
    return "0" + u.getPhone().substring(3);
  }

  private static String grantBody(String reason, LocalDate ends) {
    return "{\"reason\":\"" + reason + "\",\"reference\":\"BANK-REF 123\",\"endsOn\":\"" + ends + "\"}";
  }

  private static String grants(BiAppUser c) {
    return BASE + "/customers/" + c.getId() + "/grants";
  }

  @Test
  @DisplayName("grant → Premium now (and for the features); extend; revoke ends it; all in the history")
  void lifecycle() throws Exception {
    AdminTestSupport admin = new AdminTestSupport(rest, UUID.randomUUID());
    BiAppUser c = customer();

    JsonNode before = data(admin.call(HttpMethod.GET, BASE + "/customer?phone=" + local(c), null));
    assertFalse(before.path("premiumNow").asBoolean());
    assertTrue(before.path("phone").asText().contains("*"), "phone shown masked");

    ResponseEntity<String> granted = admin.call(HttpMethod.POST, grants(c), grantBody("PAYMENT_RECEIVED", today.plusDays(30)));
    assertEquals(201, granted.getStatusCode().value(), granted.getBody());
    JsonNode g = data(granted);
    assertTrue(g.path("premiumNow").asBoolean());
    assertEquals("GRANT", g.path("source").asText());
    assertEquals(today.plusDays(30).toString(), g.path("until").asText());
    assertEquals("GRANTED", g.path("history").get(0).path("action").asText());
    assertEquals("BANK-REF 123", g.path("grants").get(0).path("reference").asText());
    assertTrue(entitlements.hasPremium(c.getId(), today));
    String id = g.path("grants").get(0).path("id").asText();

    ResponseEntity<String> overlap = admin.call(HttpMethod.POST, grants(c), grantBody("TESTER", today.plusDays(10)));
    assertEquals(409, overlap.getStatusCode().value());
    assertEquals("MR.ADM.E.027", json(overlap).path("error").asText());

    JsonNode extended = data(admin.call(HttpMethod.POST, BASE + "/grants/" + id + "/extend", "{\"endsOn\":\"" + today.plusDays(90) + "\"}"));
    assertEquals(today.plusDays(90).toString(), extended.path("until").asText());
    assertEquals("EXTENDED", extended.path("history").get(0).path("action").asText());

    JsonNode listed = data(admin.call(HttpMethod.GET, BASE + "/grants", null));
    boolean found = false;
    for (JsonNode n : listed) found |= c.getId().toString().equals(n.path("ref").asText());
    assertTrue(found, "in the active list");

    JsonNode revoked = data(admin.call(HttpMethod.POST, BASE + "/grants/" + id + "/revoke", null));
    assertFalse(revoked.path("premiumNow").asBoolean());
    assertEquals("REVOKED", revoked.path("grants").get(0).path("status").asText());
    assertEquals(3, revoked.path("history").size());
    assertFalse(entitlements.hasPremium(c.getId(), today));

    ResponseEntity<String> again = admin.call(HttpMethod.POST, BASE + "/grants/" + id + "/revoke", null);
    assertEquals(409, again.getStatusCode().value());
  }

  @Test
  @DisplayName("unknown number is 404, bad dates are 422, and customers can't use it")
  void guards() throws Exception {
    AdminTestSupport admin = new AdminTestSupport(rest, UUID.randomUUID());
    ResponseEntity<String> none = admin.call(HttpMethod.GET, BASE + "/customer?phone=0700000009", null);
    assertEquals(404, none.getStatusCode().value());
    assertEquals("MR.ADM.E.025", json(none).path("error").asText());

    BiAppUser c = customer();
    ResponseEntity<String> past = admin.call(HttpMethod.POST, grants(c), grantBody("TESTER", today.minusDays(1)));
    assertEquals(422, past.getStatusCode().value());
    ResponseEntity<String> badReason = admin.call(HttpMethod.POST, grants(c), grantBody("FREE", today.plusDays(5)));
    assertTrue(badReason.getStatusCode().is4xxClientError(), badReason.getBody());

    HttpHeaders h = new HttpHeaders();
    h.setBearerAuth(TestTokens.bearer(c.getId()));
    ResponseEntity<String> asCustomer =
        rest.exchange(BASE + "/customer?phone=" + local(c), HttpMethod.GET, new HttpEntity<>(null, h), String.class);
    assertEquals(403, asCustomer.getStatusCode().value());
  }

  @Test
  @DisplayName("deleting the account (DELETE /api/auth/account) removes its Premium grants and history")
  void accountDeletionCascades() throws Exception {
    AdminTestSupport admin = new AdminTestSupport(rest, UUID.randomUUID());
    BiAppUser c = customer();
    assertEquals(201, admin.call(HttpMethod.POST, grants(c), grantBody("COMPLIMENTARY", today.plusDays(7))).getStatusCode().value());
    HttpHeaders h = new HttpHeaders();
    h.setBearerAuth(TestTokens.bearer(c.getId()));
    ResponseEntity<String> deleted =
        rest.exchange("/api/auth/account", HttpMethod.DELETE, new HttpEntity<>(null, h), String.class);
    assertEquals(200, deleted.getStatusCode().value(), deleted.getBody());
    assertTrue(grants.findAllByUserIdOrderByStartsOnDesc(c.getId()).isEmpty());
    assertTrue(events.findAllByUserIdOrderByAtDesc(c.getId()).isEmpty());
  }
}
