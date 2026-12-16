package com.moneyreserve.service.impl;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.moneyreserve.config.Caller;
import com.moneyreserve.config.InsightsProperties;
import com.moneyreserve.domain.BiAppUser;
import com.moneyreserve.domain.BiBiller;
import com.moneyreserve.domain.BiCategory;
import com.moneyreserve.domain.BiStartingPicture;
import com.moneyreserve.domain.TxnDirection;
import com.moneyreserve.dto.StartingBudgetRequest;
import com.moneyreserve.dto.StartingPicture;
import com.moneyreserve.dto.StartingPictureRequest;
import com.moneyreserve.dto.UpsertBudgetRequest;
import com.moneyreserve.exception.BudgetInsightsException;
import com.moneyreserve.exception.ErrorCode;
import com.moneyreserve.repository.BiAppUserRepository;
import com.moneyreserve.repository.BiBillerRepository;
import com.moneyreserve.repository.BiStartingPictureRepository;
import com.moneyreserve.service.BudgetService;
import com.moneyreserve.service.CategorisationInput;
import com.moneyreserve.service.CategorisationService;
import com.moneyreserve.service.ConsentService;
import com.moneyreserve.service.calc.BillDetector;
import com.moneyreserve.service.calc.MerchantTerms;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.YearMonth;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The starting picture (V1.34.0). Real accounting starts the day a customer first allows SMS
 * insights; the three months of bank SMS before it are read once on the phone, and only their
 * figures come here, to show "your usual month" and to suggest bills and a budget. Nothing from
 * those messages is stored except the summary numbers: no transaction, merchant list or message.
 *
 * <p>Rules, all in whole rupees:
 *
 * <ul>
 *   <li>Window: the 92 days before the tracking start. A calendar month counts towards the usual
 *       month when at least {@value #MIN_MONTH_DAYS} of its days fall in the window.
 *   <li>Spending: money out, except cash withdrawals and moves between the customer's own banks
 *       (the same amount out of one bank and into another within a day). Income: money in, except
 *       refunds and those moves.
 *   <li>Bills: {@link BillDetector} on the window's payments (known billers, or any payee paid
 *       three times regularly).
 *   <li>Usual spend: the median of the counted months that have spending (V1.35.0).
 *   <li>Suggested budget: none (1.0.1, tester feedback). Money out of the accounts before tracking
 *       includes transfers to people, card bill payments, loans and savings, and misses unticked
 *       banks and cash, so a number from it was often wrong. The customer types their own; the
 *       month plan suggests one from tracked months only.
 *   <li>First budget month (1.0.1, tester feedback): always the month tracking started, reduced to
 *       the days left (the start day included); the next month in full. Before this, a start from
 *       the 10th on left that month without a budget and Home asked for one again.
 * </ul>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class StartingPictureService {

  static final int WINDOW_DAYS = 92;
  static final int MIN_MONTH_DAYS = 20;
  static final int BUDGET_STEP = 5000;
  /** "Where it usually goes": the top real spending categories (1.0.1: three, was five). */
  static final int TOP_CATEGORIES = 3;
  static final int MAX_BILLS = 8;
  private static final String TRANSFERS = "TRANSFERS";

  private final InsightsProperties properties;
  private final BiAppUserRepository users;
  private final BiStartingPictureRepository pictures;
  private final BiBillerRepository billers;
  private final CategorisationService categorisation;
  private final ConsentService consent;
  private final BudgetService budgets;
  private final ObjectMapper json;

  /** The stored picture, if the customer has one. */
  @Transactional(readOnly = true)
  public Optional<StartingPicture> get(Caller caller) {
    return pictures.findById(caller.userId()).map(this::read);
  }

  /**
   * Builds the picture once from the figures the phone read. A second call returns the first
   * picture unchanged (one starting picture per account, also after a reinstall or a new phone).
   */
  @Transactional
  public StartingPicture build(Caller caller, StartingPictureRequest request) {
    UUID userId = caller.userId();
    LocalDate start = requireStart(userId);
    consent.requireActiveConsent(userId);
    Optional<BiStartingPicture> existing = pictures.findById(userId);
    if (existing.isPresent()) {
      return read(existing.get());
    }
    StartingPicture picture = compute(start, request.items(), billers(), this::categoryOf);
    pictures.save(
        BiStartingPicture.builder()
            .userId(userId)
            .builtAt(OffsetDateTime.now())
            .periodFrom(picture.periodFrom())
            .periodTo(picture.periodTo())
            .summary(write(picture))
            .build());
    log.info(
        "Starting picture built userId={} months={} bills={} messages={}",
        userId,
        picture.months().size(),
        picture.bills().size(),
        picture.messagesRead());
    return picture;
  }

  /**
   * Sets the first budget from the starting-picture screen with the first-month rule: the tracking
   * month reduced to the days left (the start day included), then the next month in full. A setup
   * finished in a later month budgets that month in full instead of a month already over.
   * The answer keeps its shape, so app builds that knew the old rule show the month it returns.
   */
  @Transactional
  public StartingPicture.FirstBudget applyBudget(Caller caller, StartingBudgetRequest request) {
    LocalDate start = budgetStart(requireStart(caller.userId()), LocalDate.now(properties.zoneId()));
    BigDecimal monthly = request.monthlyBudget().setScale(0, RoundingMode.HALF_UP);
    YearMonth startMonth = YearMonth.from(start);
    BigDecimal reduced = reducedAmount(monthly, start);
    budgets.upsert(caller, budget(startMonth, reduced, limits(request, start)));
    budgets.upsert(caller, budget(startMonth.plusMonths(1), monthly, limits(request, null)));
    log.info("Starting budget set userId={} from {} (reduced first month)", caller.userId(), startMonth);
    return new StartingPicture.FirstBudget(startMonth.toString(), reduced, true);
  }

  /** The day the first budget counts from: the tracking start, or the 1st of a later month. */
  static LocalDate budgetStart(LocalDate trackingStartedOn, LocalDate today) {
    return YearMonth.from(today).isAfter(YearMonth.from(trackingStartedOn)) ? today.withDayOfMonth(1) : trackingStartedOn;
  }

  // ---------------------------------------------------------------------------------
  // The computation (pure apart from the categoriser it is given)
  // ---------------------------------------------------------------------------------

  /** Category code and English name for one payment. */
  record CategoryRef(String code, String name) {}

  interface Categoriser {
    CategoryRef categorise(StartingPictureRequest.Item item);
  }

  static StartingPicture compute(
      LocalDate start,
      List<StartingPictureRequest.Item> raw,
      List<BillDetector.KnownBiller> knownBillers,
      Categoriser categoriser) {
    LocalDate from = start.minusDays(WINDOW_DAYS);
    LocalDate to = start.minusDays(1);
    List<StartingPictureRequest.Item> items = new ArrayList<>();
    for (StartingPictureRequest.Item i : raw == null ? List.<StartingPictureRequest.Item>of() : raw) {
      if (i != null
          && i.txnDate() != null
          && !i.txnDate().isBefore(from)
          && !i.txnDate().isAfter(to)
          && i.amount() != null
          && i.amount().signum() > 0) {
        items.add(i);
      }
    }

    boolean[] ownMove = ownMoves(items);
    int moved = 0;
    for (boolean m : ownMove) if (m) moved++;
    int moves = moved / 2; // each move is one message out and one in

    List<YearMonth> counted = countedMonths(from, to);
    Map<YearMonth, BigDecimal> spent = new LinkedHashMap<>();
    Map<YearMonth, BigDecimal> income = new LinkedHashMap<>();
    for (YearMonth m : counted) {
      spent.put(m, BigDecimal.ZERO);
      income.put(m, BigDecimal.ZERO);
    }
    Map<String, BigDecimal> byCategory = new HashMap<>();
    Map<YearMonth, Map<String, BigDecimal>> monthCategories = new LinkedHashMap<>();
    for (YearMonth m : counted) monthCategories.put(m, new java.util.TreeMap<>());
    Map<String, String> names = new HashMap<>();
    List<BillDetector.Payment> payments = new ArrayList<>();

    for (int n = 0; n < items.size(); n++) {
      StartingPictureRequest.Item i = items.get(n);
      boolean out = "DEBIT".equals(i.direction());
      boolean refund = i.messageType() != null && i.messageType().toUpperCase(Locale.ROOT).contains("REFUND");
      CategoryRef category = out ? categoriser.categorise(i) : null;
      String code = category == null ? null : category.code();
      payments.add(
          new BillDetector.Payment(i.txnDate(), i.amount(), !out, i.merchant(), TRANSFERS.equals(code)));
      if (ownMove[n]) continue;
      YearMonth month = YearMonth.from(i.txnDate());
      if (!spent.containsKey(month)) continue;
      if (out) {
        if (BiCategory.CASH_WITHDRAWAL_CODE.equals(code)) continue;
        spent.merge(month, i.amount(), BigDecimal::add);
        String key = code == null ? BiCategory.OTHER_CODE : code;
        byCategory.merge(key, i.amount(), BigDecimal::add);
        monthCategories.get(month).merge(key, i.amount(), BigDecimal::add);
        if (category != null) names.putIfAbsent(key, category.name());
      } else if (!refund) {
        income.merge(month, i.amount(), BigDecimal::add);
      }
    }

    int monthCount = Math.max(1, counted.size());
    List<BigDecimal> withSpend = spent.values().stream().filter(v -> v.signum() > 0).toList();
    BigDecimal usualSpend = withSpend.isEmpty() ? BigDecimal.ZERO : whole(BudgetRule.median(withSpend));
    BigDecimal usualIncome = average(income.values(), monthCount);

    List<StartingPicture.Category> top = whereItGoes(byCategory, names, monthCount);
    BigDecimal unsorted = unsortedMonthly(byCategory, monthCount);

    List<StartingPicture.Bill> bills = new ArrayList<>();
    for (BillDetector.Found f : new BillDetector().detect(payments, knownBillers, start)) {
      if (f.biller() == null && f.paymentCount() < 3) continue;
      bills.add(
          new StartingPicture.Bill(
              f.biller() == null ? null : f.biller().code(),
              f.biller() == null ? f.name() : f.biller().name(),
              whole(f.expectedAmount()),
              f.anchorDay(),
              f.nextDueOn()));
      if (bills.size() >= MAX_BILLS) break;
    }

    YearMonth startMonth = YearMonth.from(start);
    String firstMonth = startMonth.toString();

    List<StartingPicture.Month> months = new ArrayList<>();
    for (YearMonth m : counted) {
      Map<String, BigDecimal> cats = new java.util.TreeMap<>();
      monthCategories.get(m).forEach((k, v) -> cats.put(k, whole(v)));
      months.add(new StartingPicture.Month(m.toString(), whole(spent.get(m)), whole(income.get(m)), cats));
    }
    return new StartingPicture(
        start, from, to, months, usualSpend, usualIncome, top, bills, moves, raw == null ? 0 : raw.size(),
        null, firstMonth, true, null, unsorted);
  }

  /**
   * "Where it usually goes" (1.0.1): the top real spending categories, averaged a month. Transfers
   * (money sent to people or own accounts) and what couldn't be sorted are not categories of
   * spending, so they are left out; the unsorted part is shown on its own line.
   */
  static List<StartingPicture.Category> whereItGoes(
      Map<String, BigDecimal> byCategory, Map<String, String> names, int monthCount) {
    return byCategory.entrySet().stream()
        .filter(e -> !TRANSFERS.equals(e.getKey()) && !BiCategory.OTHER_CODE.equals(e.getKey()))
        .filter(e -> e.getValue() != null && e.getValue().signum() > 0)
        .sorted(Map.Entry.<String, BigDecimal>comparingByValue().reversed())
        .limit(TOP_CATEGORIES)
        .map(e -> new StartingPicture.Category(e.getKey(), names.getOrDefault(e.getKey(), e.getKey()), perMonth(e.getValue(), monthCount)))
        .toList();
  }

  /** The average a month that couldn't be sorted into a category; null when none. */
  static BigDecimal unsortedMonthly(Map<String, BigDecimal> byCategory, int monthCount) {
    BigDecimal other = byCategory.get(BiCategory.OTHER_CODE);
    return other == null || other.signum() <= 0 ? null : perMonth(other, monthCount);
  }

  private static BigDecimal perMonth(BigDecimal total, int monthCount) {
    return whole(total.divide(BigDecimal.valueOf(Math.max(1, monthCount)), 2, RoundingMode.HALF_UP));
  }

  /** Calendar months with at least MIN_MONTH_DAYS days inside [from, to], oldest first. */
  static List<YearMonth> countedMonths(LocalDate from, LocalDate to) {
    List<YearMonth> out = new ArrayList<>();
    for (YearMonth m = YearMonth.from(from); !m.isAfter(YearMonth.from(to)); m = m.plusMonths(1)) {
      LocalDate a = m.atDay(1).isBefore(from) ? from : m.atDay(1);
      LocalDate b = m.atEndOfMonth().isAfter(to) ? to : m.atEndOfMonth();
      if (ChronoUnit.DAYS.between(a, b) + 1 >= MIN_MONTH_DAYS) out.add(m);
    }
    return out;
  }

  /** Same amount out of one bank and into another within a day: a move between own accounts. */
  static boolean[] ownMoves(List<StartingPictureRequest.Item> items) {
    boolean[] paired = new boolean[items.size()];
    for (int a = 0; a < items.size(); a++) {
      StartingPictureRequest.Item out = items.get(a);
      if (paired[a] || !"DEBIT".equals(out.direction()) || out.bankCode() == null) continue;
      for (int b = 0; b < items.size(); b++) {
        StartingPictureRequest.Item in = items.get(b);
        if (b == a || paired[b] || !"CREDIT".equals(in.direction()) || in.bankCode() == null) continue;
        if (in.bankCode().equals(out.bankCode())) continue;
        if (in.amount().compareTo(out.amount()) != 0) continue;
        if (Math.abs(ChronoUnit.DAYS.between(out.txnDate(), in.txnDate())) > 1) continue;
        paired[a] = true;
        paired[b] = true;
        break;
      }
    }
    return paired;
  }

  /** The monthly amount for the days left in the start month, the start day included. */
  static BigDecimal reducedAmount(BigDecimal monthly, LocalDate start) {
    int length = start.lengthOfMonth();
    int left = length - start.getDayOfMonth() + 1;
    return monthly.multiply(BigDecimal.valueOf(left)).divide(BigDecimal.valueOf(length), 0, RoundingMode.HALF_UP);
  }

  private static BigDecimal average(Iterable<BigDecimal> values, int count) {
    BigDecimal sum = BigDecimal.ZERO;
    for (BigDecimal v : values) sum = sum.add(v);
    return sum.divide(BigDecimal.valueOf(count), 0, RoundingMode.HALF_UP);
  }

  private static BigDecimal whole(BigDecimal v) {
    return v == null ? null : v.setScale(0, RoundingMode.HALF_UP);
  }

  // ---------------------------------------------------------------------------------

  private LocalDate requireStart(UUID userId) {
    return users
        .findById(userId)
        .map(BiAppUser::getTrackingStartedOn)
        .orElseThrow(() -> new BudgetInsightsException(ErrorCode.INSIGHTS_STARTING_PICTURE_UNAVAILABLE));
  }

  private CategoryRef categoryOf(StartingPictureRequest.Item item) {
    CategorisationService.Decision d =
        categorisation.decide(new CategorisationInput(item.merchant(), item.messageType(), TxnDirection.DEBIT));
    BiCategory c = d == null ? null : d.category();
    return c == null ? null : new CategoryRef(c.getCode(), c.getNameEn());
  }

  private List<BillDetector.KnownBiller> billers() {
    List<BillDetector.KnownBiller> out = new ArrayList<>();
    for (BiBiller b : billers.findAllByIsActiveTrueOrderBySortOrderAsc()) {
      out.add(
          new BillDetector.KnownBiller(
              b.getId(), b.getCode(), b.getNameEn(), b.getBillType(), b.tolerancePct(), MerchantTerms.parse(b.getMatchTerms())));
    }
    return out;
  }

  private UpsertBudgetRequest budget(
      YearMonth month, BigDecimal amount, List<UpsertBudgetRequest.CategoryLimit> limits) {
    return UpsertBudgetRequest.builder()
        .period(month.toString())
        .overallLimit(amount)
        .currency(properties.getCurrency())
        .categoryLimits(limits)
        .build();
  }

  /** The chosen category limits; for the reduced first month (start given) scaled to the days left. */
  private static List<UpsertBudgetRequest.CategoryLimit> limits(StartingBudgetRequest request, LocalDate start) {
    if (request.categoryLimits() == null || request.categoryLimits().isEmpty()) return null;
    List<UpsertBudgetRequest.CategoryLimit> out = new ArrayList<>();
    for (UpsertBudgetRequest.CategoryLimit l : request.categoryLimits()) {
      BigDecimal amount = l.getLimitAmount().setScale(0, RoundingMode.HALF_UP);
      if (start != null) amount = reducedAmount(amount, start).max(BigDecimal.ONE);
      out.add(
          UpsertBudgetRequest.CategoryLimit.builder()
              .categoryCode(l.getCategoryCode())
              .limitAmount(amount)
              .alertThresholdPct(l.getAlertThresholdPct())
              .build());
    }
    return out;
  }

  private StartingPicture read(BiStartingPicture stored) {
    StartingPicture picture;
    try {
      picture = json.readValue(stored.getSummary(), StartingPicture.class);
    } catch (JsonProcessingException e) {
      throw new IllegalStateException("Starting picture could not be read", e);
    }
    return withCurrentRule(picture);
  }

  /**
   * A stored picture read with today's rules, the stored summary left as it was: usual spend is the
   * median (QA BUG-003; pictures before V1.35.0 stored the mean), and there is no suggested budget
   * or first-month amount from it (1.0.1), also for pictures stored with one.
   */
  static StartingPicture withCurrentRule(StartingPicture p) {
    BigDecimal usual = p.usualSpend();
    if (p.months() != null && !p.months().isEmpty()) {
      List<BigDecimal> withSpend =
          p.months().stream().map(StartingPicture.Month::spent).filter(v -> v != null && v.signum() > 0).toList();
      usual = withSpend.isEmpty() ? BigDecimal.ZERO : whole(BudgetRule.median(withSpend));
    }
    // "Where it usually goes" with today's rule, from the per-month categories when stored (V1.35.0+);
    // older pictures only have their top list, which is filtered the same way.
    List<StartingPicture.Category> top = p.topCategories();
    BigDecimal unsorted = p.unsortedMonthly();
    Map<String, String> names = new HashMap<>();
    if (p.topCategories() != null) p.topCategories().forEach(c -> names.putIfAbsent(c.code(), c.name()));
    Map<String, BigDecimal> totals = new HashMap<>();
    int counted = 0;
    if (p.months() != null)
      for (StartingPicture.Month m : p.months()) {
        if (m.categories() == null) continue;
        counted++;
        m.categories().forEach((k, v) -> { if (v != null) totals.merge(k, v, BigDecimal::add); });
      }
    if (counted > 0 && counted == p.months().size()) {
      top = whereItGoes(totals, names, counted);
      unsorted = unsortedMonthly(totals, counted);
    } else if (top != null) {
      Map<String, BigDecimal> fromTop = new HashMap<>();
      top.forEach(c -> fromTop.put(c.code(), c.monthly()));
      top = whereItGoes(fromTop, names, 1);
      if (unsorted == null) unsorted = unsortedMonthly(fromTop, 1);
    }
    return new StartingPicture(
        p.trackingStartedOn(), p.periodFrom(), p.periodTo(), p.months(), usual, p.usualIncome(),
        top, p.bills(), p.ownMoves(), p.messagesRead(), null, p.firstBudgetMonth(),
        p.firstMonthReduced(), null, unsorted);
  }

  private String write(StartingPicture picture) {
    try {
      return json.writeValueAsString(picture);
    } catch (JsonProcessingException e) {
      throw new IllegalStateException("Starting picture could not be written", e);
    }
  }

  /** Used by sorting helpers in tests. */
  static final Comparator<StartingPicture.Bill> BY_DUE =
      Comparator.comparing(StartingPicture.Bill::nextDueOn, Comparator.nullsLast(Comparator.naturalOrder()));
}
