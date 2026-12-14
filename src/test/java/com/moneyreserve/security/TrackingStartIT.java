package com.moneyreserve.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.moneyreserve.config.InsightsProperties;
import com.moneyreserve.repository.BiAppUserRepository;
import com.moneyreserve.repository.BiBudgetRepository;
import com.moneyreserve.repository.BiStartingPictureRepository;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.ActiveProfiles;

/**
 * Tracking start (V1.34.0): real accounting starts at the first SMS consent; bank SMS dated
 * earlier are refused; the three months before it become a one-time starting picture (summary
 * only); the first budget follows the first-month rule.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@DisplayName("Tracking start and the starting picture")
class TrackingStartIT {

  private static final String API = "/api/insights";
  private static final ZoneId COLOMBO = ZoneId.of("Asia/Colombo");

  @Autowired private TestRestTemplate rest;
  @Autowired private InsightsProperties properties;
  @Autowired private BiAppUserRepository users;
  @Autowired private BiStartingPictureRepository pictures;
  @Autowired private BiBudgetRepository budgets;
  private final ObjectMapper json = new ObjectMapper();
  private final LocalDate today = LocalDate.now(COLOMBO);

  @Autowired private com.moneyreserve.repository.BiCategoryRepository categories;

  @BeforeEach
  void on() {
    properties.setTrackingStart(true);
    if (categories.findByCodeAndIsActiveTrue(com.moneyreserve.domain.BiCategory.OTHER_CODE).isEmpty()) {
      categories.save(
          com.moneyreserve.domain.BiCategory.builder()
              .id(UUID.randomUUID())
              .code(com.moneyreserve.domain.BiCategory.OTHER_CODE)
              .nameEn("Other")
              .iconKey("other")
              .sortOrder((short) 1)
              .isActive(true)
              .createdAt(OffsetDateTime.now())
              .build());
    }
  }

  @AfterEach
  void off() {
    properties.setTrackingStart(false);
  }

  private ResponseEntity<String> call(UUID user, HttpMethod method, String path, String body) {
    HttpHeaders h = new HttpHeaders();
    h.setContentType(MediaType.APPLICATION_JSON);
    h.setBearerAuth(TestTokens.bearer(user));
    return rest.exchange(API + path, method, new HttpEntity<>(body, h), String.class);
  }

  private JsonNode data(ResponseEntity<String> r) throws Exception {
    return json.readTree(r.getBody()).path("data");
  }

  private ResponseEntity<String> grant(UUID user) {
    return call(user, HttpMethod.POST, "/consent", "{\"consentVersion\":\"1.0\",\"policyHash\":\"start\",\"channel\":\"ANDROID\"}");
  }

  private JsonNode sms(UUID user, LocalDate date) throws Exception {
    String body =
        "{\"deviceId\":\"dev-start\",\"platform\":\"ANDROID\",\"messages\":[{\"idempotencyKey\":\"sms-"
            + UUID.randomUUID().toString().substring(0, 12)
            + "\",\"bankCode\":\"7083\",\"messageType\":\"ACCOUNT_TXN\",\"parsedAt\":\"" + OffsetDateTime.now()
            + "\",\"amount\":\"1500.00\",\"currency\":\"LKR\",\"direction\":\"DEBIT\",\"merchant\":\"Keells Super\",\"txnDate\":\""
            + date + "\",\"instrumentType\":\"BANK\"}]}";
    ResponseEntity<String> r = call(user, HttpMethod.POST, "/messages/ingest", body);
    assertEquals(200, r.getStatusCode().value(), r.getBody());
    return data(r);
  }

  @Test
  @DisplayName("the first consent starts tracking today; the date is shown and never moves")
  void firstConsentStartsTracking() throws Exception {
    UUID user = UUID.randomUUID();
    JsonNode granted = data(grant(user));
    assertEquals(today.toString(), granted.path("trackingStartedOn").asText());
    assertEquals(today, users.findById(user).orElseThrow().getTrackingStartedOn());

    // Withdraw and allow again (a new phone, a reinstall): the start date stays.
    users.findById(user).ifPresent(u -> { u.setTrackingStartedOn(today.minusDays(5)); users.save(u); });
    call(user, HttpMethod.DELETE, "/consent?channel=ANDROID", null);
    grant(user);
    assertEquals(today.minusDays(5), users.findById(user).orElseThrow().getTrackingStartedOn());
    assertEquals(today.minusDays(5).toString(), data(call(user, HttpMethod.GET, "/consent", null)).path("trackingStartedOn").asText());
  }

  @Test
  @DisplayName("bank SMS dated before the start are refused (MR.ING.E.005); from the start day on they are stored")
  void cutOff() throws Exception {
    UUID user = UUID.randomUUID();
    grant(user);
    JsonNode old = sms(user, today.minusDays(3));
    assertEquals(0, old.path("accepted").asInt());
    assertEquals("REJECTED", old.path("results").get(0).path("status").asText());
    assertEquals("MR.ING.E.005", old.path("results").get(0).path("error").asText());
    assertEquals(1, sms(user, today).path("accepted").asInt());
  }

  @Test
  @DisplayName("an account that already has data gets no start date: nothing is cut off")
  void legacyAccountsKeepEverything() throws Exception {
    UUID user = UUID.randomUUID();
    properties.setTrackingStart(false);
    grant(user);
    assertEquals(1, sms(user, today.minusDays(3)).path("accepted").asInt());
    properties.setTrackingStart(true);
    call(user, HttpMethod.DELETE, "/consent?channel=ANDROID", null);
    grant(user);
    assertNull(users.findById(user).orElseThrow().getTrackingStartedOn());
    assertEquals(1, sms(user, today.minusDays(4)).path("accepted").asInt());
  }

  @Test
  @DisplayName("the starting picture is built once from the phone's figures and only the summary is kept")
  void startingPicture() throws Exception {
    UUID user = UUID.randomUUID();
    grant(user);
    LocalDate m1 = today.minusDays(40);
    String items =
        "{\"items\":["
            + item(today.minusDays(70), "40000", "DEBIT", "Keells Super")
            + "," + item(m1, "40000", "DEBIT", "Keells Super")
            + "," + item(today.minusDays(10), "40000", "DEBIT", "Keells Super")
            + "," + item(today.minusDays(200), "99999", "DEBIT", "Too old") + "]}";
    ResponseEntity<String> built = call(user, HttpMethod.POST, "/starting-picture", items);
    assertEquals(200, built.getStatusCode().value(), built.getBody());
    JsonNode p = data(built);
    assertTrue(p.path("usualSpend").asLong() > 0);
    assertTrue(p.path("suggestedBudget").isMissingNode(), "1.0.1: no suggested budget from the setup scan");
    assertEquals(4, p.path("messagesRead").asInt());
    assertTrue(pictures.findById(user).isPresent());

    // A second build (reinstall, new phone) returns the first picture unchanged.
    JsonNode again = data(call(user, HttpMethod.POST, "/starting-picture", "{\"items\":[]}"));
    assertEquals(p.path("usualSpend").asLong(), again.path("usualSpend").asLong());
    assertEquals(p.path("usualSpend").asLong(), data(call(user, HttpMethod.GET, "/starting-picture", null)).path("usualSpend").asLong());

    // The picture added no transactions.
    JsonNode ledger = data(call(user, HttpMethod.GET, "/transactions?from=" + today.minusDays(100) + "&to=" + today, null));
    assertEquals(0, ledger.path("page").path("totalElements").asInt(), ledger.toString());
  }

  @Test
  @DisplayName("no tracking start, no starting picture (409)")
  void noStartNoPicture() {
    UUID user = UUID.randomUUID();
    properties.setTrackingStart(false);
    grant(user);
    assertEquals(409, call(user, HttpMethod.POST, "/starting-picture", "{\"items\":[]}").getStatusCode().value());
  }

  @Test
  @DisplayName("first budget (1.0.1): this month reduced to the days left, next month in full, also when started from the 10th")
  void firstBudget() throws Exception {
    for (int day : new int[] {4, 20}) {
      UUID user = UUID.randomUUID();
      grant(user);
      LocalDate start = today.withDayOfMonth(Math.min(day, today.lengthOfMonth()));
      users.findById(user).ifPresent(u -> { u.setTrackingStartedOn(start); users.save(u); });
      JsonNode r = data(call(user, HttpMethod.POST, "/starting-picture/budget", "{\"monthlyBudget\":140000}"));
      long expected = Math.round(140000.0 * (start.lengthOfMonth() - start.getDayOfMonth() + 1) / start.lengthOfMonth());
      assertEquals(start.toString().substring(0, 7), r.path("month").asText(), "day " + day);
      assertEquals(expected, r.path("amount").asLong(), "day " + day);
      assertTrue(r.path("reduced").asBoolean(), "day " + day);
      assertEquals(0, budgets.findByUserIdAndPeriodStart(user, start.withDayOfMonth(1)).orElseThrow().getOverallLimit().compareTo(java.math.BigDecimal.valueOf(expected)));
      assertEquals(0, budgets.findByUserIdAndPeriodStart(user, start.plusMonths(1).withDayOfMonth(1)).orElseThrow().getOverallLimit().compareTo(java.math.BigDecimal.valueOf(140000)));
    }
  }

  @Test
  @DisplayName("first budget: a setup finished after the tracking month budgets the current month in full")
  void firstBudgetLaterMonth() throws Exception {
    UUID user = UUID.randomUUID();
    grant(user);
    LocalDate start = today.minusMonths(1).withDayOfMonth(25);
    users.findById(user).ifPresent(u -> { u.setTrackingStartedOn(start); users.save(u); });
    JsonNode r = data(call(user, HttpMethod.POST, "/starting-picture/budget", "{\"monthlyBudget\":140000}"));
    assertEquals(today.toString().substring(0, 7), r.path("month").asText());
    assertEquals(140000, r.path("amount").asLong());
    assertTrue(budgets.findByUserIdAndPeriodStart(user, start.withDayOfMonth(1)).isEmpty(), "no budget for a month already over");
  }

  private static String item(LocalDate date, String amount, String direction, String merchant) {
    return "{\"amount\":" + amount + ",\"direction\":\"" + direction + "\",\"txnDate\":\"" + date
        + "\",\"bankCode\":\"7083\",\"messageType\":\"ACCOUNT_TXN\",\"merchant\":\"" + merchant + "\"}";
  }
}
