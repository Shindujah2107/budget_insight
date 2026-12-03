package com.moneyreserve.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import java.math.BigDecimal;

/** The monthly budget chosen on the starting-picture screen (V1.34.0); the first-month rule applies. */
public record StartingBudgetRequest(
    @NotNull @DecimalMin("1.00") @Digits(integer = 13, fraction = 2) BigDecimal monthlyBudget,
    /** Optional category limits (V1.35.0), monthly amounts; the reduced first month scales them too. */
    @jakarta.validation.Valid @jakarta.validation.constraints.Size(max = 30)
        java.util.List<UpsertBudgetRequest.CategoryLimit> categoryLimits) {

  public StartingBudgetRequest(BigDecimal monthlyBudget) {
    this(monthlyBudget, null);
  }
}
