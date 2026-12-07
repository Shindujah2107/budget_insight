package com.moneyreserve.service.impl;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/**
 * The one budget suggestion rule (V1.35.0), used by the starting picture, the month plan behind the
 * "New month" review and the Budget tab. Whole rupees; pure, so every rule is tested on plain
 * values.
 *
 * <ul>
 *   <li>Total: the median of the recent months that have spending (the caller passes up to three),
 *       rounded to the nearest {@value #TOTAL_STEP}, never below the bills found. Fewer than
 *       {@value #MIN_MONTHS} months with spending: no suggestion ("track a month first").
 *   <li>Category limit: the category's median over the same months (a month without it counts as
 *       zero) plus {@value #ROOM_PCT}% room, rounded up to {@value #CAP_STEP}. A category seen in
 *       fewer than {@value #MIN_MONTHS} of those months gets none: once is not a habit.
 * </ul>
 *
 * <p>A median rather than an average, so one month with a wedding or a laptop in it does not set
 * the budget for the months after it.
 */
final class BudgetRule {

  static final int TOTAL_STEP = 5000;
  static final int CAP_STEP = 500;
  static final int ROOM_PCT = 10;
  static final int MIN_MONTHS = 2;

  private BudgetRule() {}

  /** The middle value; the mean of the two middle values for an even count. Null when empty. */
  static BigDecimal median(Collection<BigDecimal> values) {
    List<BigDecimal> sorted = new ArrayList<>(values);
    if (sorted.isEmpty()) return null;
    sorted.sort(null);
    int n = sorted.size();
    if (n % 2 == 1) return sorted.get(n / 2);
    return sorted.get(n / 2 - 1).add(sorted.get(n / 2)).divide(BigDecimal.valueOf(2), 2, RoundingMode.HALF_UP);
  }

  /** The suggested monthly total from the months' spending, or null with too little history. */
  static BigDecimal total(Collection<BigDecimal> monthTotals, BigDecimal billsTotal) {
    return total(monthTotals, billsTotal, MIN_MONTHS);
  }

  /**
   * As {@link #total(Collection, BigDecimal)}, with the fewest months that may carry a suggestion.
   * The month plan passes 1: its history is tracked months only, so one real month is trusted.
   */
  static BigDecimal total(Collection<BigDecimal> monthTotals, BigDecimal billsTotal, int minMonths) {
    List<BigDecimal> withData = new ArrayList<>();
    for (BigDecimal v : monthTotals) if (v != null && v.signum() > 0) withData.add(v);
    if (withData.isEmpty() || withData.size() < minMonths) return null;
    BigDecimal step = BigDecimal.valueOf(TOTAL_STEP);
    BigDecimal rounded = median(withData).divide(step, 0, RoundingMode.HALF_UP).multiply(step);
    if (rounded.signum() <= 0) rounded = step;
    if (billsTotal != null && billsTotal.compareTo(rounded) > 0) {
      rounded = billsTotal.divide(step, 0, RoundingMode.CEILING).multiply(step);
    }
    return rounded;
  }

  /** The suggested limit for one category from its spend per month (zeros included), or null. */
  static BigDecimal cap(Collection<BigDecimal> monthly) {
    return cap(monthly, MIN_MONTHS);
  }

  /**
   * As {@link #cap(Collection)}, with the fewest months the category must appear in. With one
   * month of history the limit is that month's spend plus the room.
   */
  static BigDecimal cap(Collection<BigDecimal> monthly, int minMonths) {
    long seen = monthly.stream().filter(v -> v != null && v.signum() > 0).count();
    if (seen == 0 || seen < minMonths) return null;
    List<BigDecimal> values = new ArrayList<>();
    for (BigDecimal v : monthly) values.add(v == null ? BigDecimal.ZERO : v);
    BigDecimal withRoom =
        median(values).multiply(BigDecimal.valueOf(100 + ROOM_PCT)).divide(BigDecimal.valueOf(100), 2, RoundingMode.HALF_UP);
    if (withRoom.signum() <= 0) return null;
    BigDecimal step = BigDecimal.valueOf(CAP_STEP);
    return withRoom.divide(step, 0, RoundingMode.CEILING).multiply(step);
  }
}
