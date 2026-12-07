package com.moneyreserve.service.impl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("The one budget suggestion rule (V1.35.0)")
class BudgetRuleTest {

  private static List<BigDecimal> of(long... values) {
    return java.util.Arrays.stream(values).mapToObj(BigDecimal::valueOf).toList();
  }

  @Test
  @DisplayName("total: the median month, so one big month does not push it up; nearest 5,000")
  void totalIsTheMedian() {
    assertEquals(BigDecimal.valueOf(105000), BudgetRule.total(of(95000, 180000, 105000), BigDecimal.ZERO));
    assertEquals(BigDecimal.valueOf(140000), BudgetRule.total(of(138900, 145200, 132400), null));
    assertEquals(BigDecimal.valueOf(145000), BudgetRule.total(of(142600, 143000), null), "two months: their mean");
  }

  @Test
  @DisplayName("total: fewer than two months with spending → no suggestion")
  void totalNeedsHistory() {
    assertNull(BudgetRule.total(of(120000), null));
    assertNull(BudgetRule.total(of(0, 0, 120000), null));
    assertNull(BudgetRule.total(List.of(), null));
  }

  @Test
  @DisplayName("total: never below the bills found, rounded up to 5,000")
  void totalNotBelowBills() {
    assertEquals(BigDecimal.valueOf(50000), BudgetRule.total(of(30000, 32000), BigDecimal.valueOf(46200)));
    assertEquals(BigDecimal.valueOf(5000), BudgetRule.total(of(1200, 1500), null), "at least one step");
  }

  @Test
  @DisplayName("category: median +10%, rounded up to 500; once is not a habit")
  void caps() {
    assertEquals(BigDecimal.valueOf(33000), BudgetRule.cap(of(30000, 28600, 31000)));
    assertEquals(BigDecimal.valueOf(7000), BudgetRule.cap(of(5000, 80000, 6000)), "the laptop month is ignored");
    assertEquals(BigDecimal.valueOf(4500), BudgetRule.cap(of(0, 4000, 5000)), "a month without it counts as zero");
    assertNull(BudgetRule.cap(of(0, 80000, 0)));
  }

  @Test
  @DisplayName("month plan, one tracked month (minMonths 1): that month as it is; still nothing without spending")
  void oneTrackedMonth() {
    assertEquals(BigDecimal.valueOf(25000), BudgetRule.total(of(23400), null, 1));
    assertEquals(BigDecimal.valueOf(30000), BudgetRule.total(of(23400), BigDecimal.valueOf(27100), 1), "not below bills");
    assertNull(BudgetRule.total(of(0), null, 1));
    assertNull(BudgetRule.total(List.of(), null, 1));
    assertEquals(BigDecimal.valueOf(9000), BudgetRule.cap(of(8000), 1), "8,000 + 10% = 8,800 → 9,000");
    assertNull(BudgetRule.cap(of(0), 1));
    assertNull(BudgetRule.cap(of(0, 80000, 0), 1), "once in three months is still not a habit");
  }
}
