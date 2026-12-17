package com.fudly.merchant.integration.branch.application;

import com.fudly.common.merchant.MerchantEventType;
import com.fudly.merchant.branch.api.dto.BranchResponse;
import com.fudly.merchant.branch.api.dto.CreateBranchRequest;
import com.fudly.merchant.branch.api.dto.UpdateBranchRequest;
import com.fudly.merchant.branch.application.BranchService;
import com.fudly.merchant.branch.domain.model.Branch;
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
import com.fudly.merchant.shared.security.CurrentUser;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;

import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BranchServiceConcurrencyIT extends IntegrationTestBase {
    private static final UUID OWNER_ID = UUID.randomUUID();
    private static final String MERCHANT_NAME = "Concurrency Merchant";
    private static final String MERCHANT_DESCRIPTION = "Merchant description";
    private static final String MERCHANT_PHONE = "+998900000000";
    private static final String MERCHANT_EMAIL = "concurrency@fudly.test";
    private static final String ORIGINAL_ADDRESS = "Original address";
    private static final String UPDATED_ADDRESS = "Updated address";
    private static final double LATITUDE = 41.311;
    private static final double LONGITUDE = 69.24;
    private static final String TIMEZONE = Branch.DEFAULT_TIMEZONE;
    private static final String MERCHANT_STREAM = "merchant";
    private static final long LOCK_WAIT_TIMEOUT_MILLIS = 750;
    private static final long OPERATION_TIMEOUT_SECONDS = 10;
    private static final int PARALLEL_CALLS = 4;

    @Autowired
    private BranchService branchService;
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

    // Locking and fresh merchant state

    @Test
    @Timeout(20)
    void createBranch_whenMerchantSuspendedUnderLock_shouldWaitThenRejectWithoutBranchOrEvent() throws Exception {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.ACTIVE);
        startLockBlocker(merchant.getId(), () ->
                merchantRepository.findById(merchant.getId()).orElseThrow()
                        .setStatus(MerchantStatus.SUSPENDED));

        // Act
        Future<BranchResponse> create = executor.submit(
                () -> branchService.createBranch(merchant.getId(), createRequest(), OWNER_ID));

        // Assert
        assertWaitingForLock(create);
        releaseBlocker();

        ExecutionException failure = assertThrows(
                ExecutionException.class,
                () -> create.get(OPERATION_TIMEOUT_SECONDS, TimeUnit.SECONDS));
        assertThat(failure.getCause()).isInstanceOf(MerchantNotActiveException.class);
        assertThat(branchesOf(merchant.getId())).isEmpty();
        assertThat(outboxEvents()).isEmpty();
    }

    @Test
    @Timeout(20)
    void createBranch_whenMerchantActivatedUnderLock_shouldWaitThenCreateBranch() throws Exception {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.PENDING_VERIFICATION);
        startLockBlocker(merchant.getId(), () ->
                merchantRepository.findById(merchant.getId()).orElseThrow()
                        .setStatus(MerchantStatus.ACTIVE));

        // Act
        Future<BranchResponse> create = executor.submit(
                () -> branchService.createBranch(merchant.getId(), createRequest(), OWNER_ID));

        // Assert
        assertWaitingForLock(create);
        releaseBlocker();

        BranchResponse response = create.get(OPERATION_TIMEOUT_SECONDS, TimeUnit.SECONDS);
        assertThat(response.status()).isEqualTo(BranchStatus.OPEN);
        assertThat(branchesOf(merchant.getId())).hasSize(1);
        assertThat(outboxEvents()).hasSize(1);
        assertBranchEvent(outboxEvents().getFirst(), response.id(), merchant.getId(), BranchStatus.OPEN);
    }

    @Test
    @Timeout(20)
    void createBranch_whenMerchantClosedUnderLock_shouldWaitThenRejectWithoutCreatingBranch() throws Exception {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.ACTIVE);
        givenBranch(merchant, BranchStatus.OPEN);
        startLockBlocker(merchant.getId(), () ->
                merchantService.updateMerchantStatusAsAdmin(merchant.getId(), MerchantStatus.CLOSED));

        // Act
        Future<BranchResponse> create = executor.submit(
                () -> branchService.createBranch(merchant.getId(), createRequest(), OWNER_ID));

        // Assert
        assertWaitingForLock(create);
        releaseBlocker();

        ExecutionException failure = assertThrows(
                ExecutionException.class,
                () -> create.get(OPERATION_TIMEOUT_SECONDS, TimeUnit.SECONDS));
        assertThat(failure.getCause()).isInstanceOf(MerchantNotActiveException.class);
        assertThat(merchantState(merchant.getId()).getStatus()).isEqualTo(MerchantStatus.CLOSED);
        List<Branch> branches = branchesOf(merchant.getId());
        assertThat(branches).hasSize(1);
        assertThat(branches.getFirst().getStatus()).isEqualTo(BranchStatus.CLOSED);
        assertThat(outboxEvents()).hasSize(2);
    }

    @Test
    @Timeout(20)
    void updateBranch_whenMerchantSuspendedUnderLock_shouldWaitThenRejectWithoutChangingBranch() throws Exception {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.ACTIVE);
        Branch branch = givenBranch(merchant, BranchStatus.OPEN);
        long initialVersion = branch.getVersion();
        startLockBlocker(merchant.getId(), () ->
                merchantRepository.findById(merchant.getId()).orElseThrow()
                        .setStatus(MerchantStatus.SUSPENDED));

        // Act
        Future<BranchResponse> update = executor.submit(() -> branchService.updateBranch(
                branch.getId(), updateRequest(UPDATED_ADDRESS), OWNER_ID));

        // Assert
        assertWaitingForLock(update);
        releaseBlocker();

        ExecutionException failure = assertThrows(
                ExecutionException.class,
                () -> update.get(OPERATION_TIMEOUT_SECONDS, TimeUnit.SECONDS));
        assertThat(failure.getCause()).isInstanceOf(MerchantNotActiveException.class);
        assertBranchUnchanged(branch.getId(), BranchStatus.OPEN, ORIGINAL_ADDRESS, initialVersion);
        assertThat(outboxEvents()).isEmpty();
    }

    @Test
    @Timeout(20)
    void updateBranch_whenMerchantClosedUnderLock_shouldWaitThenRejectWithoutChangingBranch() throws Exception {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.ACTIVE);
        Branch branch = givenBranch(merchant, BranchStatus.OPEN);
        startLockBlocker(merchant.getId(), () ->
                merchantService.updateMerchantStatusAsAdmin(merchant.getId(), MerchantStatus.CLOSED));

        // Act
        Future<BranchResponse> update = executor.submit(() -> branchService.updateBranch(
                branch.getId(), updateRequest(UPDATED_ADDRESS), OWNER_ID));

        // Assert
        assertWaitingForLock(update);
        releaseBlocker();

        ExecutionException failure = assertThrows(
                ExecutionException.class,
                () -> update.get(OPERATION_TIMEOUT_SECONDS, TimeUnit.SECONDS));
        assertThat(failure.getCause()).isInstanceOf(MerchantNotActiveException.class);
        assertThat(merchantState(merchant.getId()).getStatus()).isEqualTo(MerchantStatus.CLOSED);
        Branch stored = branchState(branch.getId());
        assertThat(stored.getStatus()).isEqualTo(BranchStatus.CLOSED);
        assertThat(stored.getAddress()).isEqualTo(ORIGINAL_ADDRESS);
        List<OutboxEvent> branchEvents = eventsOfType(MerchantEventType.BRANCH_UPSERTED);
        assertThat(branchEvents).hasSize(1);
        assertThat(branchEvents.getFirst().getPayload().get("address").asString())
                .isEqualTo(ORIGINAL_ADDRESS);
    }

    @Test
    @Timeout(20)
    void updateBranchStatus_whenMerchantSuspendedUnderLockAndReopening_shouldWaitThenReject() throws Exception {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.ACTIVE);
        Branch branch = givenBranch(merchant, BranchStatus.TEMPORARILY_CLOSED);
        long initialVersion = branch.getVersion();
        startLockBlocker(merchant.getId(), () ->
                merchantRepository.findById(merchant.getId()).orElseThrow()
                        .setStatus(MerchantStatus.SUSPENDED));

        // Act
        Future<BranchResponse> reopen = executor.submit(() ->
                branchService.updateBranchStatusAsOwnerOrStaff(
                        branch.getId(), BranchStatus.OPEN, OWNER_ID));

        // Assert
        assertWaitingForLock(reopen);
        releaseBlocker();

        ExecutionException failure = assertThrows(
                ExecutionException.class,
                () -> reopen.get(OPERATION_TIMEOUT_SECONDS, TimeUnit.SECONDS));
        assertThat(failure.getCause()).isInstanceOf(MerchantNotActiveException.class);
        assertBranchUnchanged(
                branch.getId(), BranchStatus.TEMPORARILY_CLOSED, ORIGINAL_ADDRESS, initialVersion);
        assertThat(outboxEvents()).isEmpty();
    }

    @Test
    @Timeout(20)
    void updateBranchStatus_whenMerchantSuspendedUnderLockAndClosingTemporarily_shouldWaitThenSucceed()
            throws Exception {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.ACTIVE);
        Branch branch = givenBranch(merchant, BranchStatus.OPEN);
        startLockBlocker(merchant.getId(), () ->
                merchantRepository.findById(merchant.getId()).orElseThrow()
                        .setStatus(MerchantStatus.SUSPENDED));

        // Act
        Future<BranchResponse> closeTemporarily = executor.submit(() ->
                branchService.updateBranchStatusAsOwnerOrStaff(
                        branch.getId(), BranchStatus.TEMPORARILY_CLOSED, OWNER_ID));

        // Assert
        assertWaitingForLock(closeTemporarily);
        releaseBlocker();

        BranchResponse response = closeTemporarily.get(OPERATION_TIMEOUT_SECONDS, TimeUnit.SECONDS);
        assertThat(response.status()).isEqualTo(BranchStatus.TEMPORARILY_CLOSED);
        assertThat(branchState(branch.getId()).getStatus())
                .isEqualTo(BranchStatus.TEMPORARILY_CLOSED);
        assertBranchEvent(
                singleBranchEvent(), branch.getId(), merchant.getId(), BranchStatus.TEMPORARILY_CLOSED);
    }

    @Test
    @Timeout(20)
    void closeBranchAsOwner_whenMerchantSuspendedUnderLock_shouldWaitThenClose() throws Exception {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.ACTIVE);
        Branch branch = givenBranch(merchant, BranchStatus.OPEN);
        startLockBlocker(merchant.getId(), () ->
                merchantRepository.findById(merchant.getId()).orElseThrow()
                        .setStatus(MerchantStatus.SUSPENDED));

        // Act
        Future<BranchResponse> close = executor.submit(
                () -> branchService.closeBranchAsOwner(branch.getId(), OWNER_ID));

        // Assert
        assertWaitingForLock(close);
        releaseBlocker();

        BranchResponse response = close.get(OPERATION_TIMEOUT_SECONDS, TimeUnit.SECONDS);
        assertThat(response.status()).isEqualTo(BranchStatus.CLOSED);
        assertThat(branchState(branch.getId()).getStatus()).isEqualTo(BranchStatus.CLOSED);
        assertBranchEvent(singleBranchEvent(), branch.getId(), merchant.getId(), BranchStatus.CLOSED);
    }

    // Concurrent branch changes

    @Test
    @Timeout(20)
    void updateBranch_whenBranchClosedUnderLock_shouldNotModifyClosedBranch() throws Exception {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.ACTIVE);
        Branch branch = givenBranch(merchant, BranchStatus.OPEN);
        long initialVersion = branch.getVersion();
        startLockBlocker(merchant.getId(), () ->
                branchRepository.findById(branch.getId()).orElseThrow()
                        .setStatus(BranchStatus.CLOSED));

        // Act
        Future<BranchResponse> update = executor.submit(() -> branchService.updateBranch(
                branch.getId(), updateRequest(UPDATED_ADDRESS), OWNER_ID));

        // Assert
        assertWaitingForLock(update);
        releaseBlocker();

        ExecutionException failure = assertThrows(
                ExecutionException.class,
                () -> update.get(OPERATION_TIMEOUT_SECONDS, TimeUnit.SECONDS));
        assertThat(failure.getCause()).isInstanceOf(OptimisticLockingFailureException.class);
        assertBranchUnchanged(
                branch.getId(), BranchStatus.CLOSED, ORIGINAL_ADDRESS, initialVersion + 1);
        assertThat(outboxEvents()).isEmpty();
    }

    @Test
    @Timeout(20)
    void updateBranchAndCloseBranchConcurrently_shouldApplyExactlyOneChange() throws Exception {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.ACTIVE);
        Branch branch = givenBranch(merchant, BranchStatus.OPEN);
        long initialVersion = branch.getVersion();
        startLockBlocker(merchant.getId(), () -> {
        });
        CountDownLatch started = new CountDownLatch(2);

        // Act
        Future<BranchResponse> update = executor.submit(() -> {
            started.countDown();
            return branchService.updateBranch(
                    branch.getId(), updateRequest(UPDATED_ADDRESS), OWNER_ID);
        });
        Future<BranchResponse> close = executor.submit(() -> {
            started.countDown();
            return branchService.closeBranchAsOwner(branch.getId(), OWNER_ID);
        });

        // Assert
        assertTrue(awaitLatch(started), "both branch writes must start");
        assertWaitingForLock(update);
        assertWaitingForLock(close);
        releaseBlocker();

        List<Outcome<BranchResponse>> outcomes = List.of(awaitOutcome(update), awaitOutcome(close));
        assertThat(outcomes.stream().filter(outcome -> outcome.failure() == null).count()).isEqualTo(1);
        Outcome<BranchResponse> failed = outcomes.stream()
                .filter(outcome -> outcome.failure() != null)
                .findFirst()
                .orElseThrow();
        assertThat(failed.failure()).isInstanceOf(OptimisticLockingFailureException.class);
        BranchResponse winner = outcomes.stream()
                .filter(outcome -> outcome.failure() == null)
                .findFirst()
                .orElseThrow()
                .value();

        Branch stored = branchState(branch.getId());
        assertThat(stored.getVersion()).isEqualTo(initialVersion + 1);
        if (winner.status() == BranchStatus.CLOSED) {
            assertThat(stored.getStatus()).isEqualTo(BranchStatus.CLOSED);
            assertThat(stored.getAddress()).isEqualTo(ORIGINAL_ADDRESS);
            assertBranchEvent(
                    singleBranchEvent(), branch.getId(), merchant.getId(), BranchStatus.CLOSED);
            assertThat(singleBranchEvent().getPayload().get("address").asString())
                    .isEqualTo(ORIGINAL_ADDRESS);
        } else {
            assertThat(winner.status()).isEqualTo(BranchStatus.OPEN);
            assertThat(stored.getStatus()).isEqualTo(BranchStatus.OPEN);
            assertThat(stored.getAddress()).isEqualTo(UPDATED_ADDRESS);
            assertBranchEvent(
                    singleBranchEvent(), branch.getId(), merchant.getId(), BranchStatus.OPEN);
            assertThat(singleBranchEvent().getPayload().get("address").asString())
                    .isEqualTo(UPDATED_ADDRESS);
        }
    }

    @Test
    @Timeout(20)
    void updateBranchAndUpdateBranchStatusConcurrently_shouldApplyExactlyOneChange() throws Exception {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.ACTIVE);
        Branch branch = givenBranch(merchant, BranchStatus.OPEN);
        long initialVersion = branch.getVersion();
        startLockBlocker(merchant.getId(), () -> {
        });
        CountDownLatch started = new CountDownLatch(2);

        // Act
        Future<BranchResponse> update = executor.submit(() -> {
            started.countDown();
            return branchService.updateBranch(
                    branch.getId(), updateRequest(UPDATED_ADDRESS), OWNER_ID);
        });
        Future<BranchResponse> closeTemporarily = executor.submit(() -> {
            started.countDown();
            return branchService.updateBranchStatusAsOwnerOrStaff(
                    branch.getId(), BranchStatus.TEMPORARILY_CLOSED, OWNER_ID);
        });

        // Assert
        assertTrue(awaitLatch(started), "both branch writes must start");
        assertWaitingForLock(update);
        assertWaitingForLock(closeTemporarily);
        releaseBlocker();

        List<Outcome<BranchResponse>> outcomes = List.of(
                awaitOutcome(update), awaitOutcome(closeTemporarily));
        assertThat(outcomes.stream().filter(outcome -> outcome.failure() == null).count()).isEqualTo(1);
        Outcome<BranchResponse> failed = outcomes.stream()
                .filter(outcome -> outcome.failure() != null)
                .findFirst()
                .orElseThrow();
        assertThat(failed.failure()).isInstanceOf(OptimisticLockingFailureException.class);
        BranchResponse winner = outcomes.stream()
                .filter(outcome -> outcome.failure() == null)
                .findFirst()
                .orElseThrow()
                .value();

        Branch stored = branchState(branch.getId());
        assertThat(stored.getVersion()).isEqualTo(initialVersion + 1);
        assertThat(stored.getStatus()).isEqualTo(winner.status());
        if (winner.status() == BranchStatus.OPEN) {
            assertThat(stored.getAddress()).isEqualTo(UPDATED_ADDRESS);
        } else {
            assertThat(winner.status()).isEqualTo(BranchStatus.TEMPORARILY_CLOSED);
            assertThat(stored.getAddress()).isEqualTo(ORIGINAL_ADDRESS);
        }
        assertBranchEvent(
                singleBranchEvent(), branch.getId(), merchant.getId(), winner.status());
        assertThat(singleBranchEvent().getPayload().get("address").asString())
                .isEqualTo(stored.getAddress());
    }

    @Test
    @Timeout(20)
    void updateBranchStatus_whenSameTargetConcurrently_shouldPublishSingleEvent() throws Exception {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.ACTIVE);
        Branch branch = givenBranch(merchant, BranchStatus.OPEN);
        long initialVersion = branch.getVersion();
        startLockBlocker(merchant.getId(), () -> {
        });
        CountDownLatch started = new CountDownLatch(2);

        // Act
        Future<BranchResponse> first = executor.submit(() -> {
            started.countDown();
            return branchService.updateBranchStatusAsOwnerOrStaff(
                    branch.getId(), BranchStatus.TEMPORARILY_CLOSED, OWNER_ID);
        });
        Future<BranchResponse> second = executor.submit(() -> {
            started.countDown();
            return branchService.updateBranchStatusAsOwnerOrStaff(
                    branch.getId(), BranchStatus.TEMPORARILY_CLOSED, OWNER_ID);
        });

        // Assert
        assertTrue(awaitLatch(started), "both status updates must start");
        assertWaitingForLock(first);
        assertWaitingForLock(second);
        releaseBlocker();

        List<Outcome<BranchResponse>> outcomes = List.of(awaitOutcome(first), awaitOutcome(second));
        assertThat(outcomes.stream().filter(outcome -> outcome.failure() == null).count()).isEqualTo(1);
        Outcome<BranchResponse> failed = outcomes.stream()
                .filter(outcome -> outcome.failure() != null)
                .findFirst()
                .orElseThrow();
        assertThat(failed.failure()).isInstanceOf(OptimisticLockingFailureException.class);
        Branch stored = branchState(branch.getId());
        assertThat(stored.getStatus()).isEqualTo(BranchStatus.TEMPORARILY_CLOSED);
        assertThat(stored.getVersion()).isEqualTo(initialVersion + 1);
        assertBranchEvent(
                singleBranchEvent(),
                branch.getId(),
                merchant.getId(),
                BranchStatus.TEMPORARILY_CLOSED);
    }

    @Test
    @Timeout(20)
    void closeBranchAsOwnerAndCloseMerchantConcurrently_shouldCloseOnceWithoutDuplicateEvents()
            throws Exception {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.ACTIVE);
        Branch branch = givenBranch(merchant, BranchStatus.OPEN);
        startLockBlocker(merchant.getId(), () -> {
        });
        CountDownLatch started = new CountDownLatch(2);

        // Act
        Future<BranchResponse> ownerClose = executor.submit(() -> {
            started.countDown();
            return branchService.closeBranchAsOwner(branch.getId(), OWNER_ID);
        });
        Future<?> adminClose = executor.submit(() -> {
            started.countDown();
            return merchantService.updateMerchantStatusAsAdmin(
                    merchant.getId(), MerchantStatus.CLOSED);
        });

        // Assert
        assertTrue(awaitLatch(started), "both close calls must start");
        assertWaitingForLock(ownerClose);
        assertWaitingForLock(adminClose);
        releaseBlocker();

        adminClose.get(OPERATION_TIMEOUT_SECONDS, TimeUnit.SECONDS);
        Outcome<BranchResponse> ownerOutcome = awaitOutcome(ownerClose);
        if (ownerOutcome.failure() != null) {
            assertThat(ownerOutcome.failure()).isInstanceOf(OptimisticLockingFailureException.class);
        }

        assertThat(merchantState(merchant.getId()).getStatus()).isEqualTo(MerchantStatus.CLOSED);
        assertThat(branchState(branch.getId()).getStatus()).isEqualTo(BranchStatus.CLOSED);
        assertThat(eventsOfType(MerchantEventType.MERCHANT_UPSERTED)).hasSize(1);
        assertBranchEvent(
                singleBranchEvent(), branch.getId(), merchant.getId(), BranchStatus.CLOSED);
    }

    @Test
    @Timeout(20)
    void updateBranchStatus_whenMerchantClosedUnderLockAndClosingTemporarily_shouldConflictAndRemainClosed()
            throws Exception {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.ACTIVE);
        Branch branch = givenBranch(merchant, BranchStatus.OPEN);
        startLockBlocker(merchant.getId(), () ->
                merchantService.updateMerchantStatusAsAdmin(merchant.getId(), MerchantStatus.CLOSED));

        // Act
        Future<BranchResponse> closeTemporarily = executor.submit(() ->
                branchService.updateBranchStatusAsOwnerOrStaff(
                        branch.getId(), BranchStatus.TEMPORARILY_CLOSED, OWNER_ID));

        // Assert
        assertWaitingForLock(closeTemporarily);
        releaseBlocker();

        ExecutionException failure = assertThrows(
                ExecutionException.class,
                () -> closeTemporarily.get(OPERATION_TIMEOUT_SECONDS, TimeUnit.SECONDS));
        assertThat(failure.getCause()).isInstanceOf(OptimisticLockingFailureException.class);
        assertThat(branchState(branch.getId()).getStatus()).isEqualTo(BranchStatus.CLOSED);
        assertThat(eventsOfType(MerchantEventType.MERCHANT_UPSERTED)).hasSize(1);
        assertBranchEvent(
                singleBranchEvent(), branch.getId(), merchant.getId(), BranchStatus.CLOSED);
    }

    // Parallel writes from many threads

    @Test
    @Timeout(20)
    void createBranch_whenMultipleThreadsCreateForSameMerchant_shouldCreateAllBranchesOnce()
            throws Exception {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.ACTIVE);
        startLockBlocker(merchant.getId(), () -> {
        });
        CountDownLatch started = new CountDownLatch(PARALLEL_CALLS);

        // Act
        List<Future<BranchResponse>> futures = java.util.stream.IntStream.range(0, PARALLEL_CALLS)
                .mapToObj(index -> executor.submit(() -> {
                    started.countDown();
                    return branchService.createBranch(
                            merchant.getId(), createRequest("Parallel address " + index), OWNER_ID);
                }))
                .toList();

        // Assert
        assertTrue(awaitLatch(started), "all create calls must start");
        assertWaitingForLock(futures.getFirst());
        releaseBlocker();

        List<BranchResponse> responses = new java.util.ArrayList<>();
        for (Future<BranchResponse> future : futures) {
            responses.add(future.get(OPERATION_TIMEOUT_SECONDS, TimeUnit.SECONDS));
        }
        assertThat(responses).hasSize(PARALLEL_CALLS);
        Set<UUID> responseIds = responses.stream()
                .map(BranchResponse::id)
                .collect(Collectors.toSet());
        assertThat(responseIds).hasSize(PARALLEL_CALLS);

        List<Branch> branches = branchesOf(merchant.getId());
        assertThat(branches).hasSize(PARALLEL_CALLS);
        assertThat(branches.stream().map(Branch::getId).collect(Collectors.toSet()))
                .containsExactlyInAnyOrderElementsOf(responseIds);

        List<OutboxEvent> events = eventsOfType(MerchantEventType.BRANCH_UPSERTED);
        assertThat(events).hasSize(PARALLEL_CALLS);
        Set<UUID> eventBranchIds = events.stream()
                .map(event -> UUID.fromString(event.getPayload().get("branchId").asString()))
                .collect(Collectors.toSet());
        assertThat(eventBranchIds).containsExactlyInAnyOrderElementsOf(responseIds);
    }

    @Test
    @Timeout(20)
    void updateBranch_whenMultipleThreadsUpdateDifferentBranches_shouldUpdateAllBranches()
            throws Exception {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.ACTIVE);
        List<Branch> branches = java.util.stream.IntStream.range(0, PARALLEL_CALLS)
                .mapToObj(index -> givenBranch(merchant, BranchStatus.OPEN, "Original address " + index))
                .toList();
        startLockBlocker(merchant.getId(), () -> {
        });
        CountDownLatch started = new CountDownLatch(PARALLEL_CALLS);

        // Act
        List<Future<BranchResponse>> futures = java.util.stream.IntStream.range(0, PARALLEL_CALLS)
                .mapToObj(index -> executor.submit(() -> {
                    started.countDown();
                    return branchService.updateBranch(
                            branches.get(index).getId(),
                            updateRequest("Updated address " + index),
                            OWNER_ID);
                }))
                .toList();

        // Assert
        assertTrue(awaitLatch(started), "all update calls must start");
        assertWaitingForLock(futures.getFirst());
        releaseBlocker();

        for (Future<BranchResponse> future : futures) {
            assertThat(future.get(OPERATION_TIMEOUT_SECONDS, TimeUnit.SECONDS).status())
                    .isEqualTo(BranchStatus.OPEN);
        }
        for (int index = 0; index < PARALLEL_CALLS; index++) {
            assertThat(branchState(branches.get(index).getId()).getAddress())
                    .isEqualTo("Updated address " + index);
        }
        assertThat(eventsOfType(MerchantEventType.BRANCH_UPSERTED)).hasSize(PARALLEL_CALLS);
    }

    // Read consistency

    @Test
    @Timeout(20)
    void getBranchesByMerchantId_whenMerchantCloseIsUncommitted_shouldSeeOnlyCommittedState()
            throws Exception {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.ACTIVE);
        Branch branch = givenBranch(merchant, BranchStatus.OPEN);
        CurrentUser viewer = new CurrentUser(OWNER_ID, false);
        startLockBlocker(merchant.getId(), () ->
                merchantService.updateMerchantStatusAsAdmin(merchant.getId(), MerchantStatus.CLOSED));

        // Act
        List<BranchResponse> beforeCommit = branchService.getBranchesByMerchantId(
                merchant.getId(), viewer);

        // Assert
        assertThat(beforeCommit).hasSize(1);
        assertThat(beforeCommit.getFirst().id()).isEqualTo(branch.getId());
        assertThat(beforeCommit.getFirst().status()).isEqualTo(BranchStatus.OPEN);
        assertThat(merchantState(merchant.getId()).getStatus()).isEqualTo(MerchantStatus.ACTIVE);

        releaseBlocker();

        List<BranchResponse> afterCommit = branchService.getBranchesByMerchantId(
                merchant.getId(), viewer);
        assertThat(afterCommit).hasSize(1);
        assertThat(afterCommit.getFirst().status()).isEqualTo(BranchStatus.CLOSED);
        assertThat(merchantState(merchant.getId()).getStatus()).isEqualTo(MerchantStatus.CLOSED);
        assertThat(outboxEvents()).hasSize(2);
    }

    // Fixtures and helpers

    private Merchant givenMerchant(MerchantStatus status) {
        return Objects.requireNonNull(transactionTemplate.execute(tx -> {
            Merchant merchant = new Merchant();
            merchant.setName(MERCHANT_NAME);
            merchant.setDescription(MERCHANT_DESCRIPTION);
            merchant.setPhone(MERCHANT_PHONE);
            merchant.setEmail(MERCHANT_EMAIL);
            merchant.setOwnerId(OWNER_ID);
            merchant.setStatus(status);
            return merchantRepository.saveAndFlush(merchant);
        }));
    }

    private Branch givenBranch(Merchant merchant, BranchStatus status) {
        return givenBranch(merchant, status, ORIGINAL_ADDRESS);
    }

    private Branch givenBranch(Merchant merchant, BranchStatus status, String address) {
        return Objects.requireNonNull(transactionTemplate.execute(tx -> {
            Branch branch = new Branch();
            branch.setMerchant(merchantRepository.findById(merchant.getId()).orElseThrow());
            branch.setAddress(address);
            branch.setLatitude(LATITUDE);
            branch.setLongitude(LONGITUDE);
            branch.setTimezone(TIMEZONE);
            branch.setOpen24x7(false);
            branch.setOpeningHours(List.of());
            branch.setStatus(status);
            return branchRepository.saveAndFlush(branch);
        }));
    }

    private CreateBranchRequest createRequest() {
        return createRequest(ORIGINAL_ADDRESS);
    }

    private CreateBranchRequest createRequest(String address) {
        return new CreateBranchRequest(address, LATITUDE, LONGITUDE, TIMEZONE, false, List.of());
    }

    private UpdateBranchRequest updateRequest(String address) {
        return new UpdateBranchRequest(address, LATITUDE, LONGITUDE, TIMEZONE, false, List.of());
    }

    private Merchant merchantState(UUID merchantId) {
        return Objects.requireNonNull(transactionTemplate.execute(tx ->
                merchantRepository.findById(merchantId).orElseThrow()));
    }

    private Branch branchState(UUID branchId) {
        return Objects.requireNonNull(transactionTemplate.execute(tx ->
                branchRepository.findById(branchId).orElseThrow()));
    }

    private List<Branch> branchesOf(UUID merchantId) {
        return Objects.requireNonNull(transactionTemplate.execute(tx ->
                branchRepository.findAllByMerchantIdAndStatusIn(
                        merchantId,
                        List.of(
                                BranchStatus.OPEN,
                                BranchStatus.TEMPORARILY_CLOSED,
                                BranchStatus.CLOSED))));
    }

    private void assertBranchUnchanged(UUID branchId, BranchStatus status, String address, long version) {
        Branch stored = branchState(branchId);
        assertThat(stored.getStatus()).isEqualTo(status);
        assertThat(stored.getAddress()).isEqualTo(address);
        assertThat(stored.getVersion()).isEqualTo(version);
    }

    private List<OutboxEvent> outboxEvents() {
        return Objects.requireNonNull(transactionTemplate.execute(tx ->
                outboxEventRepository.findAll()));
    }

    private List<OutboxEvent> eventsOfType(MerchantEventType type) {
        return outboxEvents().stream()
                .filter(event -> event.getEventType().equals(type.value()))
                .toList();
    }

    private OutboxEvent singleBranchEvent() {
        List<OutboxEvent> events = eventsOfType(MerchantEventType.BRANCH_UPSERTED);
        assertThat(events).hasSize(1);
        return events.getFirst();
    }

    private void assertBranchEvent(
            OutboxEvent event, UUID branchId, UUID merchantId, BranchStatus status) {
        assertThat(event.getAggregateType()).isEqualTo(MERCHANT_STREAM);
        assertThat(event.getAggregateId()).isEqualTo(merchantId);
        JsonNode payload = event.getPayload();
        assertThat(payload.get("branchId").asString()).isEqualTo(branchId.toString());
        assertThat(payload.get("merchantId").asString()).isEqualTo(merchantId.toString());
        assertThat(payload.get("status").asString()).isEqualTo(status.name());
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
