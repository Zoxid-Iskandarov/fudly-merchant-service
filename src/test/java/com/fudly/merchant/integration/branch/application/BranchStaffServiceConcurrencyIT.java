package com.fudly.merchant.integration.branch.application;

import com.fudly.merchant.branch.api.dto.BranchStaffResponse;
import com.fudly.merchant.branch.application.BranchStaffService;
import com.fudly.merchant.branch.domain.exception.BranchNotEditableException;
import com.fudly.merchant.branch.domain.exception.BranchStaffAlreadyExistsException;
import com.fudly.merchant.branch.domain.model.Branch;
import com.fudly.merchant.branch.domain.model.BranchStaff;
import com.fudly.merchant.branch.domain.model.BranchStatus;
import com.fudly.merchant.branch.domain.repository.BranchRepository;
import com.fudly.merchant.branch.domain.repository.BranchStaffRepository;
import com.fudly.merchant.integration.IntegrationTestBase;
import com.fudly.merchant.merchant.application.MerchantService;
import com.fudly.merchant.merchant.domain.exception.MerchantNotActiveException;
import com.fudly.merchant.merchant.domain.model.Merchant;
import com.fudly.merchant.merchant.domain.model.MerchantStatus;
import com.fudly.merchant.merchant.domain.repository.MerchantRepository;
import com.fudly.merchant.shared.outbox.OutboxEvent;
import com.fudly.merchant.shared.outbox.OutboxEventRepository;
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
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.*;

class BranchStaffServiceConcurrencyIT extends IntegrationTestBase {
    private static final UUID OWNER_ID = UUID.randomUUID();
    private static final UUID STAFF_ID = UUID.randomUUID();
    private static final String MERCHANT_NAME = "Concurrency Merchant";
    private static final String MERCHANT_PHONE = "+998900000000";
    private static final String MERCHANT_EMAIL = "concurrency@fudly.test";
    private static final String BRANCH_ADDRESS = "Original address";
    private static final long LOCK_WAIT_TIMEOUT_MILLIS = 750;
    private static final long OPERATION_TIMEOUT_SECONDS = 10;
    private static final int PARALLEL_CALLS = 4;

    @Autowired
    private BranchStaffService branchStaffService;
    @Autowired
    private MerchantService merchantService;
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
        executor = Executors.newFixedThreadPool(PARALLEL_CALLS);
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

    // Locking

    @Test
    @Timeout(20)
    void addStaff_whenBranchClosedUnderLock_shouldWaitThenRejectWithoutAddingStaff() throws Exception {
        // Arrange
        Merchant merchant = givenMerchant();
        Branch branch = givenBranch(merchant, BranchStatus.OPEN);
        startLockBlocker(merchant.getId(), () ->
                branchRepository.findById(branch.getId()).orElseThrow()
                        .setStatus(BranchStatus.CLOSED));

        // Act
        Future<?> addStaff = executor.submit(() -> {
            branchStaffService.addStaff(branch.getId(), STAFF_ID, OWNER_ID);
            return null;
        });

        // Assert
        assertWaitingForLock(addStaff);
        releaseBlocker();

        ExecutionException failure = assertThrows(
                ExecutionException.class,
                () -> addStaff.get(OPERATION_TIMEOUT_SECONDS, TimeUnit.SECONDS));
        assertThat(failure.getCause()).isInstanceOf(BranchNotEditableException.class);
        assertThat(branchState(branch.getId()).getStatus()).isEqualTo(BranchStatus.CLOSED);
        assertThat(staffCount()).isZero();
        assertThat(outboxEvents()).isEmpty();
    }

    @Test
    @Timeout(20)
    void addStaff_whenMerchantSuspendedUnderLock_shouldWaitThenRejectWithoutAddingStaff()
            throws Exception {
        // Arrange
        Merchant merchant = givenMerchant();
        Branch branch = givenBranch(merchant, BranchStatus.OPEN);
        startLockBlocker(merchant.getId(), () ->
                merchantRepository.findById(merchant.getId()).orElseThrow()
                        .setStatus(MerchantStatus.SUSPENDED));

        // Act
        Future<?> addStaff = executor.submit(() -> {
            branchStaffService.addStaff(branch.getId(), STAFF_ID, OWNER_ID);
            return null;
        });

        // Assert
        assertWaitingForLock(addStaff);
        releaseBlocker();

        ExecutionException failure = assertThrows(
                ExecutionException.class,
                () -> addStaff.get(OPERATION_TIMEOUT_SECONDS, TimeUnit.SECONDS));
        assertThat(failure.getCause()).isInstanceOf(MerchantNotActiveException.class);
        assertThat(branchState(branch.getId()).getStatus()).isEqualTo(BranchStatus.OPEN);
        assertThat(staffCount()).isZero();
        assertThat(outboxEvents()).isEmpty();
    }

    @Test
    @Timeout(20)
    void addStaff_whenMerchantClosedUnderLock_shouldWaitThenRejectWithoutAddingStaff()
            throws Exception {
        // Arrange
        Merchant merchant = givenMerchant();
        Branch branch = givenBranch(merchant, BranchStatus.OPEN);
        startLockBlocker(merchant.getId(), () ->
                merchantService.updateMerchantStatusAsAdmin(merchant.getId(), MerchantStatus.CLOSED));

        // Act
        Future<?> addStaff = executor.submit(() -> {
            branchStaffService.addStaff(branch.getId(), STAFF_ID, OWNER_ID);
            return null;
        });

        // Assert
        assertWaitingForLock(addStaff);
        releaseBlocker();

        ExecutionException failure = assertThrows(
                ExecutionException.class,
                () -> addStaff.get(OPERATION_TIMEOUT_SECONDS, TimeUnit.SECONDS));
        assertThat(failure.getCause()).isInstanceOf(MerchantNotActiveException.class);
        assertThat(merchantState(merchant.getId()).getStatus()).isEqualTo(MerchantStatus.CLOSED);
        assertThat(branchState(branch.getId()).getStatus()).isEqualTo(BranchStatus.CLOSED);
        assertThat(staffCount()).isZero();
        assertThat(outboxEvents()).hasSize(2);
    }

    @Test
    @Timeout(20)
    void removeStaff_whenMerchantLockIsHeld_shouldNotWaitForLock() throws Exception {
        // Arrange
        Merchant merchant = givenMerchant();
        Branch branch = givenBranch(merchant, BranchStatus.OPEN);
        givenStaff(branch, STAFF_ID);
        startLockBlocker(merchant.getId(), () -> {
        });

        // Act
        Future<?> removeStaff = executor.submit(() -> {
            branchStaffService.removeStaff(branch.getId(), STAFF_ID, OWNER_ID);
            return null;
        });

        // Assert
        removeStaff.get(OPERATION_TIMEOUT_SECONDS, TimeUnit.SECONDS);
        assertThat(staffCount()).isZero();
        assertThat(branchRepository.findById(branch.getId())).isPresent();
        assertThat(outboxEvents()).isEmpty();
        releaseBlocker();
    }

    // Concurrent staff writes

    @Test
    @Timeout(20)
    void addStaff_whenSameStaffAddedConcurrently_shouldPersistOneRow() throws Exception {
        // Arrange
        Merchant merchant = givenMerchant();
        Branch branch = givenBranch(merchant, BranchStatus.OPEN);
        startLockBlocker(merchant.getId(), () -> {
        });
        CountDownLatch started = new CountDownLatch(2);

        // Act
        Future<BranchStaffResponse> first = executor.submit(() -> {
            started.countDown();
            return branchStaffService.addStaff(branch.getId(), STAFF_ID, OWNER_ID);
        });
        Future<BranchStaffResponse> second = executor.submit(() -> {
            started.countDown();
            return branchStaffService.addStaff(branch.getId(), STAFF_ID, OWNER_ID);
        });

        // Assert
        assertTrue(awaitLatch(started), "both addStaff calls must start");
        assertWaitingForLock(first);
        assertWaitingForLock(second);
        releaseBlocker();

        List<Outcome<BranchStaffResponse>> outcomes = List.of(
                awaitOutcome(first), awaitOutcome(second));
        assertThat(outcomes.stream().filter(outcome -> outcome.failure() == null).count())
                .isEqualTo(1);
        Outcome<BranchStaffResponse> failed = outcomes.stream()
                .filter(outcome -> outcome.failure() != null)
                .findFirst()
                .orElseThrow();
        assertThat(failed.failure()).isInstanceOf(BranchStaffAlreadyExistsException.class);
        assertThat(staffCount()).isEqualTo(1);
        assertThat(outboxEvents()).isEmpty();
    }

    @Test
    @Timeout(20)
    void addStaff_whenDifferentUsersAddedConcurrentlyToSameBranch_shouldPersistAll()
            throws Exception {
        // Arrange
        Merchant merchant = givenMerchant();
        Branch branch = givenBranch(merchant, BranchStatus.OPEN);
        startLockBlocker(merchant.getId(), () -> {
        });
        CountDownLatch started = new CountDownLatch(PARALLEL_CALLS);
        List<UUID> userIds = IntStream.range(0, PARALLEL_CALLS)
                .mapToObj(index -> UUID.randomUUID())
                .toList();

        // Act
        List<Future<BranchStaffResponse>> futures = userIds.stream()
                .map(userId -> executor.submit(() -> {
                    started.countDown();
                    return branchStaffService.addStaff(branch.getId(), userId, OWNER_ID);
                }))
                .toList();

        // Assert
        assertTrue(awaitLatch(started), "all addStaff calls must start");
        assertWaitingForLock(futures.getFirst());
        releaseBlocker();

        for (Future<BranchStaffResponse> future : futures) {
            assertThat(future.get(OPERATION_TIMEOUT_SECONDS, TimeUnit.SECONDS).userId())
                    .isNotNull();
        }
        assertThat(staffCount()).isEqualTo(PARALLEL_CALLS);
        assertThat(outboxEvents()).isEmpty();
    }

    @Test
    @Timeout(20)
    void addStaff_whenDifferentBranchesOfSameMerchantStaffedConcurrently_shouldPersistAll()
            throws Exception {
        // Arrange
        Merchant merchant = givenMerchant();
        List<Branch> branches = IntStream.range(0, PARALLEL_CALLS)
                .mapToObj(index -> givenBranch(merchant, BranchStatus.OPEN))
                .toList();
        startLockBlocker(merchant.getId(), () -> {
        });
        CountDownLatch started = new CountDownLatch(PARALLEL_CALLS);

        // Act
        List<Future<BranchStaffResponse>> futures = IntStream.range(0, PARALLEL_CALLS)
                .mapToObj(index -> executor.submit(() -> {
                    started.countDown();
                    return branchStaffService.addStaff(
                            branches.get(index).getId(), STAFF_ID, OWNER_ID);
                }))
                .toList();

        // Assert
        assertTrue(awaitLatch(started), "all addStaff calls must start");
        assertWaitingForLock(futures.getFirst());
        releaseBlocker();

        for (Future<BranchStaffResponse> future : futures) {
            assertThat(future.get(OPERATION_TIMEOUT_SECONDS, TimeUnit.SECONDS).userId())
                    .isEqualTo(STAFF_ID);
        }
        assertThat(staffCount()).isEqualTo(PARALLEL_CALLS);
        assertThat(outboxEvents()).isEmpty();
    }

    // Fixtures and helpers

    private Merchant givenMerchant() {
        return Objects.requireNonNull(transactionTemplate.execute(tx -> {
            Merchant merchant = new Merchant();
            merchant.setName(MERCHANT_NAME);
            merchant.setPhone(MERCHANT_PHONE);
            merchant.setEmail(MERCHANT_EMAIL);
            merchant.setOwnerId(OWNER_ID);
            merchant.setStatus(MerchantStatus.ACTIVE);
            return merchantRepository.saveAndFlush(merchant);
        }));
    }

    private Branch givenBranch(Merchant merchant, BranchStatus status) {
        return Objects.requireNonNull(transactionTemplate.execute(tx -> {
            Branch branch = new Branch();
            branch.setMerchant(merchantRepository.findById(merchant.getId()).orElseThrow());
            branch.setAddress(BRANCH_ADDRESS);
            branch.setLatitude(41.311);
            branch.setLongitude(69.24);
            branch.setTimezone(Branch.DEFAULT_TIMEZONE);
            branch.setOpen24x7(false);
            branch.setOpeningHours(List.of());
            branch.setStatus(status);
            return branchRepository.saveAndFlush(branch);
        }));
    }

    private void givenStaff(Branch branch, UUID userId) {
        Objects.requireNonNull(transactionTemplate.execute(tx -> {
            BranchStaff staff = new BranchStaff();
            staff.setBranch(branchRepository.findById(branch.getId()).orElseThrow());
            staff.setUserId(userId);
            return branchStaffRepository.saveAndFlush(staff);
        }));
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

    private <T> Outcome<T> awaitOutcome(Future<T> future) throws Exception {
        try {
            return new Outcome<>(future.get(OPERATION_TIMEOUT_SECONDS, TimeUnit.SECONDS), null);
        } catch (ExecutionException exception) {
            return new Outcome<>(null, exception.getCause());
        }
    }

    private Merchant merchantState(UUID merchantId) {
        return Objects.requireNonNull(transactionTemplate.execute(tx ->
                merchantRepository.findById(merchantId).orElseThrow()));
    }

    private Branch branchState(UUID branchId) {
        return Objects.requireNonNull(transactionTemplate.execute(tx ->
                branchRepository.findById(branchId).orElseThrow()));
    }

    private long staffCount() {
        return Objects.requireNonNull(transactionTemplate.execute(tx ->
                branchStaffRepository.count()));
    }

    private List<OutboxEvent> outboxEvents() {
        return Objects.requireNonNull(transactionTemplate.execute(tx -> outboxEventRepository.findAll()));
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

    private record Outcome<T>(T value, Throwable failure) {
    }
}
