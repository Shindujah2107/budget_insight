package com.moneyreserve.service.impl;

import com.moneyreserve.config.InsightsProperties;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * Whether a customer is entitled to Premium-only features, decided on the server only.
 *
 * <p>There is no subscription, trial or grace-period record in MoneyReserve yet, and nothing the
 * app sends (an "isPremium" flag) is trusted. Until subscriptions exist, the only entitled
 * customers are those the operator lists in {@code moneyreserve.insights.premium.user-ids}, each
 * optionally with the last day it is valid ({@code <userId>@2026-12-31}); the list is empty by
 * default, so Premium-only features are closed to everyone. When subscriptions arrive, this is the
 * one class to change.
 *
 * <p>Since V1.35.0 a Super Admin can also grant Premium from the admin dashboard ({@code
 * bi_premium_grant}): a customer is entitled when they are on the settings list <em>or</em> have a
 * grant in force on that day.
 *
 * <p>Since V1.37.0 the budget policy can open Pro to everyone for an early-access period ({@code
 * proEarlyAccessUntil}, through that day): while it runs every customer is entitled. Grants and
 * the settings list keep working beside it, and once it ends only they count again.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class PremiumEntitlements {

  private final InsightsProperties properties;
  private final com.moneyreserve.repository.BiPremiumGrantRepository grants;
  private final BudgetPolicyProvider policy;

  /** The last day of Pro early access when it runs on {@code today}, else null. */
  public LocalDate earlyAccessUntil(LocalDate today) {
    LocalDate until = policy.current().proEarlyAccessUntil();
    return until != null && today != null && !today.isAfter(until) ? until : null;
  }

  /** Entitled on {@code today} (the app's calendar day). */
  public boolean hasPremium(UUID userId, LocalDate today) {
    if (userId == null) {
      return false;
    }
    return earlyAccessUntil(today) != null
        || listed(userId, today)
        || grants.findAllByUserIdOrderByStartsOnDesc(userId).stream().anyMatch(g -> g.activeOn(today));
  }

  /**
   * What the customer's app shows about Premium (QA BUG-035): active today, and the last day of the
   * grant in force (null for an open-ended settings entry, or when not active). Holds no staff
   * names, reasons or references. {@code earlyAccessUntil}: the last day of Pro early access while
   * it runs (the app says "Early access · free until ..."), else null.
   */
  public Status status(UUID userId, LocalDate today) {
    if (userId == null) {
      return new Status(false, null, null);
    }
    LocalDate early = earlyAccessUntil(today);
    LocalDate grantEnd =
        grants.findAllByUserIdOrderByStartsOnDesc(userId).stream()
            .filter(g -> g.activeOn(today))
            .map(com.moneyreserve.domain.BiPremiumGrant::getEndsOn)
            .max(LocalDate::compareTo)
            .orElse(null);
    if (grantEnd != null) {
      return new Status(true, grantEnd, early);
    }
    boolean listed = listed(userId, today);
    return new Status(listed || early != null, listed ? null : early, early);
  }

  public record Status(boolean active, LocalDate endsOn, LocalDate earlyAccessUntil) {}

  /** On the operator's settings list (moneyreserve.insights.premium.user-ids). */
  boolean listed(UUID userId, LocalDate today) {
    for (String raw : properties.getPremium().getUserIds()) {
      if (raw == null || raw.isBlank()) {
        continue;
      }
      String entry = raw.trim();
      int at = entry.indexOf('@');
      String id = at < 0 ? entry : entry.substring(0, at);
      if (!id.equalsIgnoreCase(userId.toString())) {
        continue;
      }
      if (at < 0) {
        return true;
      }
      try {
        return !today.isAfter(LocalDate.parse(entry.substring(at + 1)));
      } catch (DateTimeParseException e) {
        log.warn("Premium entitlement entry has an unreadable end date; treated as not entitled");
        return false;
      }
    }
    return false;
  }
}
