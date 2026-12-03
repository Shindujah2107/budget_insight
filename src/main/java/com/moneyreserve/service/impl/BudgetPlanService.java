package com.moneyreserve.service.impl;

import com.moneyreserve.config.Caller;
import com.moneyreserve.config.InsightsProperties;
import com.moneyreserve.domain.BiAppUser;
import com.moneyreserve.domain.BiBudget;
import com.moneyreserve.domain.BiBudgetCategoryLimit;
import com.moneyreserve.domain.BiCategory;
import com.moneyreserve.domain.BiUserBill;
import com.moneyreserve.domain.BillCadence;
import com.moneyreserve.domain.BillStatus;
import com.moneyreserve.dto.BudgetPlan;
import com.moneyreserve.dto.StartingPicture;
import com.moneyreserve.repository.BiAppUserRepository;
import com.moneyreserve.repository.BiBudgetCategoryLimitRepository;
import com.moneyreserve.repository.BiBudgetRepository;
import com.moneyreserve.repository.BiCategoryRepository;
import com.moneyreserve.repository.BiTransactionRepository;
import com.moneyreserve.repository.BiUserBillRepository;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The month plan (V1.35.0): last month at a glance, the suggested total and suggested category
 * limits for the month being planned, all from {@link BudgetRule}.
 *
 * <p>History: up to {@value #BASIS_MONTHS} complete months before the planned one. A month the
 * customer tracked comes from the ledger; a month before the tracking start comes from the
 * starting picture (its summary figures, nothing else). The month tracking started in counts only
 * when it started before the 10th, so a few days are not taken for a month. Spend leaves out cash
 * withdrawals and moves between own accounts (the ledger's spend queries do), and refunds, which
 * are money in.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class BudgetPlanService {

  static final int BASIS_MONTHS = 3;
  static final int LOOK_BACK = 6;
  static final int MAX_LIMITS = 8;
  static final int PARTIAL_FROM_DAY = 10;
  static final Set<String> NO_LIMIT = Set.of(BiCategory.CASH_WITHDRAWAL_CODE, BiCategory.OTHER_CODE, "TRANSFERS");

  private final InsightsProperties properties;
  private final BiAppUserRepository users;
  private final BiBudgetRepository budgets;
  private final BiBudgetCategoryLimitRepository limits;
  private final BiTransactionRepository transactions;
  private final BiCategoryRepository categories;
  private final BiUserBillRepository bills;
  private final StartingPictureService pictures;

  /** A month of history: total spend and spend per category code. */
  record MonthSpend(YearMonth month, BigDecimal total, Map<String, BigDecimal> byCategory, String source) {}

  @Transactional(readOnly = true)
  public BudgetPlan plan(Caller caller, YearMonth requested) {
    UUID userId = caller.userId();
    YearMonth today = YearMonth.now(properties.zoneId());
    YearMonth period = requested == null ? today : requested;
    LocalDate start = users.findById(userId).map(BiAppUser::getTrackingStartedOn).orElse(null);
    Map<UUID, BiCategory> byId = new HashMap<>();
    categories.findAll().forEach(c -> byId.put(c.getId(), c));
    Map<String, String> names = new HashMap<>();
    byId.values().forEach(c -> names.put(c.getCode(), c.getNameEn()));

    Map<YearMonth, StartingPicture.Month> pictureMonths = new HashMap<>();
    if (start != null) {
      pictures
          .get(caller)
          .ifPresent(p -> p.months().forEach(m -> pictureMonths.put(YearMonth.parse(m.month()), m)));
    }

    // History: complete months before the planned one, newest first, up to three.
    List<MonthSpend> history = new ArrayList<>();
    for (int back = 1; back <= LOOK_BACK && history.size() < BASIS_MONTHS; back++) {
      YearMonth m = period.minusMonths(back);
      if (!m.isBefore(today)) continue; // not complete yet
      if (start != null && m.atEndOfMonth().isBefore(start)) {
        StartingPicture.Month pm = pictureMonths.get(m);
        if (pm != null) history.add(fromPicture(m, pm));
        continue;
      }
      if (start != null && YearMonth.from(start).equals(m) && start.getDayOfMonth() >= PARTIAL_FROM_DAY) continue;
      history.add(ledger(userId, m, byId));
    }
    List<MonthSpend> oldestFirst = new ArrayList<>(history);
    java.util.Collections.reverse(oldestFirst);

    BigDecimal billsTotal = billsTotal(userId);
    BigDecimal suggestedTotal = BudgetRule.total(history.stream().map(MonthSpend::total).toList(), billsTotal);

    // Suggested limits per category over the same months (zero where a month had none).
    Map<String, BigDecimal> suggested = new LinkedHashMap<>();
    Set<String> codes = new LinkedHashSet<>();
    history.forEach(h -> codes.addAll(h.byCategory().keySet()));
    for (String code : codes) {
      if (NO_LIMIT.contains(code)) continue;
      List<BigDecimal> series = history.stream().map(h -> h.byCategory().getOrDefault(code, BigDecimal.ZERO)).toList();
      BigDecimal cap = BudgetRule.cap(series);
      if (cap != null) suggested.put(code, cap);
    }

    BudgetPlan.Previous previous = previous(userId, period.minusMonths(1), today, start, byId);
    Map<String, BudgetPlan.PreviousLimit> last = new HashMap<>();
    if (previous != null && previous.limits() != null) previous.limits().forEach(l -> last.put(l.code(), l));

    List<BudgetPlan.Limit> rows = new ArrayList<>();
    for (BudgetPlan.PreviousLimit l : last.values()) {
      BigDecimal s = suggested.get(l.code());
      BigDecimal amount = l.over() && s != null ? s : l.limit();
      rows.add(new BudgetPlan.Limit(l.code(), l.name(), amount, s, l.limit(), l.spent(), true));
    }
    suggested.entrySet().stream()
        .filter(e -> !last.containsKey(e.getKey()))
        .sorted(Map.Entry.<String, BigDecimal>comparingByValue().reversed())
        .forEach(e -> rows.add(new BudgetPlan.Limit(e.getKey(), names.getOrDefault(e.getKey(), e.getKey()), e.getValue(), e.getValue(), null, null, false)));
    rows.sort(
        Comparator.comparing((BudgetPlan.Limit r) -> !r.selected())
            .thenComparing(BudgetPlan.Limit::amount, Comparator.reverseOrder()));
    List<BudgetPlan.Limit> shown = rows.size() > MAX_LIMITS ? rows.subList(0, Math.max(MAX_LIMITS, last.size())) : rows;

    boolean budgetSet = budgets.findByUserIdAndPeriodStart(userId, period.atDay(1)).isPresent();
    log.info(
        "Budget plan userId={} period={} basisMonths={} suggested={} limits={}",
        userId, period, history.size(), suggestedTotal != null, shown.size());
    return new BudgetPlan(
        period.toString(),
        budgetSet,
        previous,
        suggestedTotal,
        oldestFirst.stream().map(h -> new BudgetPlan.BasisMonth(h.month().toString(), h.total(), h.source())).toList(),
        billsTotal,
        List.copyOf(shown));
  }

  private MonthSpend ledger(UUID userId, YearMonth m, Map<UUID, BiCategory> byId) {
    Map<String, BigDecimal> by = new HashMap<>();
    BigDecimal total = BigDecimal.ZERO;
    for (Object[] row : transactions.aggregateSpendByCategoryBetween(userId, m.atDay(1), m.atEndOfMonth())) {
      BigDecimal amount = row[1] == null ? BigDecimal.ZERO : (BigDecimal) row[1];
      BiCategory c = row[0] == null ? null : byId.get((UUID) row[0]);
      by.merge(c == null ? BiCategory.OTHER_CODE : c.getCode(), whole(amount), BigDecimal::add);
      total = total.add(amount);
    }
    return new MonthSpend(m, whole(total), by, "TRACKED");
  }

  private static MonthSpend fromPicture(YearMonth m, StartingPicture.Month pm) {
    Map<String, BigDecimal> by = pm.categories() == null ? Map.of() : pm.categories();
    return new MonthSpend(m, pm.spent() == null ? BigDecimal.ZERO : pm.spent(), by, "STARTING_PICTURE");
  }

  /** Last month at a glance; none when it was before tracking started or has not begun yet. */
  private BudgetPlan.Previous previous(
      UUID userId, YearMonth m, YearMonth today, LocalDate start, Map<UUID, BiCategory> byId) {
    if (m.isAfter(today)) return null;
    if (start != null && m.atEndOfMonth().isBefore(start)) return null;
    Map<UUID, BigDecimal> spentById = new HashMap<>();
    BigDecimal spent = BigDecimal.ZERO;
    for (Object[] row : transactions.aggregateSpendByCategoryBetween(userId, m.atDay(1), m.atEndOfMonth())) {
      BigDecimal amount = row[1] == null ? BigDecimal.ZERO : (BigDecimal) row[1];
      if (row[0] != null) spentById.merge((UUID) row[0], amount, BigDecimal::add);
      spent = spent.add(amount);
    }
    Optional<BiBudget> budget = budgets.findByUserIdAndPeriodStart(userId, m.atDay(1));
    List<BudgetPlan.PreviousLimit> rows = new ArrayList<>();
    if (budget.isPresent()) {
      for (BiBudgetCategoryLimit cap : limits.findAllByBudgetId(budget.get().getId())) {
        BiCategory c = byId.get(cap.getCategoryId());
        if (c == null) continue;
        BigDecimal s = whole(spentById.getOrDefault(cap.getCategoryId(), BigDecimal.ZERO));
        BigDecimal limit = whole(cap.getLimitAmount());
        rows.add(new BudgetPlan.PreviousLimit(c.getCode(), c.getNameEn(), limit, s, s.compareTo(limit) > 0));
      }
      rows.sort(Comparator.comparing(BudgetPlan.PreviousLimit::limit, Comparator.reverseOrder()));
    }
    return new BudgetPlan.Previous(
        m.toString(),
        budget.map(b -> whole(b.getOverallLimit())).orElse(null),
        whole(spent),
        rows.isEmpty() ? null : rows);
  }

  /** Monthly bills the customer follows (found or confirmed), the floor of the suggested total. */
  private BigDecimal billsTotal(UUID userId) {
    BigDecimal sum = BigDecimal.ZERO;
    for (BiUserBill b : bills.findAllByUserIdOrderByNextDueOnAsc(userId)) {
      if (b.getExpectedAmount() == null || b.getCadence() != BillCadence.MONTHLY) continue;
      if (b.getStatus() != BillStatus.DETECTED && b.getStatus() != BillStatus.CONFIRMED) continue;
      sum = sum.add(b.getExpectedAmount());
    }
    return whole(sum);
  }

  private static BigDecimal whole(BigDecimal v) {
    return v == null ? null : v.setScale(0, RoundingMode.HALF_UP);
  }
}
