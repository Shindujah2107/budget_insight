package com.moneyreserve.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.math.BigDecimal;
import java.util.List;

/**
 * The plan for one month (V1.35.0), behind the "New month" review and the suggestion on the Budget
 * tab and in setup. Whole rupees. Built with {@code BudgetRule}: the suggested total is the median of
 * the recent months with spending, rounded to the nearest 5,000 and never below the bills; each
 * category limit is the category's median plus 10%, rounded up to 500.
 *
 * @param period the month being planned, {@code YYYY-MM}
 * @param budgetSet whether that month already has a budget
 * @param previous the month before it, or null when it was not tracked
 * @param suggestedTotal null with fewer than two months of spending ("track a month first")
 * @param basis the months the suggestion was taken from, oldest first
 * @param billsTotal the monthly bills followed, the floor of the total
 * @param limits suggested category limits: last month's limits first (pre-selected), then new ones
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record BudgetPlan(
    String period,
    boolean budgetSet,
    Previous previous,
    BigDecimal suggestedTotal,
    List<BasisMonth> basis,
    BigDecimal billsTotal,
    List<Limit> limits) {

  /** Last month: its budget (if one was set), what was spent, and how each limit did. */
  public record Previous(String period, BigDecimal budget, BigDecimal spent, List<PreviousLimit> limits) {}

  public record PreviousLimit(String code, String name, BigDecimal limit, BigDecimal spent, boolean over) {}

  /** One month behind the suggestion; source TRACKED (the ledger) or STARTING_PICTURE. */
  public record BasisMonth(String period, BigDecimal spent, String source) {}

  /**
   * One category row.
   *
   * @param amount what the review starts with: last month's limit, or the suggestion when it was
   *     over last month or had no limit
   * @param selected pre-ticked: the category had a limit last month
   */
  public record Limit(
      String code, String name, BigDecimal amount, BigDecimal suggested, BigDecimal lastLimit, BigDecimal lastSpent, boolean selected) {}
}
