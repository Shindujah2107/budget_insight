package com.moneyreserve.service.impl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.moneyreserve.dto.StartingPicture;
import com.moneyreserve.dto.StartingPictureRequest;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("Starting picture (V1.34.0): the usual month before tracking started")
class StartingPictureServiceTest {

  private static final LocalDate START = LocalDate.of(2026, 11, 30);

  private static StartingPictureRequest.Item out(String date, String amount, String merchant) {
    return new StartingPictureRequest.Item(new BigDecimal(amount), "DEBIT", LocalDate.parse(date), "7083", "CARD_PURCHASE", merchant);
  }

  private static StartingPictureRequest.Item in(String date, String amount, String bank, String type) {
    return new StartingPictureRequest.Item(new BigDecimal(amount), "CREDIT", LocalDate.parse(date), bank, type, "Salary");
  }

  /** Groceries unless the merchant says ATM (cash) or Uber (transport). */
  private static final StartingPictureService.Categoriser CATS =
      item -> {
        String m = item.merchant() == null ? "" : item.merchant();
        if (m.contains("ATM")) return new StartingPictureService.CategoryRef("CASH_WITHDRAWAL", "Cash withdrawal");
        if (m.contains("Uber")) return new StartingPictureService.CategoryRef("TRANSPORT", "Transport");
        return new StartingPictureService.CategoryRef("GROCERIES", "Groceries");
      };

  @Test
  @DisplayName("months with at least 20 days in the 92-day window count: Sep, Oct, Nov for a 30 Nov start")
  void countedMonths() {
    List<YearMonth> m = StartingPictureService.countedMonths(START.minusDays(92), START.minusDays(1));
    assertEquals(List.of(YearMonth.of(2026, 9), YearMonth.of(2026, 10), YearMonth.of(2026, 11)), m);
  }

  @Test
  @DisplayName("spending leaves out cash withdrawals and moves between own banks; income leaves out refunds")
  void spendingRules() {
    List<StartingPictureRequest.Item> items = new ArrayList<>();
    items.add(out("2026-09-10", "30000", "Keells"));
    items.add(out("2026-10-10", "30000", "Keells"));
    items.add(out("2026-11-10", "30000", "Keells"));
    items.add(out("2026-10-12", "15000", "Uber Lanka"));
    items.add(out("2026-10-15", "20000", "ATM Colombo"));
    // A move between own accounts: out of 7083, into 7278 the same day.
    items.add(out("2026-11-02", "50000", "Online transfer"));
    items.add(in("2026-11-02", "50000", "7278", "ACCOUNT_TXN"));
    items.add(in("2026-11-25", "210000", "7083", "SALARY"));
    items.add(in("2026-11-20", "4000", "7083", "CARD_REFUND"));
    // Outside the window: ignored.
    items.add(out("2026-11-30", "99999", "Keells"));
    items.add(out("2026-08-01", "99999", "Keells"));

    StartingPicture p = StartingPictureService.compute(START, items, List.of(), CATS);

    assertEquals(3, p.months().size());
    assertEquals(new BigDecimal("30000"), p.months().get(0).spent());
    assertEquals(new BigDecimal("45000"), p.months().get(1).spent(), "cash withdrawal not counted");
    assertEquals(new BigDecimal("30000"), p.months().get(2).spent(), "own move not counted");
    assertEquals(new BigDecimal("210000"), p.months().get(2).income(), "refund and own move not income");
    assertEquals(1, p.ownMoves());
    assertEquals(new BigDecimal("30000"), p.usualSpend(), "the median month, not the average");
    assertEquals(new BigDecimal("15000"), p.months().get(1).categories().get("TRANSPORT"), "spend per category kept per month");
    assertEquals(new BigDecimal("70000"), p.usualIncome());
    assertEquals("GROCERIES", p.topCategories().get(0).code());
    assertEquals(new BigDecimal("30000"), p.topCategories().get(0).monthly());
    assertEquals("TRANSPORT", p.topCategories().get(1).code());
    assertEquals(11, p.messagesRead());
  }

  @Test
  @DisplayName("suggested budget (1.0.1, tester feedback): none from the setup scan, however much history; usual spend still shown")
  void noSuggestedBudget() {
    List<StartingPictureRequest.Item> items = new ArrayList<>();
    items.add(out("2026-09-10", "95000", "Keells"));
    items.add(out("2026-10-10", "180000", "Keells"));
    items.add(out("2026-11-10", "103000", "Keells"));
    StartingPicture p = StartingPictureService.compute(START, items, List.of(), CATS);
    assertNull(p.suggestedBudget());
    assertNull(p.firstMonthAmount());
    assertEquals(new BigDecimal("103000"), p.usualSpend());
  }

  @Test
  @DisplayName("first month (1.0.1): from the 10th too, that month reduced to the days left")
  void firstMonthFromTenth() {
    List<StartingPictureRequest.Item> items = List.of(out("2026-10-10", "142300", "Keells"), out("2026-11-10", "142300", "Keells"));
    LocalDate start = LocalDate.of(2026, 12, 14);
    StartingPicture p = StartingPictureService.compute(start, items, List.of(), CATS);
    assertEquals("2026-12", p.firstBudgetMonth());
    assertTrue(p.firstMonthReduced());
    // 18 of 31 days left: 140,000 × 18 / 31 = 81,290.
    assertEquals(new BigDecimal("81290"), StartingPictureService.reducedAmount(new BigDecimal("140000"), start));
  }

  @Test
  @DisplayName("budget start: the tracking start in its own month, the 1st of a later month")
  void budgetStart() {
    LocalDate start = LocalDate.of(2026, 11, 28);
    assertEquals(start, StartingPictureService.budgetStart(start, LocalDate.of(2026, 11, 30)));
    assertEquals(LocalDate.of(2026, 12, 1), StartingPictureService.budgetStart(start, LocalDate.of(2026, 12, 3)));
  }

  @Test
  @DisplayName("first month: before the 10th, that month reduced to the days left (start day included)")
  void firstMonthBeforeTenth() {
    LocalDate start = LocalDate.of(2026, 12, 4);
    List<StartingPictureRequest.Item> items = List.of(out("2026-10-10", "150000", "Keells"), out("2026-11-10", "150000", "Keells"));
    StartingPicture p = StartingPictureService.compute(start, items, List.of(), CATS);
    assertEquals("2026-12", p.firstBudgetMonth());
    assertTrue(p.firstMonthReduced());
    // 28 of 31 days left: 150,000 × 28 / 31 = 135,484.
    assertEquals(new BigDecimal("135484"), StartingPictureService.reducedAmount(new BigDecimal("150000"), start));
  }

  @Test
  @DisplayName("no bank SMS at all: an empty picture without a suggested budget")
  void empty() {
    StartingPicture p = StartingPictureService.compute(START, List.of(), List.of(), CATS);
    assertEquals(BigDecimal.ZERO, p.usualSpend());
    assertNull(p.suggestedBudget());
    assertTrue(p.bills().isEmpty());
    assertTrue(p.topCategories().isEmpty());
  }

  @Test
  @DisplayName("QA BUG-003 / 1.0.1: a stored picture is read with the median and without its old suggestion")
  void storedMeanIsReadWithTheMedian() {
    List<StartingPicture.Month> months =
        List.of(
            new StartingPicture.Month("2026-09", new BigDecimal("134548"), BigDecimal.ZERO),
            new StartingPicture.Month("2026-10", new BigDecimal("25578"), BigDecimal.ZERO),
            new StartingPicture.Month("2026-11", new BigDecimal("45282"), BigDecimal.ZERO));
    StartingPicture stored =
        new StartingPicture(
            LocalDate.of(2026, 12, 1), LocalDate.of(2026, 8, 31), LocalDate.of(2026, 11, 30), months,
            new BigDecimal("68469"), BigDecimal.ZERO, List.of(), List.of(), 0, 10,
            new BigDecimal("65000"), "2026-12", true, new BigDecimal("60000"));
    StartingPicture read = StartingPictureService.withCurrentRule(stored);
    assertEquals(0, new BigDecimal("45282").compareTo(read.usualSpend()));
    assertNull(read.suggestedBudget(), "no suggestion from the setup scan, also for pictures stored with one");
    assertNull(read.firstMonthAmount());
  }

  @Test
  @DisplayName("Where it usually goes: top 3 real categories; transfers left out, unsorted on its own line")
  void whereItGoesLeavesOutTransfersAndUnsorted() {
    java.util.Map<String, BigDecimal> totals = new java.util.HashMap<>();
    totals.put("TRANSFERS", new BigDecimal("115809"));
    totals.put("OTHER", new BigDecimal("89598"));
    totals.put("GROCERIES", new BigDecimal("30000"));
    totals.put("DINING_OUT", new BigDecimal("9000"));
    totals.put("TRANSPORT", new BigDecimal("12000"));
    totals.put("UTILITIES", new BigDecimal("6000"));
    List<StartingPicture.Category> top =
        StartingPictureService.whereItGoes(totals, java.util.Map.of("GROCERIES", "Groceries"), 3);
    assertEquals(List.of("GROCERIES", "TRANSPORT", "DINING_OUT"), top.stream().map(StartingPicture.Category::code).toList());
    assertEquals(new BigDecimal("10000"), top.get(0).monthly(), "a month's average");
    assertEquals("TRANSPORT", top.get(1).name(), "code when the name isn't known; the app names it");
    assertEquals(new BigDecimal("29866"), StartingPictureService.unsortedMonthly(totals, 3));
    assertNull(StartingPictureService.unsortedMonthly(java.util.Map.of("GROCERIES", BigDecimal.TEN), 3));
  }

  @Test
  @DisplayName("Stored pictures get today's Where it usually goes, from their per-month categories")
  void storedPictureGetsTodaysWhereItGoes() {
    List<StartingPicture.Month> months =
        List.of(
            new StartingPicture.Month("2026-09", new BigDecimal("134548"), BigDecimal.ZERO,
                java.util.Map.of("TRANSFERS", new BigDecimal("100000"), "OTHER", new BigDecimal("30000"), "GROCERIES", new BigDecimal("4548"))),
            new StartingPicture.Month("2026-10", new BigDecimal("25578"), BigDecimal.ZERO,
                java.util.Map.of("OTHER", new BigDecimal("20000"), "GROCERIES", new BigDecimal("5578"))),
            new StartingPicture.Month("2026-11", new BigDecimal("45282"), BigDecimal.ZERO,
                java.util.Map.of("TRANSFERS", new BigDecimal("15809"), "OTHER", new BigDecimal("39598"), "DINING_OUT", new BigDecimal("2875"))));
    StartingPicture stored =
        new StartingPicture(
            LocalDate.of(2026, 12, 1), LocalDate.of(2026, 8, 31), LocalDate.of(2026, 11, 30), months,
            new BigDecimal("45282"), BigDecimal.ZERO,
            List.of(new StartingPicture.Category("TRANSFERS", "Transfers", new BigDecimal("38603")),
                new StartingPicture.Category("OTHER", "Other", new BigDecimal("29866"))),
            List.of(), 0, 10, null, "2026-12", true, null);
    StartingPicture read = StartingPictureService.withCurrentRule(stored);
    assertEquals(List.of("GROCERIES", "DINING_OUT"), read.topCategories().stream().map(StartingPicture.Category::code).toList());
    assertEquals(new BigDecimal("3375"), read.topCategories().get(0).monthly());
    assertEquals(new BigDecimal("29866"), read.unsortedMonthly());
  }
}
