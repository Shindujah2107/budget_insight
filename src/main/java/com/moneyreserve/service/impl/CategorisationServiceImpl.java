package com.moneyreserve.service.impl;

import com.moneyreserve.config.InsightsProperties;
import com.moneyreserve.domain.BiCategory;
import com.moneyreserve.domain.CategorySource;
import com.moneyreserve.domain.BiMerchantCategoryMap;
import com.moneyreserve.repository.BiCategoryRepository;
import com.moneyreserve.repository.BiMerchantCategoryMapRepository;
import com.moneyreserve.service.CategorisationInput;
import com.moneyreserve.service.CategorisationService;
import com.moneyreserve.service.calc.MerchantRuleMatcher;
import com.moneyreserve.service.calc.MessageTypeCategories;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Categorisation in five layers:
 *
 * <ol>
 *   <li><b>L0 message type</b>: types configured in {@code
 *       moneyreserve.insights.categorisation.message-type-categories} (ATM receipts, CRM deposits,
 *       account charges) are decided by type alone, because their "merchant" is a location or a fee
 *       description;
 *   <li><b>L1 merchant clean-up</b>: {@link com.moneyreserve.service.calc.MerchantText};
 *   <li><b>L2–L4 rules</b>: channel/fee, brand/biller and generic keyword rules in the merchant map,
 *       all tried, the winner chosen by level, then specificity, then priority ({@link
 *       MerchantRuleMatcher#ranking});
 *   <li><b>L5</b>: {@code OTHER}, reported to the admin as uncategorised merchants.
 * </ol>
 *
 * <p>A rule whose category is inactive is skipped and the next-best rule is used.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CategorisationServiceImpl implements CategorisationService {

  private final BiMerchantCategoryMapRepository merchantMaps;
  private final BiCategoryRepository categories;
  private final InsightsProperties properties;

  /**
   * The rule matching shared with the admin's "Test this rule" ({@link MerchantRuleMatcher}),
   * including its cache of compiled patterns. A field, not a constructor dependency: it holds no
   * configuration, only the cache.
   */
  private final MerchantRuleMatcher matcher = new MerchantRuleMatcher();

  /**
   * Customers' own merchant choices. Optional so the rule engine can be built on its own in tests;
   * without it there are simply no personal choices.
   */
  @org.springframework.beans.factory.annotation.Autowired(required = false)
  private com.moneyreserve.repository.BiUserMerchantCategoryRepository userChoices;

  @Override
  @Transactional(propagation = Propagation.SUPPORTS, readOnly = true)
  public Decision decide(UUID userId, CategorisationInput input) {
    String key = input == null ? null : MerchantRuleMatcher.normalise(input.merchant());
    // A channel word ("Card payment") names no shop: an old choice saved for one never applies.
    if (userChoices != null && userId != null && key != null
        && !MerchantRuleMatcher.isGeneric(key)) {
      Optional<BiCategory> chosen =
          userChoices
              .findByUserIdAndMerchantKey(userId, key)
              .flatMap(c -> categories.findById(c.getCategoryId()))
              .filter(c -> Boolean.TRUE.equals(c.getIsActive()))
              .filter(c -> fits(c, input.direction()));
      if (chosen.isPresent()) {
        return new Decision(chosen.get(), CategorySource.USER);
      }
    }
    return decide(input);
  }

  @Override
  @Transactional
  public String remember(UUID userId, String merchant, UUID categoryId) {
    String key = MerchantRuleMatcher.normalise(merchant);
    // Never remember a channel word as a shop: one choice would move every card payment (BUG-049).
    if (userChoices == null || userId == null || key == null || MerchantRuleMatcher.isGeneric(key)) {
      return null;
    }
    String stored = key.length() > 128 ? key.substring(0, 128) : key;
    java.time.OffsetDateTime now = java.time.OffsetDateTime.now();
    com.moneyreserve.domain.BiUserMerchantCategory choice =
        userChoices
            .findByUserIdAndMerchantKey(userId, stored)
            .orElseGet(
                () ->
                    com.moneyreserve.domain.BiUserMerchantCategory.builder()
                        .id(UUID.randomUUID())
                        .userId(userId)
                        .merchantKey(stored)
                        .createdAt(now)
                        .build());
    choice.setCategoryId(categoryId);
    choice.setUpdatedAt(now);
    userChoices.save(choice);
    return stored;
  }

  @Override
  @Transactional(propagation = Propagation.SUPPORTS, readOnly = true)
  public Decision decide(CategorisationInput input) {
    if (input == null) {
      return new Decision(fallback(), CategorySource.FALLBACK);
    }

    // ---- Money in that the bank calls a salary is Salary (V1.36.0).
    if (com.moneyreserve.domain.TxnDirection.CREDIT.equals(input.direction()) && salary(input.merchant())) {
      Optional<BiCategory> salary =
          categories.findByCodeAndIsActiveTrue(BiCategory.SALARY_CODE).filter(BiCategory::isIncome);
      if (salary.isPresent()) {
        return new Decision(salary.get(), CategorySource.RULE);
      }
    }

    // ---- L0: decided by message type alone.
    Optional<BiCategory> byType =
        byMessageType(input.messageType()).filter(c -> fits(c, input.direction()));
    if (byType.isPresent()) {
      return new Decision(byType.get(), CategorySource.RULE);
    }

    if (MerchantRuleMatcher.normalise(input.merchant()) == null) {
      return new Decision(fallback(), CategorySource.FALLBACK);
    }

    // ---- L1–L4: every active rule tried, best match first.
    List<MerchantRuleMatcher.Match<BiMerchantCategoryMap>> ranked =
        matcher.ranked(
            merchantMaps.findAllByIsActiveTrueOrderByPriorityAsc(),
            r -> r.getPriority() == null ? null : (int) r.getPriority(),
            BiMerchantCategoryMap::getMatchType,
            BiMerchantCategoryMap::getMerchantPattern,
            input.merchant(),
            Comparator.comparing(
                BiMerchantCategoryMap::getId, Comparator.nullsLast(Comparator.<UUID>naturalOrder())));

    for (MerchantRuleMatcher.Match<BiMerchantCategoryMap> match : ranked) {
      BiMerchantCategoryMap rule = match.rule();
      Optional<BiCategory> hit = categories.findById(rule.getCategoryId());
      if (hit.isPresent() && !fits(hit.get(), input.direction())) {
        continue; // an income category never names money going out
      }
      if (hit.isPresent() && Boolean.TRUE.equals(hit.get().getIsActive())) {
        return new Decision(hit.get(), CategorySource.RULE);
      }
      // A rule pointing at a retired category is a data defect in reference data we control,
      // so it is an error even though the request itself still succeeds on the next rule.
      log.error("Insights merchant rule {} points at an inactive category; skipping", rule.getId());
    }
    // ---- L5. Deliberately not logged. This runs once per ingested message, so a line here would be
    // the highest-volume statement in the service; the admin's uncategorised-merchant report
    // aggregates these instead.
    return new Decision(fallback(), CategorySource.FALLBACK);
  }

  private static final java.util.regex.Pattern SALARY =
      java.util.regex.Pattern.compile("(?<![A-Z])SALAR(?:Y|IES)(?![A-Z])");

  /** True when the bank's text for money in says it is a salary ("SALARY ACME LANKA PVT LTD"). */
  static boolean salary(String merchant) {
    String key = MerchantRuleMatcher.normalise(merchant);
    return key != null && SALARY.matcher(key).find();
  }

  /** Income categories (Salary, Business…) are only for money coming in. */
  private static boolean fits(BiCategory category, com.moneyreserve.domain.TxnDirection direction) {
    return !category.isIncome() || com.moneyreserve.domain.TxnDirection.CREDIT.equals(direction);
  }

  @Override
  @Transactional(propagation = Propagation.SUPPORTS, readOnly = true)
  public BiCategory fallback() {
    return categories
        .findByCodeAndIsActiveTrue(BiCategory.OTHER_CODE)
        .orElseThrow(
            () ->
                new IllegalStateException(
                    "Budget Insights reference data is incomplete: category '"
                        + BiCategory.OTHER_CODE
                        + "' is missing or inactive. Check migration V1.0.1."));
  }

  @Override
  public void refresh() {
    matcher.clear();
    log.info("Insights merchant-rule matcher cache cleared; rules reload on next use");
  }

  // ---------------------------------------------------------------------------------

  private Optional<BiCategory> byMessageType(String messageType) {
    Map<String, String> configured =
        properties == null ? null : properties.getCategorisation().getMessageTypeCategories();
    String code = MessageTypeCategories.codeFor(configured, messageType).orElse(null);
    if (code == null) {
      return Optional.empty();
    }
    if (BiCategory.OTHER_CODE.equals(code)) {
      return Optional.of(fallback());
    }
    Optional<BiCategory> category = categories.findByCodeAndIsActiveTrue(code);
    if (category.isEmpty()) {
      log.error(
          "Insights message type {} is configured for category {}, which is missing or inactive; using merchant rules",
          messageType,
          code);
    }
    return category;
  }
}
