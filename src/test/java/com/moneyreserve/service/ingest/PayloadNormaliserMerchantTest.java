package com.moneyreserve.service.ingest;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class PayloadNormaliserMerchantTest {

  @Test
  @DisplayName("QA BUG-005: a channel word in the merchant slot is stored as Card payment")
  void channelWordsAreNotShops() {
    assertEquals("Card payment", PayloadNormaliser.merchant("POS"));
    assertEquals("Card payment", PayloadNormaliser.merchant(" pos / atm "));
    assertEquals("Card payment", PayloadNormaliser.merchant("POS TRX"));
    assertEquals("Keells Super", PayloadNormaliser.merchant(" Keells Super "));
    assertEquals("POS MALL", PayloadNormaliser.merchant("POS MALL"));
    assertNull(PayloadNormaliser.merchant("  "));
  }
}
