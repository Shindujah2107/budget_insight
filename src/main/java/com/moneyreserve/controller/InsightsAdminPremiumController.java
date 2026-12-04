package com.moneyreserve.controller;

import com.moneyreserve.config.AdminRoles;
import com.moneyreserve.config.Caller;
import com.moneyreserve.dto.AdminPremium;
import com.moneyreserve.common.dto.ApiResponse;
import com.moneyreserve.service.impl.AdminPremiumService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Budget Insights admin — Customers › Premium (V1.35.0). Super Admin only ({@code SecurityConfig}):
 * find a customer by mobile number, grant Premium for a period with a reason, extend, revoke. Every
 * change is logged with who did it.
 */
@Tag(name = "Budget Insights admin — Premium", description = "Super Admin only")
@RestController
@RequestMapping(AdminRoles.BASE_PATH + "/premium")
@RequiredArgsConstructor
@Validated
public class InsightsAdminPremiumController {

  private final AdminPremiumService premium;

  @Operation(summary = "A customer's Premium by mobile number: in force now, grants and history")
  @GetMapping("/customer")
  public ResponseEntity<ApiResponse<AdminPremium.Customer>> customer(@RequestParam String phone) {
    return AdminHttp.ok(premium.find(phone));
  }

  @Operation(summary = "Premium in force today or starting later, soonest end first")
  @GetMapping("/grants")
  public ResponseEntity<ApiResponse<List<AdminPremium.Listed>>> current() {
    return AdminHttp.ok(premium.current());
  }

  @Operation(summary = "Grant Premium for a period with a reason (payment received, tester, complimentary)")
  @PostMapping("/customers/{ref}/grants")
  public ResponseEntity<ApiResponse<AdminPremium.Customer>> grant(
      @AuthenticationPrincipal Caller caller,
      @PathVariable UUID ref,
      @Valid @RequestBody AdminPremium.GrantInput input) {
    return AdminHttp.created(premium.grant(AdminHttp.userId(caller), ref, input));
  }

  @Operation(summary = "Extend a Premium grant to a later last day")
  @PostMapping("/grants/{id}/extend")
  public ResponseEntity<ApiResponse<AdminPremium.Customer>> extend(
      @AuthenticationPrincipal Caller caller,
      @PathVariable UUID id,
      @Valid @RequestBody AdminPremium.ExtendInput input) {
    return AdminHttp.ok(premium.extend(AdminHttp.userId(caller), id, input));
  }

  @Operation(summary = "Revoke a Premium grant now")
  @PostMapping("/grants/{id}/revoke")
  public ResponseEntity<ApiResponse<AdminPremium.Customer>> revoke(
      @AuthenticationPrincipal Caller caller, @PathVariable UUID id) {
    return AdminHttp.ok(premium.revoke(AdminHttp.userId(caller), id));
  }
}
