package com.fudly.merchant.branch.api.controller;

import com.fudly.merchant.branch.api.dto.BranchStaffResponse;
import com.fudly.merchant.shared.security.CurrentUserProvider;
import com.fudly.merchant.branch.application.BranchStaffService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.net.URI;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/branches/{branchId}/staff")
@RequiredArgsConstructor
public class BranchStaffController {
    private final BranchStaffService branchStaffService;

    @GetMapping
    @PreAuthorize("hasRole('MERCHANT_OWNER')")
    public List<BranchStaffResponse> getStaff(
            @PathVariable("branchId") UUID branchId,
            @AuthenticationPrincipal Jwt jwt) {
        return branchStaffService.getStaff(branchId, CurrentUserProvider.getUserId(jwt));
    }

    @PostMapping("/{userId}")
    @PreAuthorize("hasRole('MERCHANT_OWNER')")
    public ResponseEntity<BranchStaffResponse> addStaff(
            @PathVariable("branchId") UUID branchId,
            @PathVariable("userId") UUID userId,
            @AuthenticationPrincipal Jwt jwt) {
        BranchStaffResponse response = branchStaffService.addStaff(branchId, userId, CurrentUserProvider.getUserId(jwt));
        URI location = ServletUriComponentsBuilder.fromCurrentRequest()
                .build()
                .toUri();

        return ResponseEntity.created(location)
                .body(response);
    }

    @DeleteMapping("/{userId}")
    @PreAuthorize("hasRole('MERCHANT_OWNER')")
    public ResponseEntity<Void> removeStaff(
            @PathVariable("branchId") UUID branchId,
            @PathVariable("userId") UUID userId,
            @AuthenticationPrincipal Jwt jwt) {
        branchStaffService.removeStaff(branchId, userId, CurrentUserProvider.getUserId(jwt));

        return ResponseEntity.noContent().build();
    }
}
