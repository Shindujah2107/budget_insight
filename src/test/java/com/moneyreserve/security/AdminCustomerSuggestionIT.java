package com.moneyreserve.security;

import static com.moneyreserve.security.AdminTestSupport.data;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

import com.fasterxml.jackson.databind.JsonNode;
import com.moneyreserve.config.InsightsProperties;
import com.moneyreserve.domain.BiCategory;
import com.moneyreserve.domain.BiUserMerchantCategory;
import com.moneyreserve.repository.BiCategoryRepository;
import com.moneyreserve.repository.BiUserMerchantCategoryRepository;
import java.time.OffsetDateTime;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpMethod;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.ActiveProfiles;

/**
 * "Suggested by customers" (V1.35.0): the admin sees shops customers categorised themselves, with
 * the majority choice, only past the privacy threshold, and nothing changes until a rule is made.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@DisplayName("Budget Insights admin: suggestions from customers' own shop choices")
class AdminCustomerSuggestionIT {

  @Autowired private TestRestTemplate rest;
  @Autowired private BiCategoryRepository categories;
  @Autowired private BiUserMerchantCategoryRepository choices;
  @Autowired private InsightsProperties properties;

  @AfterEach
  void reset() {
    properties.getAdmin().setMerchantMinCustomers(5);
    properties.getAdmin().setLowMerchantThresholdAllowed(false);
  }

  private BiCategory category(String code) {
    return categories
        .findByCodeAndIsActiveTrue(code)
        .orElseGet(
            () ->
                categories.save(
                    BiCategory.builder()
                        .id(UUID.randomUUID())
                        .code(code)
                        .nameEn(code.charAt(0) + code.substring(1).toLowerCase())
                        .iconKey("ic_shopping")
                        .sortOrder((short) 30)
                        .isActive(true)
                        .createdAt(OffsetDateTime.now())
                        .build()));
  }

  private void choose(String merchant, BiCategory category, int customers) {
    for (int i = 0; i < customers; i++) {
      choices.save(
          BiUserMerchantCategory.builder()
              .id(UUID.randomUUID())
              .userId(UUID.randomUUID())
              .merchantKey(merchant)
              .categoryId(category.getId())
              .createdAt(OffsetDateTime.now())
              .updatedAt(OffsetDateTime.now())
              .build());
    }
  }

  private JsonNode find(JsonNode list, String merchant) {
    for (JsonNode n : list) if (merchant.equals(n.path("merchant").asText())) return n;
    return null;
  }

  @Test
  @DisplayName("a majority of at least k customers becomes a suggestion with counts; fewer stay hidden")
  void majoritySuggestion() throws Exception {
    AdminTestSupport admin = new AdminTestSupport(rest, UUID.randomUUID());
    admin.ensureOther();
    BiCategory shopping = category("SUGG_SHOP");
    BiCategory groceries = category("SUGG_GROC");
    String popular = "PAYHERE*SHOP" + System.nanoTime();
    String rare = "SMALL STORE " + System.nanoTime();
    String split = "SPLIT MART " + System.nanoTime();
    choose(popular, shopping, 5);
    choose(popular, groceries, 1);
    choose(rare, shopping, 4);
    choose(split, shopping, 3);
    choose(split, groceries, 3);

    ResponseEntity<String> r = admin.config(HttpMethod.GET, "/merchant-rules/customer-suggestions?limit=200", null);
    assertEquals(200, r.getStatusCode().value(), r.getBody());
    JsonNode list = data(r);
    JsonNode hit = find(list, popular);
    assertNotNull(hit, list.toString());
    assertEquals("SUGG_SHOP", hit.path("categoryCode").asText());
    assertEquals(5, hit.path("agreeing").asInt());
    assertEquals(6, hit.path("choosing").asInt());
    assertEquals("OTHER", hit.path("nowCategory").asText());
    assertNull(find(list, rare), "fewer than 5 customers: the name is not shown at all");
    assertNull(find(list, split), "no majority: no suggestion");
    assertFalse(r.getBody().contains("userId"), "no user ids");
  }

  @Test
  @DisplayName("a test server can lower the threshold, but only when explicitly allowed")
  void testServerThreshold() throws Exception {
    AdminTestSupport admin = new AdminTestSupport(rest, UUID.randomUUID());
    admin.ensureOther();
    BiCategory shopping = category("SUGG_SHOP");
    String mine = "MY LOCAL SHOP " + System.nanoTime();
    choose(mine, shopping, 1);

    properties.getAdmin().setMerchantMinCustomers(1);
    assertNull(find(data(admin.config(HttpMethod.GET, "/merchant-rules/customer-suggestions?limit=200", null)), mine), "floor of 5 without the switch");
    properties.getAdmin().setLowMerchantThresholdAllowed(true);
    assertNotNull(find(data(admin.config(HttpMethod.GET, "/merchant-rules/customer-suggestions?limit=200", null)), mine));
  }
}
