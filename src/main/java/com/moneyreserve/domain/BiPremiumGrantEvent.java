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

/** One line of a customer's Premium history (V1.35.0): granted, extended or revoked, by whom, when. */
@Entity
@Table(name = "bi_premium_grant_event")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class BiPremiumGrantEvent {

  public enum Action {
    GRANTED,
    EXTENDED,
    REVOKED
  }

  @Id
  @Column(name = "id", nullable = false)
  private UUID id;

  @Column(name = "grant_id", nullable = false)
  private UUID grantId;

  @Column(name = "user_id", nullable = false)
  private UUID userId;

  @Column(name = "action", nullable = false, length = 16)
  private String action;

  @Column(name = "reason", nullable = false, length = 32)
  private String reason;

  @Column(name = "reference", length = 120)
  private String reference;

  @Column(name = "starts_on", nullable = false)
  private LocalDate startsOn;

  @Column(name = "ends_on", nullable = false)
  private LocalDate endsOn;

  @Column(name = "actor", nullable = false)
  private UUID actor;

  @Column(name = "at", nullable = false)
  private OffsetDateTime at;
}
