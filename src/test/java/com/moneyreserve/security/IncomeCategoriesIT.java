package com.moneyreserve.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.moneyreserve.domain.BiCategory;
import com.moneyreserve.repository.BiCategoryRepository;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.UUID;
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
 * Income categories (V1.36.0): listed with their kind, only for money coming in (never a payment,
 * never a budget cap), and money in that the bank calls a salary lands under Salary.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@DisplayName("Income categories")
class IncomeCategoriesIT {

  @Autowired private TestRestTemplate rest;
  @Autowired private ObjectMapper objectMapper;
  @Autowired private BiCategoryRepository categories;

  private static final String TRANSACTIONS = "/api/insights/transactions";
  private final LocalDate today = LocalDate.now(ZoneId.of("Asia/Colombo"));

  private UUID salaryId;
  private UUID diningId;

  @BeforeEach
  void seedReferenceData() {
    ensure(BiCategory.OTHER_CODE, "Other", BiCategory.KIND_SPEND);
    diningId = ensure("DINING_OUT", "Dining out", BiCategory.KIND_SPEND);
    salaryId = ensure(BiCategory.SALARY_CODE, "Salary", BiCategory.KIND_INCOME);
  }

  private UUID ensure(String code, String name, String kind) {
    return categories
        .findByCodeAndIsActiveTrue(code)
        .map(BiCategory::getId)
        .orElseGet(
            () ->
                categories
                    .save(
                        BiCategory.builder()
                            .id(UUID.randomUUID())
                            .code(code)
                            .nameEn(name)
                            .iconKey("ic_" + code.toLowerCase())
                            .sortOrder((short) 1)
                            .isActive(true)
                            .kind(kind)
                            .createdAt(OffsetDateTime.now())
                            .build())
                    .getId());
  }

  private HttpEntity<String> as(UUID user, String body) {
    HttpHeaders h = new HttpHeaders();
    h.setContentType(MediaType.APPLICATION_JSON);
    h.setBearerAuth(TestTokens.bearer(user));
    return new HttpEntity<>(body, h);
  }

  private ResponseEntity<String> create(UUID user, String direction, String merchant, UUID categoryId) {
    String body =
        "{\"amount\":1500.00,\"currency\":\"LKR\",\"direction\":\""
            + direction
            + "\",\"merchant\":\""
            + merchant
            + "\",\"txnDate\":\""
            + today
            + "\""
            + (categoryId == null ? "" : ",\"categoryId\":\"" + categoryId + "\"")
            + ",\"clientRef\":\""
            + UUID.randomUUID()
            + "\"}";
    return rest.exchange(TRANSACTIONS, HttpMethod.POST, as(user, body), String.class);
  }

  private JsonNode transaction(ResponseEntity<String> r) throws Exception {
    assertTrue(r.getStatusCode().is2xxSuccessful(), r.getBody());
    return objectMapper.readTree(r.getBody()).path("data").path("transaction");
  }

  @Test
  @DisplayName("the app gets each category's kind: SPEND, or INCOME for Salary")
  void categoriesCarryKind() throws Exception {
    ResponseEntity<String> r =
        rest.exchange("/api/insights/categories", HttpMethod.GET, as(UUID.randomUUID(), null), String.class);
    assertEquals(200, r.getStatusCode().value(), r.getBody());
    boolean salary = false;
    for (JsonNode item : objectMapper.readTree(r.getBody()).path("items")) {
      String code = item.path("code").asText();
      if (BiCategory.SALARY_CODE.equals(code)) {
        salary = true;
        assertEquals("INCOME", item.path("kind").asText());
      } else if ("DINING_OUT".equals(code)) {
        assertEquals("SPEND", item.path("kind").asText());
      }
    }
    assertTrue(salary, r.getBody());
  }

  @Test
  @DisplayName("income is saved under Salary; a payment is refused an income category")
  void incomeOnlyForMoneyIn() throws Exception {
    UUID user = UUID.randomUUID();
    JsonNode income = transaction(create(user, "CREDIT", "Acme Lanka", salaryId));
    assertEquals(salaryId.toString(), income.path("categoryId").asText());

    ResponseEntity<String> payment = create(user, "DEBIT", "Acme Lanka", salaryId);
    assertEquals(400, payment.getStatusCode().value(), payment.getBody());
    assertTrue(payment.getBody().contains("MR.CAT.E.001"), payment.getBody());
  }

  @Test
  @DisplayName("a payment can't be moved to an income category; income can")
  void recategoriseRespectsDirection() throws Exception {
    UUID user = UUID.randomUUID();
    String paymentId = transaction(create(user, "DEBIT", "Pizza Hut", diningId)).path("id").asText();
    ResponseEntity<String> refused =
        rest.exchange(
            TRANSACTIONS + "/" + paymentId,
            HttpMethod.PATCH,
            as(user, "{\"categoryId\":\"" + salaryId + "\"}"),
            String.class);
    assertEquals(400, refused.getStatusCode().value(), refused.getBody());

    String incomeId = transaction(create(user, "CREDIT", "Acme Lanka", diningId)).path("id").asText();
    ResponseEntity<String> moved =
        rest.exchange(
            TRANSACTIONS + "/" + incomeId,
            HttpMethod.PATCH,
            as(user, "{\"categoryId\":\"" + salaryId + "\"}"),
            String.class);
    assertTrue(moved.getStatusCode().is2xxSuccessful(), moved.getBody());
    assertEquals(
        salaryId.toString(),
        objectMapper.readTree(moved.getBody()).path("data").path("transaction").path("categoryId").asText());
  }

  @Test
  @DisplayName("money in that says SALARY is put under Salary without the customer choosing")
  void salaryTextIsSalary() throws Exception {
    UUID user = UUID.randomUUID();
    JsonNode income = transaction(create(user, "CREDIT", "SALARY ACME LANKA PVT LTD", null));
    assertEquals(salaryId.toString(), income.path("categoryId").asText());
    JsonNode payment = transaction(create(user, "DEBIT", "SALARY ACME LANKA PVT LTD", null));
    assertTrue(!salaryId.toString().equals(payment.path("categoryId").asText()), payment.toString());
  }

  @Test
  @DisplayName("a budget cap on an income category is refused")
  void noBudgetOnIncome() {
    UUID user = UUID.randomUUID();
    rest.exchange(
        "/api/insights/consent",
        HttpMethod.POST,
        as(user, "{\"consentVersion\":\"1.0\",\"policyHash\":\"income\",\"channel\":\"ANDROID\"}"),
        String.class);
    String month = today.toString().substring(0, 7);
    ResponseEntity<String> r =
        rest.exchange(
            "/api/insights/budget",
            HttpMethod.PUT,
            as(user, "{\"period\":\"" + month + "\",\"overallLimit\":50000,"
                + "\"categoryLimits\":[{\"categoryCode\":\"SALARY\",\"limitAmount\":1000}]}"),
            String.class);
    assertEquals(400, r.getStatusCode().value(), r.getBody());
    assertTrue(r.getBody().contains("MR.CAT.E.001"), r.getBody());
  }

}
