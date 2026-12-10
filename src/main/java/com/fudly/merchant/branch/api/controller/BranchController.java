package com.fudly.merchant.branch.api.controller;

import com.fudly.merchant.branch.api.dto.BranchResponse;
import com.fudly.merchant.branch.api.dto.CreateBranchRequest;
import com.fudly.merchant.branch.api.dto.UpdateBranchRequest;
import com.fudly.merchant.branch.api.dto.UpdateBranchStatusRequest;
import com.fudly.merchant.shared.security.CurrentUserProvider;
import com.fudly.merchant.branch.application.BranchService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.net.URI;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class BranchController {
    private final BranchService branchService;

    @GetMapping("/merchants/{merchantId}/branches")
    @PreAuthorize("hasAnyRole('CUSTOMER', 'MERCHANT_STAFF', 'MERCHANT_OWNER', 'ADMIN')")
    public List<BranchResponse> getBranchesByMerchant(
            @PathVariable("merchantId") UUID merchantId,
            @AuthenticationPrincipal Jwt jwt) {
        return branchService.getBranchesByMerchantId(merchantId, CurrentUserProvider.getCurrentUser(jwt));
    }

    @PostMapping("/merchants/{merchantId}/branches")
    @PreAuthorize("hasRole('MERCHANT_OWNER')")
    public ResponseEntity<BranchResponse> createBranch(
            @PathVariable("merchantId") UUID merchantId,
            @Valid @RequestBody CreateBranchRequest request,
            @AuthenticationPrincipal Jwt jwt) {
        BranchResponse response = branchService.createBranch(merchantId, request, CurrentUserProvider.getUserId(jwt));
        URI location = ServletUriComponentsBuilder.fromCurrentContextPath()
                .path("/api/v1/branches/{branchId}")
                .buildAndExpand(response.id())
                .toUri();

        return ResponseEntity.created(location)
                .body(response);
    }

    @GetMapping("/branches/mine")
    @PreAuthorize("hasRole('MERCHANT_STAFF')")
    public List<BranchResponse> getMyBranches(@AuthenticationPrincipal Jwt jwt) {
        return branchService.getBranchesByStaffId(CurrentUserProvider.getUserId(jwt));
    }

    @GetMapping("/branches/{branchId}")
    @PreAuthorize("hasAnyRole('CUSTOMER', 'MERCHANT_STAFF', 'MERCHANT_OWNER', 'ADMIN')")
    public BranchResponse getBranchById(
            @PathVariable("branchId") UUID branchId,
            @AuthenticationPrincipal Jwt jwt) {
        return branchService.getBranchById(branchId, CurrentUserProvider.getCurrentUser(jwt));
    }

    @PutMapping("/branches/{branchId}")
    @PreAuthorize("hasRole('MERCHANT_OWNER')")
    public BranchResponse updateBranch(
            @PathVariable("branchId") UUID branchId,
            @Valid @RequestBody UpdateBranchRequest request,
            @AuthenticationPrincipal Jwt jwt) {
        return branchService.updateBranch(branchId, request, CurrentUserProvider.getUserId(jwt));
    }

    @PatchMapping("/branches/{branchId}/status")
    @PreAuthorize("hasAnyRole('MERCHANT_OWNER', 'MERCHANT_STAFF')")
    public BranchResponse updateBranchStatus(
            @PathVariable("branchId") UUID branchId,
            @Valid @RequestBody UpdateBranchStatusRequest request,
            @AuthenticationPrincipal Jwt jwt) {
        return branchService.updateBranchStatusAsOwnerOrStaff(branchId, request.status(), CurrentUserProvider.getUserId(jwt));
    }

    @PostMapping("/branches/{branchId}/close")
    @PreAuthorize("hasRole('MERCHANT_OWNER')")
    public BranchResponse closeBranch(
            @PathVariable("branchId") UUID branchId,
            @AuthenticationPrincipal Jwt jwt) {
        return branchService.closeBranchAsOwner(branchId, CurrentUserProvider.getUserId(jwt));
    }
}
