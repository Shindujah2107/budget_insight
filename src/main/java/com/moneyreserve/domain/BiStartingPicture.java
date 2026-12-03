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
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/**
 * A customer's starting picture (V1.34.0): summary numbers from the three months of bank SMS before
 * they started tracking (usual month, top categories, bills spotted, suggested budget). Built once
 * from figures the phone sends; no message, merchant list or transaction is kept.
 */
@Entity
@Table(name = "bi_starting_picture")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class BiStartingPicture {

  @Id
  @Column(name = "user_id", nullable = false)
  private UUID userId;

  @Column(name = "built_at", nullable = false)
  private OffsetDateTime builtAt;

  @Column(name = "period_from", nullable = false)
  private LocalDate periodFrom;

  @Column(name = "period_to", nullable = false)
  private LocalDate periodTo;

  @JdbcTypeCode(SqlTypes.JSON)
  @Column(name = "summary", nullable = false, columnDefinition = "jsonb")
  private String summary;
}
