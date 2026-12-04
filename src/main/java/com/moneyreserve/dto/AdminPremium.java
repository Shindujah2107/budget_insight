package com.moneyreserve.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

/**
 * Admin → Customers → Premium (V1.35.0): one customer's Premium, its grants and history, and the
 * requests to grant, extend and revoke. Super Admin only. The phone number is shown masked.
 */
public final class AdminPremium {

  private AdminPremium() {}

  /**
   * One customer's Premium.
   *
   * @param premiumNow whether Premium is in force today
   * @param source GRANT (from the dashboard) or SETTINGS (the server's list), when in force
   * @param until the last day of the grant in force, when from a grant
   */
  @JsonInclude(JsonInclude.Include.NON_NULL)
  public record Customer(
      /** Opaque reference for the grant endpoints (the path, never a request body). */
      UUID ref,
      String name,
      String phone,
      boolean premiumNow,
      String source,
      LocalDate until,
      List<Grant> grants,
      List<Event> history) {}

  /** A grant; status ACTIVE, UPCOMING, ENDED or REVOKED on today's date. */
  @JsonInclude(JsonInclude.Include.NON_NULL)
  public record Grant(
      UUID id,
      String reason,
      String reference,
      LocalDate startsOn,
      LocalDate endsOn,
      String status,
      OffsetDateTime createdAt,
      OffsetDateTime revokedAt) {}

  /** One history line: GRANTED, EXTENDED or REVOKED, with the staff member who did it. */
  @JsonInclude(JsonInclude.Include.NON_NULL)
  public record Event(
      String action, String reason, String reference, LocalDate startsOn, LocalDate endsOn, String by, OffsetDateTime at) {}

  /** For the "Active and upcoming" list: a grant with whose it is. */
  @JsonInclude(JsonInclude.Include.NON_NULL)
  public record Listed(UUID ref, String name, String phone, Grant grant) {}

  /** Grant Premium to the customer named in the path. {@code startsOn} defaults to today. */
  public record GrantInput(
      @NotBlank @Pattern(regexp = "PAYMENT_RECEIVED|TESTER|COMPLIMENTARY") String reason,
      @Size(max = 120) String reference,
      LocalDate startsOn,
      @NotNull LocalDate endsOn) {}

  /** Move a grant's last day later. */
  public record ExtendInput(@NotNull LocalDate endsOn, @Size(max = 120) String reference) {}
}
