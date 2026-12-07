package com.moneyreserve.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.moneyreserve.config.InsightsProperties;
import com.moneyreserve.domain.BiBudget;
import com.moneyreserve.domain.BiBudgetCategoryLimit;
import com.moneyreserve.domain.BiCategory;
import com.moneyreserve.domain.BiStartingPicture;
import com.moneyreserve.repository.BiAppUserRepository;
import com.moneyreserve.repository.BiBudgetCategoryLimitRepository;
import com.moneyreserve.repository.BiBudgetRepository;
import com.moneyreserve.repository.BiCategoryRepository;
import com.moneyreserve.repository.BiStartingPictureRepository;
import com.moneyreserve.repository.BiTransactionRepository;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.YearMonth;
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
 * The month plan (V1.35.0): history from the ledger only (the setup scan is ignored), the one rule for the
 * total and the category limits, last month at a glance, and limits on the first budget.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@DisplayName("Budget plan for a new month")
class BudgetPlanIT {

  private static final ZoneId COLOMBO = ZoneId.of("Asia/Colombo");

  @Autowired private TestRestTemplate rest;
  @Autowired private InsightsProperties properties;
  @Autowired private BiAppUserRepository users;
  @Autowired private BiCategoryRepository categories;
  @Autowired private BiBudgetRepository budgets;
  @Autowired private BiBudgetCategoryLimitRepository limits;
  @Autowired private BiStartingPictureRepository pictures;
  @Autowired private BiTransactionRepository transactions;
  private final ObjectMapper json = new ObjectMapper();
  private final YearMonth now = YearMonth.now(COLOMBO);

  @BeforeEach
  void on() {
    properties.setTrackingStart(true);
    category(BiCategory.OTHER_CODE, "Other");
    category("GROCERIES", "Groceries");
    category("DINING_OUT", "Dining out");
  }

  @AfterEach
  void off() {
    properties.setTrackingStart(false);
  }

  private BiCategory category(String code, String name) {
    return categories
        .findByCodeAndIsActiveTrue(code)
        .orElseGet(
            () ->
                categories.save(
                    BiCategory.builder()
                        .id(UUID.randomUUID())
                        .code(code)
                        .nameEn(name)
                        .iconKey("other")
                        .sortOrder((short) 1)
                        .isActive(true)
                        .createdAt(OffsetDateTime.now())
                        .build()));
  }

  private ResponseEntity<String> call(UUID user, HttpMethod method, String path, String body) {
    HttpHeaders h = new HttpHeaders();
    h.setContentType(MediaType.APPLICATION_JSON);
    h.setBearerAuth(TestTokens.bearer(user));
    return rest.exchange("/api/insights" + path, method, new HttpEntity<>(body, h), String.class);
  }

  private JsonNode data(ResponseEntity<String> r) throws Exception {
    assertEquals(200, r.getStatusCode().value(), r.getBody());
    return json.readTree(r.getBody()).path("data");
  }

  private void grant(UUID user) {
    call(user, HttpMethod.POST, "/consent", "{\"consentVersion\":\"1.0\",\"policyHash\":\"plan\",\"channel\":\"ANDROID\"}");
  }

  private void startOn(UUID user, LocalDate start) {
    users.findById(user).ifPresent(u -> { u.setTrackingStartedOn(start); users.save(u); });
  }

  private static String month(YearMonth m, long spent, long groceries, long dining) {
    return "{\"month\":\"" + m + "\",\"spent\":" + spent + ",\"income\":0,\"categories\":{\"GROCERIES\":" + groceries
        + ",\"DINING_OUT\":" + dining + ",\"OTHER\":" + (spent - groceries - dining) + "}}";
  }

  @Test
  @DisplayName("history: tracked months only; the setup scan's months are ignored; one month is used as it is")
  void planFromLedgerAndPicture() throws Exception {
    UUID user = UUID.randomUUID();
    grant(user);
    YearMonth last = now.minusMonths(1);
    startOn(user, last.atDay(1));

    // The starting picture: summary figures only, two months before the start.
    String summary =
        "{\"trackingStartedOn\":\"" + last.atDay(1) + "\",\"periodFrom\":\"" + last.atDay(1).minusDays(92)
            + "\",\"periodTo\":\"" + last.atDay(1).minusDays(1) + "\",\"months\":["
            + month(now.minusMonths(3), 100000, 30000, 10000) + "," + month(now.minusMonths(2), 120000, 32000, 12000)
            + "],\"usualSpend\":110000,\"usualIncome\":0,\"topCategories\":[],\"bills\":[],\"ownMoves\":0,\"messagesRead\":40,"
            + "\"firstBudgetMonth\":\"" + last + "\",\"firstMonthReduced\":true}";
    pictures.save(
        BiStartingPicture.builder()
            .userId(user)
            .builtAt(OffsetDateTime.now())
            .periodFrom(last.atDay(1).minusDays(92))
            .periodTo(last.atDay(1).minusDays(1))
            .summary(summary)
            .build());

    // Last month, tracked: one grocery payment of 40,000 against a budget of 50,000 with a 10,000 grocery limit.
    String sms =
        "{\"deviceId\":\"dev-plan\",\"platform\":\"ANDROID\",\"messages\":[{\"idempotencyKey\":\"plan-"
            + UUID.randomUUID().toString().substring(0, 12)
            + "\",\"bankCode\":\"7083\",\"messageType\":\"ACCOUNT_TXN\",\"parsedAt\":\"" + OffsetDateTime.now()
            + "\",\"amount\":\"40000.00\",\"currency\":\"LKR\",\"direction\":\"DEBIT\",\"merchant\":\"Keells Super\",\"txnDate\":\""
            + last.atDay(5) + "\",\"instrumentType\":\"BANK\"}]}";
    assertEquals(1, data(call(user, HttpMethod.POST, "/messages/ingest", sms)).path("accepted").asInt());
    UUID groceries = category("GROCERIES", "Groceries").getId();
    transactions.findAll().stream()
        .filter(t -> user.equals(t.getUserId()))
        .forEach(t -> { t.setCategoryId(groceries); transactions.save(t); });
    BiBudget budget =
        budgets.save(
            BiBudget.builder()
                .id(UUID.randomUUID())
                .userId(user)
                .periodStart(last.atDay(1))
                .periodEnd(last.atEndOfMonth())
                .overallLimit(BigDecimal.valueOf(50000))
                .currency("LKR")
                .createdAt(OffsetDateTime.now())
                .updatedAt(OffsetDateTime.now())
                .build());
    limits.save(
        BiBudgetCategoryLimit.builder()
            .id(UUID.randomUUID())
            .budgetId(budget.getId())
            .categoryId(groceries)
            .limitAmount(BigDecimal.valueOf(10000))
            .alertThresholdPct((short) 80)
            .createdAt(OffsetDateTime.now())
            .updatedAt(OffsetDateTime.now())
            .build());

    JsonNode plan = data(call(user, HttpMethod.GET, "/budget/plan?period=" + now, null));
    assertEquals(now.toString(), plan.path("period").asText());
    assertFalse(plan.path("budgetSet").asBoolean());
    // The two starting-picture months (100,000 and 120,000) are left out: only last month counts.
    assertEquals(1, plan.path("basis").size(), plan.toString());
    assertEquals("TRACKED", plan.path("basis").get(0).path("source").asText());
    // One tracked month: its actual spending, rounded to the nearest 5,000.
    assertEquals(40000, plan.path("suggestedTotal").asLong());

    JsonNode previous = plan.path("previous");
    assertEquals(last.toString(), previous.path("period").asText());
    assertEquals(50000, previous.path("budget").asLong());
    assertEquals(40000, previous.path("spent").asLong());
    assertTrue(previous.path("limits").get(0).path("over").asBoolean());

    JsonNode rows = plan.path("limits");
    assertEquals("GROCERIES", rows.get(0).path("code").asText());
    assertTrue(rows.get(0).path("selected").asBoolean(), "had a limit last month: pre-ticked");
    // Over last month, so it starts with the suggestion: last month's 40,000 + 10% = 44,000.
    assertEquals(44000, rows.get(0).path("amount").asLong());
    assertEquals(10000, rows.get(0).path("lastLimit").asLong());
    // Dining out was only in the setup scan: no suggestion from it.
    for (JsonNode r : rows) assertFalse("DINING_OUT".equals(r.path("code").asText()), "scan-only category: " + plan);
    for (JsonNode r : rows) assertFalse("OTHER".equals(r.path("code").asText()), "no limit suggested for Other");
  }

  private void spend(UUID user, LocalDate day, long amount) throws Exception {
    String sms =
        "{\"deviceId\":\"dev-plan\",\"platform\":\"ANDROID\",\"messages\":[{\"idempotencyKey\":\"plan-"
            + UUID.randomUUID().toString().substring(0, 12)
            + "\",\"bankCode\":\"7083\",\"messageType\":\"ACCOUNT_TXN\",\"parsedAt\":\"" + OffsetDateTime.now()
            + "\",\"amount\":\"" + amount + ".00\",\"currency\":\"LKR\",\"direction\":\"DEBIT\",\"merchant\":\"Keells Super\",\"txnDate\":\""
            + day + "\",\"instrumentType\":\"BANK\"}]}";
    assertEquals(1, data(call(user, HttpMethod.POST, "/messages/ingest", sms)).path("accepted").asInt());
  }

  @Test
  @DisplayName("two tracked months: the median, for the total and per category")
  void planFromTwoTrackedMonths() throws Exception {
    UUID user = UUID.randomUUID();
    grant(user);
    startOn(user, now.minusMonths(2).atDay(1));
    spend(user, now.minusMonths(2).atDay(5), 30000);
    spend(user, now.minusMonths(1).atDay(5), 50000);
    UUID groceries = category("GROCERIES", "Groceries").getId();
    transactions.findAll().stream()
        .filter(t -> user.equals(t.getUserId()))
        .forEach(t -> { t.setCategoryId(groceries); transactions.save(t); });

    JsonNode plan = data(call(user, HttpMethod.GET, "/budget/plan?period=" + now, null));
    assertEquals(2, plan.path("basis").size(), plan.toString());
    // Median of 30,000 and 50,000 = 40,000.
    assertEquals(40000, plan.path("suggestedTotal").asLong());
    JsonNode rows = plan.path("limits");
    assertEquals("GROCERIES", rows.get(0).path("code").asText());
    // Median 40,000 + 10% = 44,000.
    assertEquals(44000, rows.get(0).path("amount").asLong());
  }

  @Test
  @DisplayName("keep last month's budget (the reminder's one-tap Keep): target and category limits copied")
  void keepLastMonth() throws Exception {
    UUID user = UUID.randomUUID();
    grant(user);
    YearMonth last = now.minusMonths(1);
    startOn(user, last.atDay(1));
    UUID groceries = category("GROCERIES", "Groceries").getId();
    BiBudget budget =
        budgets.save(
            BiBudget.builder()
                .id(UUID.randomUUID())
                .userId(user)
                .periodStart(last.atDay(1))
                .periodEnd(last.atEndOfMonth())
                .overallLimit(BigDecimal.valueOf(50000))
                .currency("LKR")
                .createdAt(OffsetDateTime.now())
                .updatedAt(OffsetDateTime.now())
                .build());
    limits.save(
        BiBudgetCategoryLimit.builder()
            .id(UUID.randomUUID())
            .budgetId(budget.getId())
            .categoryId(groceries)
            .limitAmount(BigDecimal.valueOf(10000))
            .alertThresholdPct((short) 80)
            .createdAt(OffsetDateTime.now())
            .updatedAt(OffsetDateTime.now())
            .build());
    assertFalse(data(call(user, HttpMethod.GET, "/budget/plan?period=" + now, null)).path("budgetSet").asBoolean());

    JsonNode kept = data(call(user, HttpMethod.PUT, "/budget", "{\"period\":\"" + now + "\",\"rollForward\":true}"));
    assertTrue(kept.path("budgetSet").asBoolean(), kept.toString());
    assertEquals(0, new BigDecimal(kept.path("overallLimit").asText()).compareTo(BigDecimal.valueOf(50000)));
    assertEquals(1, kept.path("categoryLimits").size(), kept.toString());
    assertEquals("GROCERIES", kept.path("categoryLimits").get(0).path("categoryCode").asText());
    assertEquals(0, new BigDecimal(kept.path("categoryLimits").get(0).path("limitAmount").asText()).compareTo(BigDecimal.valueOf(10000)));

    // The month now has a budget, so the reminders stop; last month is untouched.
    assertTrue(data(call(user, HttpMethod.GET, "/budget/plan?period=" + now, null)).path("budgetSet").asBoolean());
    assertEquals(1, limits.findAllByBudgetId(budget.getId()).size());
  }

  @Test
  @DisplayName("too little history: no suggested total; the month being planned may already have a budget")
  void tooLittleHistory() throws Exception {
    UUID user = UUID.randomUUID();
    grant(user);
    JsonNode plan = data(call(user, HttpMethod.GET, "/budget/plan?period=" + now.plusMonths(1), null));
    assertTrue(plan.path("suggestedTotal").isMissingNode() || plan.path("suggestedTotal").isNull(), plan.toString());
    assertEquals(0, plan.path("limits").size());
  }

  @Test
  @DisplayName("first budget with category limits: the reduced first month scales them, the next is in full")
  void firstBudgetWithLimits() throws Exception {
    UUID user = UUID.randomUUID();
    grant(user);
    LocalDate start = now.atDay(4);
    startOn(user, start);
    data(call(user, HttpMethod.POST, "/starting-picture/budget",
        "{\"monthlyBudget\":140000,\"categoryLimits\":[{\"categoryCode\":\"GROCERIES\",\"limitAmount\":31000}]}"));
    UUID groceries = category("GROCERIES", "Groceries").getId();
    BiBudget first = budgets.findByUserIdAndPeriodStart(user, now.atDay(1)).orElseThrow();
    BiBudget next = budgets.findByUserIdAndPeriodStart(user, now.plusMonths(1).atDay(1)).orElseThrow();
    long reduced = Math.round(31000.0 * (start.lengthOfMonth() - 3) / start.lengthOfMonth());
    assertEquals(0, limits.findAllByBudgetId(first.getId()).stream().filter(l -> l.getCategoryId().equals(groceries)).findFirst().orElseThrow().getLimitAmount().compareTo(BigDecimal.valueOf(reduced)));
    assertEquals(0, limits.findAllByBudgetId(next.getId()).get(0).getLimitAmount().compareTo(BigDecimal.valueOf(31000)));
  }
}
