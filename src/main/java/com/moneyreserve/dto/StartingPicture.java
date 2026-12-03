package com.moneyreserve.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/**
 * A customer's starting picture (V1.34.0), in whole rupees: the usual month from the three months
 * before tracking started, and what to set up from it. {@code firstBudgetMonth} and
 * {@code firstMonthAmount} apply the first-month rule: tracking started before the 10th → that
 * month, reduced to the days left; from the 10th on → the next month, in full.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record StartingPicture(
    LocalDate trackingStartedOn,
    LocalDate periodFrom,
    LocalDate periodTo,
    List<Month> months,
    BigDecimal usualSpend,
    BigDecimal usualIncome,
    List<Category> topCategories,
    List<Bill> bills,
    int ownMoves,
    int messagesRead,
    BigDecimal suggestedBudget,
    String firstBudgetMonth,
    boolean firstMonthReduced,
    BigDecimal firstMonthAmount) {

  /** The first budget set from the starting picture: its month and amount, reduced or not. */
  public record FirstBudget(String month, BigDecimal amount, boolean reduced) {}

  /**
   * One calendar month counted in the usual month ({@code YYYY-MM}). {@code categories} is the spend
   * per category code that month (V1.35.0, for the first month plan); absent in pictures built
   * before it.
   */
  public record Month(String month, BigDecimal spent, BigDecimal income, java.util.Map<String, BigDecimal> categories) {
    public Month(String month, BigDecimal spent, BigDecimal income) {
      this(month, spent, income, null);
    }
  }

  /** Average spend per month in one category. */
  public record Category(String code, String name, BigDecimal monthly) {}

  /** A recurring bill found in those months, ready to add to Bills. */
  public record Bill(
      String billerCode, String name, BigDecimal expectedAmount, Integer dayOfMonth, LocalDate nextDueOn) {}
}
