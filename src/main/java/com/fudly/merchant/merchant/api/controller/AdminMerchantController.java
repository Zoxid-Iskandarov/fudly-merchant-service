package com.fudly.merchant.merchant.api.controller;

import com.fudly.merchant.merchant.api.dto.MerchantFilter;
import com.fudly.merchant.merchant.api.dto.MerchantResponse;
import com.fudly.merchant.shared.api.PageResponse;
import com.fudly.merchant.merchant.api.dto.UpdateMerchantStatusRequest;
import com.fudly.merchant.merchant.application.MerchantService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/admin/merchants")
@RequiredArgsConstructor
public class AdminMerchantController {
    private final MerchantService merchantService;

    @GetMapping
    @PreAuthorize("hasRole('ADMIN')")
    public PageResponse<MerchantResponse> getMerchants(
            @ModelAttribute MerchantFilter filter,
            @PageableDefault(size = 20, sort = "createdAt", direction = Sort.Direction.DESC) Pageable pageable) {
        return merchantService.getMerchants(filter, pageable);
    }

    @PatchMapping("/{merchantId}/status")
    @PreAuthorize("hasRole('ADMIN')")
    public MerchantResponse updateMerchantStatus(
            @PathVariable("merchantId") UUID merchantId,
            @Valid @RequestBody UpdateMerchantStatusRequest request) {
        return merchantService.updateMerchantStatusAsAdmin(merchantId, request.status());
    }
}
