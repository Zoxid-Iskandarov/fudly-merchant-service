package com.fudly.merchant.merchant.api.controller;

import com.fudly.merchant.merchant.api.dto.CreateMerchantRequest;
import com.fudly.merchant.merchant.api.dto.MerchantResponse;
import com.fudly.merchant.merchant.api.dto.UpdateMerchantRequest;
import com.fudly.merchant.shared.security.CurrentUserProvider;
import com.fudly.merchant.merchant.application.MerchantService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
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
@RequestMapping("/api/v1/merchants")
@RequiredArgsConstructor
public class MerchantController {
    private final MerchantService merchantService;

    @PostMapping
    @PreAuthorize("hasRole('MERCHANT_OWNER')")
    public ResponseEntity<MerchantResponse> createMerchant(
            @Valid @RequestBody CreateMerchantRequest request,
            @AuthenticationPrincipal Jwt jwt) {
        MerchantResponse response = merchantService.createMerchant(request, CurrentUserProvider.getUserId(jwt));
        URI location = ServletUriComponentsBuilder.fromCurrentRequest()
                .path("/{merchantId}")
                .buildAndExpand(response.id())
                .toUri();

        return ResponseEntity.created(location)
                .body(response);
    }

    @GetMapping("/mine")
    @PreAuthorize("hasRole('MERCHANT_OWNER')")
    public List<MerchantResponse> getMyMerchants(@AuthenticationPrincipal Jwt jwt) {
        return merchantService.getMerchantsByOwnerId(CurrentUserProvider.getUserId(jwt));
    }

    @GetMapping("/{merchantId}")
    @PreAuthorize("hasAnyRole('CUSTOMER', 'MERCHANT_STAFF', 'MERCHANT_OWNER', 'ADMIN')")
    public MerchantResponse getMerchantById(
            @PathVariable("merchantId") UUID merchantId,
            @AuthenticationPrincipal Jwt jwt) {
        return merchantService.getMerchantById(merchantId, CurrentUserProvider.getCurrentUser(jwt));
    }

    @PutMapping("/{merchantId}")
    @PreAuthorize("hasRole('MERCHANT_OWNER')")
    public MerchantResponse updateMerchant(
            @PathVariable("merchantId") UUID merchantId,
            @Valid @RequestBody UpdateMerchantRequest request,
            @AuthenticationPrincipal Jwt jwt) {
        return merchantService.updateMerchant(merchantId, request, CurrentUserProvider.getUserId(jwt));
    }

    @PostMapping("/{merchantId}/close")
    @PreAuthorize("hasRole('MERCHANT_OWNER')")
    public MerchantResponse closeMerchant(
            @PathVariable("merchantId") UUID merchantId,
            @AuthenticationPrincipal Jwt jwt) {
        return merchantService.closeMerchantAsOwner(merchantId, CurrentUserProvider.getUserId(jwt));
    }
}
