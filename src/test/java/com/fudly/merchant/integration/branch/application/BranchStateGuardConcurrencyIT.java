package com.fudly.merchant.integration.branch.application;

import com.fudly.merchant.branch.application.BranchStateGuard;
import com.fudly.merchant.branch.domain.model.Branch;
import com.fudly.merchant.branch.domain.model.BranchStatus;
import com.fudly.merchant.branch.domain.repository.BranchRepository;
import com.fudly.merchant.branch.domain.repository.BranchStaffRepository;
import com.fudly.merchant.integration.IntegrationTestBase;
import com.fudly.merchant.merchant.domain.model.Merchant;
import com.fudly.merchant.merchant.domain.model.MerchantStatus;
import com.fudly.merchant.merchant.domain.repository.MerchantRepository;
import com.fudly.merchant.shared.outbox.OutboxEventRepository;
import org.hibernate.Hibernate;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BranchStateGuardConcurrencyIT extends IntegrationTestBase {
    private static final UUID OWNER_ID = UUID.randomUUID();
    private static final String MERCHANT_NAME = "Guard Merchant";
    private static final String CHANGED_MERCHANT_NAME = "Changed Merchant";
    private static final String MERCHANT_DESCRIPTION = "Merchant description";
    private static final String MERCHANT_PHONE = "+998900000000";
    private static final String MERCHANT_EMAIL = "guard@fudly.test";
    private static final String BRANCH_ADDRESS = "Amir Temur 1";
    private static final long LOCK_WAIT_TIMEOUT_MILLIS = 750;
    private static final long OPERATION_TIMEOUT_SECONDS = 10;

    @Autowired
    private BranchStateGuard branchStateGuard;
    @Autowired
    private BranchRepository branchRepository;
    @Autowired
    private BranchStaffRepository branchStaffRepository;
    @Autowired
    private MerchantRepository merchantRepository;
    @Autowired
    private OutboxEventRepository outboxEventRepository;
    @Autowired
    private PlatformTransactionManager transactionManager;

    private TransactionTemplate transactionTemplate;
    private ExecutorService executor;
    private CountDownLatch releaseLock;
    private AtomicReference<Throwable> blockerFailure;
    private Thread blocker;

    @BeforeEach
    void setUp() {
        transactionTemplate = new TransactionTemplate(transactionManager);
        executor = Executors.newFixedThreadPool(2);
        releaseLock = new CountDownLatch(1);
        blockerFailure = new AtomicReference<>();
        blocker = null;
        cleanDatabase();
    }

    @AfterEach
    void tearDown() throws InterruptedException {
        releaseLock.countDown();
        if (blocker != null) {
            blocker.join(TimeUnit.SECONDS.toMillis(5));
        }
        executor.shutdown();
        if (!executor.awaitTermination(5, TimeUnit.SECONDS)) {
            executor.shutdownNow();
        }
        cleanDatabase();
    }

    @Test
    @Timeout(20)
    void getMerchantWithLockOrThrow_whenLockIsHeldAndMerchantChanges_shouldWaitThenReturnFreshState()
            throws Exception {
        // Arrange
        Merchant merchant = givenMerchant();
        startLockBlocker(merchant.getId(), () -> {
            Merchant stored = merchantRepository.findById(merchant.getId()).orElseThrow();
            stored.setName(CHANGED_MERCHANT_NAME);
            stored.setStatus(MerchantStatus.SUSPENDED);
        });

        // Act
        Future<MerchantSnapshot> future = executor.submit(() -> transactionTemplate.execute(tx -> {
            Merchant locked = branchStateGuard.getMerchantWithLockOrThrow(merchant.getId());
            return new MerchantSnapshot(locked.getId(), locked.getName(), locked.getStatus());
        }));

        // Assert
        assertWaitingForLock(future);
        releaseBlocker();

        MerchantSnapshot snapshot = future.get(OPERATION_TIMEOUT_SECONDS, TimeUnit.SECONDS);
        assertThat(snapshot.id()).isEqualTo(merchant.getId());
        assertThat(snapshot.name()).isEqualTo(CHANGED_MERCHANT_NAME);
        assertThat(snapshot.status()).isEqualTo(MerchantStatus.SUSPENDED);
        assertThat(merchantState(merchant.getId()).getStatus()).isEqualTo(MerchantStatus.SUSPENDED);
    }

    @Test
    @Timeout(20)
    void getMerchantWithLockOrThrow_whenBranchProvidedAndLockIsHeld_shouldWaitThenReturnFreshMerchant()
            throws Exception {
        // Arrange
        Merchant merchant = givenMerchant();
        Branch branch = givenBranch(merchant);
        startLockBlocker(merchant.getId(), () -> {
            Merchant stored = merchantRepository.findById(merchant.getId()).orElseThrow();
            stored.setName(CHANGED_MERCHANT_NAME);
            stored.setStatus(MerchantStatus.SUSPENDED);
        });

        // Act
        Future<MerchantSnapshot> future = executor.submit(() -> transactionTemplate.execute(tx -> {
            Branch storedBranch = branchRepository.findById(branch.getId()).orElseThrow();
            assertThat(Hibernate.isInitialized(storedBranch.getMerchant())).isFalse();
            Merchant locked = branchStateGuard.getMerchantWithLockOrThrow(storedBranch);
            return new MerchantSnapshot(locked.getId(), locked.getName(), locked.getStatus());
        }));

        // Assert
        assertWaitingForLock(future);
        releaseBlocker();

        MerchantSnapshot snapshot = future.get(OPERATION_TIMEOUT_SECONDS, TimeUnit.SECONDS);
        assertThat(snapshot.id()).isEqualTo(merchant.getId());
        assertThat(snapshot.name()).isEqualTo(CHANGED_MERCHANT_NAME);
        assertThat(snapshot.status()).isEqualTo(MerchantStatus.SUSPENDED);
    }

    // Fixtures and helpers

    private Merchant givenMerchant() {
        return Objects.requireNonNull(transactionTemplate.execute(tx -> {
            Merchant merchant = new Merchant();
            merchant.setName(MERCHANT_NAME);
            merchant.setDescription(MERCHANT_DESCRIPTION);
            merchant.setPhone(MERCHANT_PHONE);
            merchant.setEmail(MERCHANT_EMAIL);
            merchant.setOwnerId(OWNER_ID);
            merchant.setStatus(MerchantStatus.ACTIVE);
            return merchantRepository.saveAndFlush(merchant);
        }));
    }

    private Branch givenBranch(Merchant merchant) {
        return Objects.requireNonNull(transactionTemplate.execute(tx -> {
            Branch branch = new Branch();
            branch.setMerchant(merchantRepository.findById(merchant.getId()).orElseThrow());
            branch.setAddress(BRANCH_ADDRESS);
            branch.setLatitude(41.311);
            branch.setLongitude(69.24);
            branch.setTimezone(Branch.DEFAULT_TIMEZONE);
            branch.setOpen24x7(false);
            branch.setOpeningHours(List.of());
            branch.setStatus(BranchStatus.OPEN);
            return branchRepository.saveAndFlush(branch);
        }));
    }

    private Merchant merchantState(UUID merchantId) {
        return Objects.requireNonNull(transactionTemplate.execute(tx ->
                merchantRepository.findById(merchantId).orElseThrow()));
    }

    private void startLockBlocker(UUID merchantId, Runnable workUnderLock) {
        CountDownLatch lockHeld = new CountDownLatch(1);
        blocker = new Thread(() -> {
            try {
                transactionTemplate.executeWithoutResult(tx -> {
                    merchantRepository.findWithLockById(merchantId).orElseThrow();
                    workUnderLock.run();
                    lockHeld.countDown();
                    awaitLatch(releaseLock);
                });
            } catch (Throwable throwable) {
                blockerFailure.set(throwable);
                lockHeld.countDown();
            }
        }, "merchant-lock-blocker");
        blocker.start();

        assertTrue(awaitLatch(lockHeld), "the concurrent transaction must hold the merchant lock");
    }

    private void releaseBlocker() throws InterruptedException {
        releaseLock.countDown();
        blocker.join(TimeUnit.SECONDS.toMillis(5));
        assertNull(blockerFailure.get(), () -> "concurrent transaction failed: " + blockerFailure.get());
    }

    private void assertWaitingForLock(Future<?> future) {
        assertThrows(
                TimeoutException.class,
                () -> future.get(LOCK_WAIT_TIMEOUT_MILLIS, TimeUnit.MILLISECONDS),
                "the call must wait for the merchant row lock");
    }

    private boolean awaitLatch(CountDownLatch latch) {
        try {
            return latch.await(5, TimeUnit.SECONDS);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(exception);
        }
    }

    private void cleanDatabase() {
        transactionTemplate.executeWithoutResult(tx -> {
            outboxEventRepository.deleteAll();
            branchStaffRepository.deleteAll();
            branchRepository.deleteAll();
            merchantRepository.deleteAll();
        });
    }

    private record MerchantSnapshot(UUID id, String name, MerchantStatus status) {
    }
}
