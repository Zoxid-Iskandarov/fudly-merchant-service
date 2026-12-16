package com.fudly.merchant.branch.application;

import com.fudly.merchant.branch.domain.exception.BranchNotEditableException;
import com.fudly.merchant.branch.domain.exception.BranchNotFoundException;
import com.fudly.merchant.branch.domain.model.Branch;
import com.fudly.merchant.branch.domain.model.BranchStatus;
import com.fudly.merchant.branch.domain.repository.BranchRepository;
import com.fudly.merchant.merchant.domain.exception.MerchantNotActiveException;
import com.fudly.merchant.merchant.domain.exception.MerchantNotFoundException;
import com.fudly.merchant.merchant.domain.model.Merchant;
import com.fudly.merchant.merchant.domain.model.MerchantStatus;
import com.fudly.merchant.merchant.domain.repository.MerchantRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

@ExtendWith(MockitoExtension.class)
class BranchStateGuardTest {

    @Mock
    private BranchRepository branchRepository;

    @Mock
    private MerchantRepository merchantRepository;

    @InjectMocks
    private BranchStateGuard branchStateGuard;

    @Test
    void getBranchWithMerchantOrThrow_whenBranchExists_shouldReturnBranch() {
        // Arrange
        UUID branchId = UUID.randomUUID();
        Branch branch = branch(branchId, BranchStatus.OPEN);

        doReturn(Optional.of(branch)).when(branchRepository).findWithMerchantById(branchId);

        // Act
        Branch result = branchStateGuard.getBranchWithMerchantOrThrow(branchId);

        // Assert
        assertThat(result).isSameAs(branch);
        verify(branchRepository).findWithMerchantById(branchId);
    }

    @Test
    void getBranchWithMerchantOrThrow_whenBranchNotFound_shouldThrowBranchNotFoundException() {
        // Arrange
        UUID branchId = UUID.randomUUID();

        doReturn(Optional.empty()).when(branchRepository).findWithMerchantById(branchId);

        // Act & Assert
        assertThatThrownBy(() -> branchStateGuard.getBranchWithMerchantOrThrow(branchId))
                .isInstanceOf(BranchNotFoundException.class)
                .hasMessageContaining(branchId.toString());
    }

    @Test
    void getMerchantWithLockOrThrow_whenMerchantExists_shouldReturnMerchant() {
        // Arrange
        UUID merchantId = UUID.randomUUID();
        Merchant merchant = merchant(merchantId, MerchantStatus.ACTIVE);

        doReturn(Optional.of(merchant)).when(merchantRepository).findWithLockById(merchantId);

        // Act
        Merchant result = branchStateGuard.getMerchantWithLockOrThrow(merchantId);

        // Assert
        assertThat(result).isSameAs(merchant);
        verify(merchantRepository).findWithLockById(merchantId);
    }

    @Test
    void getMerchantWithLockOrThrow_whenMerchantNotFound_shouldThrowMerchantNotFoundException() {
        // Arrange
        UUID merchantId = UUID.randomUUID();

        doReturn(Optional.empty()).when(merchantRepository).findWithLockById(merchantId);

        // Act & Assert
        assertThatThrownBy(() -> branchStateGuard.getMerchantWithLockOrThrow(merchantId))
                .isInstanceOf(MerchantNotFoundException.class)
                .hasMessageContaining(merchantId.toString());
    }

    @Test
    void getMerchantWithLockOrThrow_whenBranchGiven_shouldLockMerchantById() {
        // Arrange
        UUID merchantId = UUID.randomUUID();
        Merchant merchant = merchant(merchantId, MerchantStatus.ACTIVE);
        Branch branch = branch(UUID.randomUUID(), BranchStatus.OPEN);
        branch.setMerchant(merchant);

        doReturn(Optional.of(merchant)).when(merchantRepository).findWithLockById(merchantId);

        // Act
        Merchant result = branchStateGuard.getMerchantWithLockOrThrow(branch);

        // Assert
        assertThat(result).isSameAs(merchant);
        verify(merchantRepository).findWithLockById(merchantId);
        verifyNoInteractions(branchRepository);
    }

    @Test
    void getMerchantWithLockOrThrow_whenBranchMerchantNotFound_shouldThrowMerchantNotFoundException() {
        // Arrange
        UUID merchantId = UUID.randomUUID();
        Merchant merchant = merchant(merchantId, MerchantStatus.ACTIVE);
        Branch branch = branch(UUID.randomUUID(), BranchStatus.OPEN);
        branch.setMerchant(merchant);

        doReturn(Optional.empty()).when(merchantRepository).findWithLockById(merchantId);

        // Act & Assert
        assertThatThrownBy(() -> branchStateGuard.getMerchantWithLockOrThrow(branch))
                .isInstanceOf(MerchantNotFoundException.class)
                .hasMessageContaining(merchantId.toString());
    }

    @Test
    void assertMerchantActive_whenMerchantIsActive_shouldNotThrow() {
        // Arrange
        Merchant merchant = merchant(UUID.randomUUID(), MerchantStatus.ACTIVE);

        // Act & Assert
        assertThatCode(() -> branchStateGuard.assertMerchantActive(merchant))
                .doesNotThrowAnyException();

        verifyNoInteractions(branchRepository, merchantRepository);
    }

    @ParameterizedTest
    @EnumSource(value = MerchantStatus.class, names = {
            "PENDING_VERIFICATION", "SUSPENDED", "REJECTED", "CLOSED"})
    void assertMerchantActive_whenMerchantIsNotActive_shouldThrowMerchantNotActiveException(
            MerchantStatus status) {
        // Arrange
        UUID merchantId = UUID.randomUUID();
        Merchant merchant = merchant(merchantId, status);

        // Act & Assert
        assertThatThrownBy(() -> branchStateGuard.assertMerchantActive(merchant))
                .isInstanceOf(MerchantNotActiveException.class)
                .hasMessageContaining(merchantId.toString())
                .hasMessageContaining(status.name());

        verifyNoInteractions(branchRepository, merchantRepository);
    }

    @ParameterizedTest
    @EnumSource(value = BranchStatus.class, names = {"OPEN", "TEMPORARILY_CLOSED"})
    void assertBranchEditable_whenBranchIsEditable_shouldNotThrow(BranchStatus status) {
        // Arrange
        Branch branch = branch(UUID.randomUUID(), status);

        // Act & Assert
        assertThatCode(() -> branchStateGuard.assertBranchEditable(branch))
                .doesNotThrowAnyException();

        verifyNoInteractions(branchRepository, merchantRepository);
    }

    @Test
    void assertBranchEditable_whenBranchIsClosed_shouldThrowBranchNotEditableException() {
        // Arrange
        UUID branchId = UUID.randomUUID();
        Branch branch = branch(branchId, BranchStatus.CLOSED);

        // Act & Assert
        assertThatThrownBy(() -> branchStateGuard.assertBranchEditable(branch))
                .isInstanceOf(BranchNotEditableException.class)
                .hasMessageContaining(branchId.toString())
                .hasMessageContaining(BranchStatus.CLOSED.name());

        verifyNoInteractions(branchRepository, merchantRepository);
    }

    private Branch branch(UUID branchId, BranchStatus status) {
        Branch branch = new Branch();
        branch.setId(branchId);
        branch.setStatus(status);
        return branch;
    }

    private Merchant merchant(UUID merchantId, MerchantStatus status) {
        Merchant merchant = new Merchant();
        merchant.setId(merchantId);
        merchant.setStatus(status);
        return merchant;
    }
}
