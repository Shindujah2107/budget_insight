package com.moneyreserve.service.calc;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

/** QA BUG-049: channel words are never a shop the customer's choice can be remembered for. */
@DisplayName("MerchantRuleMatcher.isGeneric")
class MerchantGenericTest {

  @ParameterizedTest
  @NullAndEmptySource
  @ValueSource(
      strings = {
        "Card payment", "CARD PAYMENT", "card", "Debit card", "POS", "POS/ATM", "POS / ATM",
        "POS TRX", "POS Transaction", "ATM", "ATM withdrawal", "Cash withdrawal", "CEFT Transfer",
        "Transfer", "Transfers", "Bank transfers", "Fund transfer", "Online transfer",
        "Transfer to Other Banks", "Transfer within ComBank", "SLIPS", "LankaPay", "Payment",
        "Purchase", "  ", "12345", "Service charge"
      })
  void genericWords(String merchant) {
    assertTrue(MerchantRuleMatcher.isGeneric(merchant), merchant);
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "Keells Super", "PickMe", "Uber Eats", "Cargills Food City", "Dialog", "CEB Bill",
        "Spar Kandy", "Card House Colombo", "ATM Pizza", "Transfer Café Galle"
      })
  void realShops(String merchant) {
    assertFalse(MerchantRuleMatcher.isGeneric(merchant), merchant);
  }
}
