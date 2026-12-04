package com.moneyreserve.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.UUID;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * A Premium grant (V1.35.0): a Super Admin turned Premium on for a customer from {@code startsOn} to
 * {@code endsOn} (inclusive), with a reason and an optional reference (e.g. a payment reference).
 * Revoked grants keep their row; {@link BiPremiumGrantEvent} is the history.
 */
@Entity
@Table(name = "bi_premium_grant")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class BiPremiumGrant {

  /** Why Premium was granted. */
  public enum Reason {
    PAYMENT_RECEIVED,
    TESTER,
    COMPLIMENTARY
  }

  @Id
  @Column(name = "id", nullable = false)
  private UUID id;

  @Column(name = "user_id", nullable = false)
  private UUID userId;

  @Column(name = "reason", nullable = false, length = 32)
  private String reason;

  @Column(name = "reference", length = 120)
  private String reference;

  @Column(name = "starts_on", nullable = false)
  private LocalDate startsOn;

  @Column(name = "ends_on", nullable = false)
  private LocalDate endsOn;

  @Column(name = "created_at", nullable = false)
  private OffsetDateTime createdAt;

  @Column(name = "created_by", nullable = false)
  private UUID createdBy;

  @Column(name = "revoked_at")
  private OffsetDateTime revokedAt;

  @Column(name = "revoked_by")
  private UUID revokedBy;

  /** In force on {@code day}: not revoked and the day inside the period. */
  public boolean activeOn(LocalDate day) {
    return revokedAt == null && !day.isBefore(startsOn) && !day.isAfter(endsOn);
  }
}
