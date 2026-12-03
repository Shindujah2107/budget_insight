package com.moneyreserve.controller;

import com.moneyreserve.common.dto.ApiResponse;
import com.moneyreserve.config.Caller;
import com.moneyreserve.config.InsightsProperties;
import com.moneyreserve.dto.StartingBudgetRequest;
import com.moneyreserve.dto.StartingPictureRequest;
import com.moneyreserve.exception.CallerUnidentifiedException;
import com.moneyreserve.service.impl.StartingPictureService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * The starting picture (V1.34.0): the customer's usual month from the three months before they
 * started tracking, built once from figures the phone read, and the first budget set from it.
 * Owner-scoped: the customer comes from the access token.
 */
@RestController
@RequestMapping("/api/insights/starting-picture")
@Tag(name = "Starting picture", description = "The usual month before tracking started, and the first budget")
@RequiredArgsConstructor
@Validated
public class StartingPictureController {

  private final InsightsProperties properties;
  private final StartingPictureService pictures;

  @Operation(summary = "The customer's starting picture (data is null when none was built)")
  @GetMapping
  public ResponseEntity<?> get(@AuthenticationPrincipal Caller caller) {
    ResponseEntity<?> refused = guard(caller);
    return refused != null ? refused : ok(pictures.get(caller).orElse(null));
  }

  @Operation(summary = "Build the starting picture once from the phone's figures (nothing else is kept)")
  @PostMapping
  public ResponseEntity<?> build(
      @AuthenticationPrincipal Caller caller, @Valid @RequestBody StartingPictureRequest request) {
    ResponseEntity<?> refused = guard(caller);
    return refused != null ? refused : ok(pictures.build(caller, request));
  }

  @Operation(summary = "Set the first budget with the first-month rule")
  @PostMapping("/budget")
  public ResponseEntity<?> budget(
      @AuthenticationPrincipal Caller caller, @Valid @RequestBody StartingBudgetRequest request) {
    ResponseEntity<?> refused = guard(caller);
    return refused != null ? refused : ok(pictures.applyBudget(caller, request));
  }

  private ResponseEntity<?> guard(Caller caller) {
    if (caller == null || caller.userId() == null) {
      throw new CallerUnidentifiedException("This endpoint needs a signed-in customer.");
    }
    if (!properties.isEnabled()) {
      return ResponseEntity.status(HttpStatus.NOT_FOUND)
          .body(ApiResponse.<Void>builder().success(false).message("Budget Insights is not available.").build());
    }
    return null;
  }

  private static <T> ResponseEntity<ApiResponse<T>> ok(T data) {
    return ResponseEntity.ok(ApiResponse.<T>builder().success(true).data(data).build());
  }
}
