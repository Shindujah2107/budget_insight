package com.moneyreserve.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/**
 * The figures the phone read from the three months of bank SMS before tracking started (V1.34.0):
 * amount, direction, date, bank, message type and merchant, as the parser found them. They are
 * used once to compute the starting picture and are not stored.
 */
public record StartingPictureRequest(@NotNull @Size(max = 3000) List<@Valid Item> items) {

  public record Item(
      @NotNull @DecimalMin("0.00") @Digits(integer = 17, fraction = 2) BigDecimal amount,
      @NotNull @Pattern(regexp = "^(DEBIT|CREDIT)$") String direction,
      @NotNull LocalDate txnDate,
      @Size(max = 16) String bankCode,
      @Size(max = 32) String messageType,
      @Size(max = 128) String merchant) {}
}
