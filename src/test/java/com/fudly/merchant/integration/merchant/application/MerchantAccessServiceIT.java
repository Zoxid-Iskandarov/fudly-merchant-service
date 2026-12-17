package com.fudly.merchant.integration.merchant.application;

import com.fudly.merchant.integration.IntegrationTestBase;
import com.fudly.merchant.merchant.application.MerchantAccessService;
import com.fudly.merchant.merchant.domain.exception.MerchantAccessDeniedException;
import com.fudly.merchant.merchant.domain.model.Merchant;
import com.fudly.merchant.merchant.domain.model.MerchantStatus;
import com.fudly.merchant.merchant.domain.repository.MerchantRepository;
import com.fudly.merchant.shared.outbox.OutboxEventRepository;
import com.fudly.merchant.branch.domain.repository.BranchRepository;
import com.fudly.merchant.branch.domain.repository.BranchStaffRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.Objects;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

public class MerchantAccessServiceIT extends IntegrationTestBase {
    private static final UUID OWNER_ID = UUID.randomUUID();
    private static final UUID OTHER_USER_ID = UUID.randomUUID();

    @Autowired
    private MerchantAccessService merchantAccessService;
    @Autowired
    private MerchantRepository merchantRepository;
    @Autowired
    private BranchRepository branchRepository;
    @Autowired
    private BranchStaffRepository branchStaffRepository;
    @Autowired
    private OutboxEventRepository outboxEventRepository;
    @Autowired
    private PlatformTransactionManager transactionManager;

    private TransactionTemplate transactionTemplate;

    @BeforeEach
    void setUp() {
        transactionTemplate = new TransactionTemplate(transactionManager);
        cleanDatabase();
    }

    @AfterEach
    void tearDown() {
        cleanDatabase();
    }

    @Test
    void assertOwner_whenOwnerIdMatchesPersistedMerchant_shouldNotThrow() {
        // Arrange
        Merchant merchant = givenMerchant(OWNER_ID);

        // Act & Assert
        assertThatCode(() -> merchantAccessService.assertOwner(merchant, OWNER_ID))
                .doesNotThrowAnyException();
    }

    @Test
    void assertOwner_whenOwnerIdDiffers_shouldThrowMerchantAccessDeniedException() {
        // Arrange
        Merchant merchant = givenMerchant(OWNER_ID);

        // Act & Assert
        assertThatThrownBy(() -> merchantAccessService.assertOwner(merchant, OTHER_USER_ID))
                .isInstanceOf(MerchantAccessDeniedException.class)
                .hasMessageContaining(merchant.getId().toString());
    }

    @Test
    void assertOwner_whenOwnerIdIsNull_shouldThrowMerchantAccessDeniedException() {
        // Arrange
        Merchant merchant = givenMerchant(OWNER_ID);

        // Act & Assert
        assertThatThrownBy(() -> merchantAccessService.assertOwner(merchant, null))
                .isInstanceOf(MerchantAccessDeniedException.class)
                .hasMessageContaining(merchant.getId().toString());
    }

    private Merchant givenMerchant(UUID ownerId) {
        return Objects.requireNonNull(transactionTemplate.execute(tx -> {
            Merchant merchant = new Merchant();
            merchant.setName("Access merchant");
            merchant.setDescription("Access merchant description");
            merchant.setPhone("+998900000000");
            merchant.setEmail("access@fudly.test");
            merchant.setOwnerId(ownerId);
            merchant.setStatus(MerchantStatus.ACTIVE);
            return merchantRepository.saveAndFlush(merchant);
        }));
    }

    private void cleanDatabase() {
        transactionTemplate.executeWithoutResult(tx -> {
            outboxEventRepository.deleteAll();
            branchStaffRepository.deleteAll();
            branchRepository.deleteAll();
            merchantRepository.deleteAll();
        });
    }
}
