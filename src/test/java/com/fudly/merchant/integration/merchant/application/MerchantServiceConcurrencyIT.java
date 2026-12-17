package com.fudly.merchant.integration.merchant.application;

import com.fudly.common.merchant.MerchantEventType;
import com.fudly.merchant.branch.domain.model.Branch;
import com.fudly.merchant.branch.domain.model.BranchStatus;
import com.fudly.merchant.branch.domain.repository.BranchRepository;
import com.fudly.merchant.branch.domain.repository.BranchStaffRepository;
import com.fudly.merchant.integration.IntegrationTestBase;
import com.fudly.merchant.merchant.api.dto.MerchantResponse;
import com.fudly.merchant.merchant.api.dto.UpdateMerchantRequest;
import com.fudly.merchant.merchant.application.MerchantService;
import com.fudly.merchant.merchant.domain.exception.InvalidMerchantStatusTransitionException;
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

class MerchantServiceConcurrencyIT extends IntegrationTestBase {
    private static final UUID OWNER_ID = UUID.randomUUID();
    private static final String MERCHANT_NAME = "Test Merchant";
    private static final String MERCHANT_DESCRIPTION = "Merchant description";
    private static final String MERCHANT_PHONE = "+998900000000";
    private static final String MERCHANT_EMAIL = "merchant@fudly.test";
    private static final String BRANCH_ADDRESS = "Amir Temur 1";
    private static final String MERCHANT_STREAM = "merchant";
    private static final long LOCK_WAIT_TIMEOUT_MILLIS = 750;
    private static final long OPERATION_TIMEOUT_SECONDS = 10;

    @Autowired
    private MerchantService merchantService;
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
    private ExecutorService executor;
    private CountDownLatch releaseLock;
    private AtomicReference<Throwable> blockerFailure;
    private Thread blocker;

    @BeforeEach
    void setUp() {
        transactionTemplate = new TransactionTemplate(transactionManager);
        executor = Executors.newFixedThreadPool(4);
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

    // Concurrency and locking

    @Test
    @Timeout(20)
    void updateMerchantStatusAsAdmin_whenLockIsHeldAndStatusChanges_shouldWaitThenUseFreshStatus() throws Exception {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.PENDING_VERIFICATION, OWNER_ID);
        startLockBlocker(merchant.getId(), () ->
                merchantRepository.findById(merchant.getId()).orElseThrow()
                        .setStatus(MerchantStatus.ACTIVE));

        // Act
        Future<Void> update = executor.submit(() -> {
            merchantService.updateMerchantStatusAsAdmin(merchant.getId(), MerchantStatus.REJECTED);
            return null;
        });

        // Assert
        assertWaitingForLock(update);
        releaseBlocker();

        ExecutionException failure = assertThrows(
                ExecutionException.class,
                () -> update.get(OPERATION_TIMEOUT_SECONDS, TimeUnit.SECONDS));
        assertThat(failure.getCause()).isInstanceOf(InvalidMerchantStatusTransitionException.class);
        assertThat(merchantState(merchant.getId()).getStatus()).isEqualTo(MerchantStatus.ACTIVE);
        assertThat(events()).isEmpty();
    }

    @Test
    @Timeout(20)
    void closeMerchantAsOwner_whenLockIsHeldAndBranchIsCreated_shouldWaitThenCascadeToCreatedBranch()
            throws Exception {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.ACTIVE, OWNER_ID);
        startLockBlocker(merchant.getId(), () -> {
            Branch branch = new Branch();
            branch.setMerchant(merchantRepository.findById(merchant.getId()).orElseThrow());
            branch.setAddress(BRANCH_ADDRESS);
            branch.setLatitude(41.311);
            branch.setLongitude(69.24);
            branch.setTimezone(Branch.DEFAULT_TIMEZONE);
            branch.setOpen24x7(false);
            branch.setOpeningHours(List.of());
            branch.setStatus(BranchStatus.OPEN);
            branchRepository.saveAndFlush(branch);
        });

        // Act
        Future<MerchantResponse> close = executor.submit(
                () -> merchantService.closeMerchantAsOwner(merchant.getId(), OWNER_ID));

        // Assert
        assertWaitingForLock(close);
        releaseBlocker();

        MerchantResponse response = close.get(OPERATION_TIMEOUT_SECONDS, TimeUnit.SECONDS);
        assertThat(response.status()).isEqualTo(MerchantStatus.CLOSED);
        assertThat(merchantState(merchant.getId()).getStatus()).isEqualTo(MerchantStatus.CLOSED);
        List<Branch> branches = branchesOf(merchant.getId());
        assertThat(branches).hasSize(1);
        assertThat(branches.getFirst().getStatus()).isEqualTo(BranchStatus.CLOSED);
        assertThat(events()).hasSize(2);
        assertMerchantEvent(
                singleEvent(MerchantEventType.MERCHANT_UPSERTED),
                merchant.getId(),
                MERCHANT_NAME,
                MerchantStatus.CLOSED);
        OutboxEvent branchEvent = singleEvent(MerchantEventType.BRANCH_UPSERTED);
        assertThat(branchEvent.getPayload().get("branchId").asString())
                .isEqualTo(branches.getFirst().getId().toString());
        assertThat(branchEvent.getPayload().get("status").asString()).isEqualTo(BranchStatus.CLOSED.name());
    }

    @Test
    @Timeout(20)
    void closeMerchantConcurrently_whenAdminAndOwnerClose_shouldSerializeWithoutDuplicateEvents() throws Exception {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.ACTIVE, OWNER_ID);
        Branch open = givenBranch(merchant, BranchStatus.OPEN);
        Branch temporarilyClosed = givenBranch(merchant, BranchStatus.TEMPORARILY_CLOSED);
        Branch alreadyClosed = givenBranch(merchant, BranchStatus.CLOSED);
        startLockBlocker(merchant.getId(), () -> {
        });
        CountDownLatch started = new CountDownLatch(2);

        // Act
        Future<MerchantResponse> adminClose = executor.submit(() -> {
            started.countDown();
            return merchantService.updateMerchantStatusAsAdmin(merchant.getId(), MerchantStatus.CLOSED);
        });
        Future<MerchantResponse> ownerClose = executor.submit(() -> {
            started.countDown();
            return merchantService.closeMerchantAsOwner(merchant.getId(), OWNER_ID);
        });

        // Assert
        assertTrue(awaitLatch(started), "both close calls must start");
        assertWaitingForLock(adminClose);
        assertWaitingForLock(ownerClose);
        releaseBlocker();

        assertThat(adminClose.get(OPERATION_TIMEOUT_SECONDS, TimeUnit.SECONDS).status())
                .isEqualTo(MerchantStatus.CLOSED);
        assertThat(ownerClose.get(OPERATION_TIMEOUT_SECONDS, TimeUnit.SECONDS).status())
                .isEqualTo(MerchantStatus.CLOSED);
        assertThat(merchantState(merchant.getId()).getStatus()).isEqualTo(MerchantStatus.CLOSED);
        assertThat(branchStatus(open.getId())).isEqualTo(BranchStatus.CLOSED);
        assertThat(branchStatus(temporarilyClosed.getId())).isEqualTo(BranchStatus.CLOSED);
        assertThat(branchStatus(alreadyClosed.getId())).isEqualTo(BranchStatus.CLOSED);
        assertThat(events()).hasSize(3);
        assertMerchantEvent(
                singleEvent(MerchantEventType.MERCHANT_UPSERTED),
                merchant.getId(),
                MERCHANT_NAME,
                MerchantStatus.CLOSED);
        List<OutboxEvent> branchEvents = eventsOfType(MerchantEventType.BRANCH_UPSERTED);
        assertThat(branchIds(branchEvents)).containsExactlyInAnyOrder(open.getId(), temporarilyClosed.getId());
        assertThat(branchIds(branchEvents)).doesNotContain(alreadyClosed.getId());
    }

    @Test
    @Timeout(20)
    void updateMerchant_whenUpdatedConcurrently_shouldRejectOneWithOptimisticLockingFailure() throws Exception {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.ACTIVE, OWNER_ID);
        long initialVersion = merchantState(merchant.getId()).getVersion();
        startLockBlocker(merchant.getId(), () -> {
        });
        CountDownLatch started = new CountDownLatch(2);

        // Act
        Future<MerchantResponse> first = executor.submit(() -> {
            started.countDown();
            return merchantService.updateMerchant(
                    merchant.getId(), updateRequest("First update"), OWNER_ID);
        });
        Future<MerchantResponse> second = executor.submit(() -> {
            started.countDown();
            return merchantService.updateMerchant(
                    merchant.getId(), updateRequest("Second update"), OWNER_ID);
        });

        // Assert
        assertTrue(awaitLatch(started), "both update calls must start");
        assertWaitingForLock(first);
        assertWaitingForLock(second);
        releaseBlocker();

        List<Outcome<MerchantResponse>> outcomes = List.of(awaitOutcome(first), awaitOutcome(second));
        assertThat(outcomes.stream().filter(outcome -> outcome.failure() == null).count()).isEqualTo(1);
        Outcome<MerchantResponse> failed = outcomes.stream()
                .filter(outcome -> outcome.failure() != null)
                .findFirst()
                .orElseThrow();
        assertThat(failed.failure()).isInstanceOf(OptimisticLockingFailureException.class);
        MerchantResponse winner = outcomes.stream()
                .filter(outcome -> outcome.failure() == null)
                .findFirst()
                .orElseThrow()
                .value();

        Merchant stored = merchantState(merchant.getId());
        assertThat(stored.getName()).isEqualTo(winner.name());
        assertThat(stored.getVersion()).isEqualTo(initialVersion + 1);
        assertThat(events()).hasSize(1);
        OutboxEvent event = singleEvent(MerchantEventType.MERCHANT_UPSERTED);
        assertMerchantEvent(event, merchant.getId(), winner.name(), MerchantStatus.ACTIVE);
    }

    // Fixtures and helpers

    private Merchant givenMerchant(MerchantStatus status, UUID ownerId) {
        return Objects.requireNonNull(transactionTemplate.execute(tx -> {
            Merchant merchant = new Merchant();
            merchant.setName(MERCHANT_NAME);
            merchant.setDescription(MERCHANT_DESCRIPTION);
            merchant.setPhone(MERCHANT_PHONE);
            merchant.setEmail(MERCHANT_EMAIL);
            merchant.setOwnerId(ownerId);
            merchant.setStatus(status);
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

    private Merchant merchantState(UUID merchantId) {
        return Objects.requireNonNull(transactionTemplate.execute(tx ->
                merchantRepository.findById(merchantId).orElseThrow()));
    }

    private BranchStatus branchStatus(UUID branchId) {
        return Objects.requireNonNull(transactionTemplate.execute(tx ->
                branchRepository.findById(branchId).orElseThrow().getStatus()));
    }

    private List<Branch> branchesOf(UUID merchantId) {
        return Objects.requireNonNull(transactionTemplate.execute(tx ->
                branchRepository.findAllByMerchantIdAndStatusIn(
                        merchantId,
                        List.of(BranchStatus.OPEN, BranchStatus.TEMPORARILY_CLOSED, BranchStatus.CLOSED))));
    }

    private List<OutboxEvent> events() {
        return Objects.requireNonNull(transactionTemplate.execute(tx -> outboxEventRepository.findAll()));
    }

    private List<OutboxEvent> eventsOfType(MerchantEventType type) {
        return events().stream()
                .filter(event -> event.getEventType().equals(type.value()))
                .toList();
    }

    private OutboxEvent singleEvent(MerchantEventType type) {
        List<OutboxEvent> matching = eventsOfType(type);
        assertThat(matching).hasSize(1);
        return matching.getFirst();
    }

    private Set<UUID> branchIds(List<OutboxEvent> events) {
        return events.stream()
                .map(event -> UUID.fromString(event.getPayload().get("branchId").asString()))
                .collect(Collectors.toSet());
    }

    private void assertMerchantEvent(
            OutboxEvent event,
            UUID merchantId,
            String expectedName,
            MerchantStatus expectedStatus) {
        assertThat(event.getAggregateType()).isEqualTo(MERCHANT_STREAM);
        assertThat(event.getAggregateId()).isEqualTo(merchantId);
        JsonNode payload = event.getPayload();
        assertThat(payload.get("merchantId").asString()).isEqualTo(merchantId.toString());
        assertThat(payload.get("name").asString()).isEqualTo(expectedName);
        assertThat(payload.get("status").asString()).isEqualTo(expectedStatus.name());
    }

    private void cleanDatabase() {
        transactionTemplate.executeWithoutResult(tx -> {
            outboxEventRepository.deleteAll();
            branchStaffRepository.deleteAll();
            branchRepository.deleteAll();
            merchantRepository.deleteAll();
        });
    }

    private UpdateMerchantRequest updateRequest(String name) {
        return new UpdateMerchantRequest(
                name, "Updated description", "+998911111111", "updated@fudly.test");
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

    private Outcome<MerchantResponse> awaitOutcome(Future<MerchantResponse> future) throws Exception {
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

    private record Outcome<T>(T value, Throwable failure) {
    }
}
