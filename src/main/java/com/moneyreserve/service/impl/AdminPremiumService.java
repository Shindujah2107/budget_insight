package com.moneyreserve.service.impl;

import com.moneyreserve.config.InsightsProperties;
import com.moneyreserve.domain.BiAppUser;
import com.moneyreserve.domain.BiPremiumGrant;
import com.moneyreserve.domain.BiPremiumGrantEvent;
import com.moneyreserve.dto.AdminPremium;
import com.moneyreserve.exception.BudgetInsightsException;
import com.moneyreserve.exception.ErrorCode;
import com.moneyreserve.repository.BiAppUserRepository;
import com.moneyreserve.repository.BiPremiumGrantEventRepository;
import com.moneyreserve.repository.BiPremiumGrantRepository;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Admin → Customers → Premium (V1.35.0). A Super Admin finds a customer by mobile number and grants
 * Premium for a period with a reason (payment received, tester, complimentary) and an optional
 * reference, extends it or revokes it. Every change is a history line with who did it and when.
 *
 * <p>Rules: a grant is at most {@value #MAX_DAYS} days, starts no earlier than {@value #BACKDATE_DAYS}
 * days ago, and may not overlap another grant that is not revoked (extend that one instead).
 * Entitlement itself is {@link PremiumEntitlements}; nothing the app sends counts.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AdminPremiumService {

  static final int MAX_DAYS = 3 * 366;
  static final int BACKDATE_DAYS = 31;

  private final InsightsProperties properties;
  private final BiAppUserRepository users;
  private final BiPremiumGrantRepository grants;
  private final BiPremiumGrantEventRepository events;
  private final PremiumEntitlements entitlements;

  private LocalDate today() {
    return LocalDate.now(properties.zoneId());
  }

  @Transactional(readOnly = true)
  public AdminPremium.Customer find(String phone) {
    String e164;
    try {
      e164 = AuthServiceImpl.normalisePhone(phone);
    } catch (BudgetInsightsException e) {
      throw new BudgetInsightsException(ErrorCode.ADMIN_PREMIUM_CUSTOMER_NOT_FOUND);
    }
    BiAppUser user =
        users.findByPhone(e164).orElseThrow(() -> new BudgetInsightsException(ErrorCode.ADMIN_PREMIUM_CUSTOMER_NOT_FOUND));
    return view(user);
  }

  @Transactional
  public AdminPremium.Customer grant(UUID actor, UUID customer, AdminPremium.GrantInput in) {
    BiAppUser user = requireUser(customer);
    LocalDate today = today();
    LocalDate starts = in.startsOn() == null ? today : in.startsOn();
    checkPeriod(starts, in.endsOn(), today);
    for (BiPremiumGrant g : grants.findAllByUserIdOrderByStartsOnDesc(user.getId())) {
      if (g.getRevokedAt() == null && !g.getEndsOn().isBefore(starts) && !g.getStartsOn().isAfter(in.endsOn())) {
        throw new BudgetInsightsException(ErrorCode.ADMIN_PREMIUM_OVERLAP);
      }
    }
    OffsetDateTime now = OffsetDateTime.now();
    BiPremiumGrant g =
        grants.save(
            BiPremiumGrant.builder()
                .id(UUID.randomUUID())
                .userId(user.getId())
                .reason(in.reason())
                .reference(clean(in.reference()))
                .startsOn(starts)
                .endsOn(in.endsOn())
                .createdAt(now)
                .createdBy(actor)
                .build());
    record(g, BiPremiumGrantEvent.Action.GRANTED, actor, now);
    log.info("bi-admin premium granted reason={} days={}", g.getReason(), g.getEndsOn().toEpochDay() - g.getStartsOn().toEpochDay() + 1);
    return view(user);
  }

  @Transactional
  public AdminPremium.Customer extend(UUID actor, UUID grantId, AdminPremium.ExtendInput in) {
    BiPremiumGrant g = requireOpen(grantId);
    if (!in.endsOn().isAfter(g.getEndsOn())) {
      throw new BudgetInsightsException(ErrorCode.ADMIN_PREMIUM_INVALID, "The new last day must be after the current one.");
    }
    checkPeriod(g.getStartsOn(), in.endsOn(), today());
    for (BiPremiumGrant other : grants.findAllByUserIdOrderByStartsOnDesc(g.getUserId())) {
      if (!other.getId().equals(g.getId())
          && other.getRevokedAt() == null
          && !other.getStartsOn().isAfter(in.endsOn())
          && !other.getEndsOn().isBefore(g.getStartsOn())) {
        throw new BudgetInsightsException(ErrorCode.ADMIN_PREMIUM_OVERLAP);
      }
    }
    g.setEndsOn(in.endsOn());
    if (in.reference() != null && !in.reference().isBlank()) {
      g.setReference(clean(in.reference()));
    }
    grants.save(g);
    record(g, BiPremiumGrantEvent.Action.EXTENDED, actor, OffsetDateTime.now());
    log.info("bi-admin premium extended");
    return view(requireUser(g.getUserId()));
  }

  @Transactional
  public AdminPremium.Customer revoke(UUID actor, UUID grantId) {
    BiPremiumGrant g = requireOpen(grantId);
    OffsetDateTime now = OffsetDateTime.now();
    g.setRevokedAt(now);
    g.setRevokedBy(actor);
    grants.save(g);
    record(g, BiPremiumGrantEvent.Action.REVOKED, actor, now);
    log.info("bi-admin premium revoked");
    return view(requireUser(g.getUserId()));
  }

  /** Grants in force today or starting later, soonest end first, with whose they are. */
  @Transactional(readOnly = true)
  public List<AdminPremium.Listed> current() {
    LocalDate today = today();
    Map<UUID, BiAppUser> byId = new HashMap<>();
    return grants.findAllByRevokedAtIsNullOrderByEndsOnAsc().stream()
        .filter(g -> !g.getEndsOn().isBefore(today))
        .map(
            g -> {
              BiAppUser u = byId.computeIfAbsent(g.getUserId(), id -> users.findById(id).orElse(null));
              return new AdminPremium.Listed(
                  g.getUserId(),
                  u == null ? null : u.getFullName(),
                  u == null ? null : AuthServiceImpl.maskPhone(u.getPhone()),
                  grantView(g, today));
            })
        .toList();
  }

  // ---------------------------------------------------------------------------------

  private void checkPeriod(LocalDate starts, LocalDate ends, LocalDate today) {
    if (ends == null
        || ends.isBefore(starts)
        || ends.isBefore(today)
        || starts.isBefore(today.minusDays(BACKDATE_DAYS))
        || ends.toEpochDay() - starts.toEpochDay() + 1 > MAX_DAYS) {
      throw new BudgetInsightsException(ErrorCode.ADMIN_PREMIUM_INVALID);
    }
  }

  private BiAppUser requireUser(UUID id) {
    return users.findById(id).orElseThrow(() -> new BudgetInsightsException(ErrorCode.ADMIN_PREMIUM_CUSTOMER_NOT_FOUND));
  }

  private BiPremiumGrant requireOpen(UUID id) {
    BiPremiumGrant g =
        grants
            .findById(id)
            .orElseThrow(() -> new BudgetInsightsException(ErrorCode.ADMIN_CONFIG_NOT_FOUND, "That Premium grant does not exist."));
    if (g.getRevokedAt() != null || g.getEndsOn().isBefore(today())) {
      throw new BudgetInsightsException(ErrorCode.ADMIN_PREMIUM_GRANT_CLOSED);
    }
    return g;
  }

  private void record(BiPremiumGrant g, BiPremiumGrantEvent.Action action, UUID actor, OffsetDateTime at) {
    events.save(
        BiPremiumGrantEvent.builder()
            .id(UUID.randomUUID())
            .grantId(g.getId())
            .userId(g.getUserId())
            .action(action.name())
            .reason(g.getReason())
            .reference(g.getReference())
            .startsOn(g.getStartsOn())
            .endsOn(g.getEndsOn())
            .actor(actor)
            .at(at)
            .build());
  }

  private static String clean(String reference) {
    if (reference == null) return null;
    String v = reference.trim().replaceAll("\\s+", " ");
    return v.isEmpty() ? null : v.length() > 120 ? v.substring(0, 120) : v;
  }

  private AdminPremium.Customer view(BiAppUser user) {
    LocalDate today = today();
    List<BiPremiumGrant> all = grants.findAllByUserIdOrderByStartsOnDesc(user.getId());
    BiPremiumGrant inForce = all.stream().filter(g -> g.activeOn(today)).findFirst().orElse(null);
    boolean listed = entitlements.listed(user.getId(), today);
    Map<UUID, String> staff = new HashMap<>();
    List<AdminPremium.Event> history =
        events.findAllByUserIdOrderByAtDesc(user.getId()).stream()
            .map(
                e ->
                    new AdminPremium.Event(
                        e.getAction(),
                        e.getReason(),
                        e.getReference(),
                        e.getStartsOn(),
                        e.getEndsOn(),
                        staff.computeIfAbsent(
                            e.getActor(),
                            id -> users.findById(id).map(BiAppUser::getFullName).orElse("Staff member")),
                        e.getAt()))
            .toList();
    return new AdminPremium.Customer(
        user.getId(),
        user.getFullName(),
        AuthServiceImpl.maskPhone(user.getPhone()),
        inForce != null || listed,
        inForce != null ? "GRANT" : listed ? "SETTINGS" : null,
        inForce != null ? inForce.getEndsOn() : null,
        all.stream().map(g -> grantView(g, today)).toList(),
        history);
  }

  private static AdminPremium.Grant grantView(BiPremiumGrant g, LocalDate today) {
    String status =
        g.getRevokedAt() != null
            ? "REVOKED"
            : g.getEndsOn().isBefore(today) ? "ENDED" : g.getStartsOn().isAfter(today) ? "UPCOMING" : "ACTIVE";
    return new AdminPremium.Grant(
        g.getId(), g.getReason(), g.getReference(), g.getStartsOn(), g.getEndsOn(), status, g.getCreatedAt(), g.getRevokedAt());
  }
}
