package com.fudly.merchant.integration.merchant.application;

import com.fudly.common.merchant.MerchantEventType;
import com.fudly.merchant.branch.domain.model.Branch;
import com.fudly.merchant.branch.domain.model.BranchStaff;
import com.fudly.merchant.branch.domain.model.BranchStatus;
import com.fudly.merchant.branch.domain.repository.BranchRepository;
import com.fudly.merchant.branch.domain.repository.BranchStaffRepository;
import com.fudly.merchant.integration.IntegrationTestBase;
import com.fudly.merchant.merchant.api.dto.CreateMerchantRequest;
import com.fudly.merchant.merchant.application.MerchantService;
import com.fudly.merchant.merchant.api.dto.MerchantFilter;
import com.fudly.merchant.merchant.api.dto.MerchantResponse;
import com.fudly.merchant.merchant.api.dto.UpdateMerchantRequest;
import com.fudly.merchant.merchant.domain.exception.InvalidMerchantStatusTransitionException;
import com.fudly.merchant.merchant.domain.exception.MerchantAccessDeniedException;
import com.fudly.merchant.merchant.domain.exception.MerchantNotEditableException;
import com.fudly.merchant.merchant.domain.exception.MerchantNotFoundException;
import com.fudly.merchant.merchant.domain.model.Merchant;
import com.fudly.merchant.merchant.domain.model.MerchantStatus;
import com.fudly.merchant.merchant.domain.repository.MerchantRepository;
import com.fudly.merchant.shared.api.PageResponse;
import com.fudly.merchant.shared.outbox.OutboxEvent;
import com.fudly.merchant.shared.outbox.OutboxEventRepository;
import com.fudly.merchant.shared.security.CurrentUser;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

public class MerchantServiceIT extends IntegrationTestBase {
    private static final UUID OWNER_ID = UUID.randomUUID();
    private static final UUID OTHER_USER_ID = UUID.randomUUID();
    private static final UUID STAFF_ID = UUID.randomUUID();
    private static final String MERCHANT_NAME = "Test Merchant";
    private static final String MERCHANT_DESCRIPTION = "Merchant description";
    private static final String MERCHANT_PHONE = "+998900000000";
    private static final String MERCHANT_EMAIL = "merchant@fudly.test";
    private static final String BRANCH_ADDRESS = "Amir Temur 1";
    private static final String MERCHANT_STREAM = "merchant";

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
    @Autowired
    private JdbcTemplate jdbcTemplate;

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

    // getMerchantById

    @Test
    void getMerchantById_whenMerchantIsActiveAndViewerIsCustomer_shouldReturnMappedResponse() {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.ACTIVE, OWNER_ID);

        // Act
        MerchantResponse response = merchantService.getMerchantById(
                merchant.getId(), new CurrentUser(OTHER_USER_ID, false));

        // Assert
        assertThat(response.id()).isEqualTo(merchant.getId());
        assertThat(response.name()).isEqualTo(MERCHANT_NAME);
        assertThat(response.description()).isEqualTo(MERCHANT_DESCRIPTION);
        assertThat(response.phone()).isEqualTo(MERCHANT_PHONE);
        assertThat(response.email()).isEqualTo(MERCHANT_EMAIL);
        assertThat(response.status()).isEqualTo(MerchantStatus.ACTIVE);
    }

    @ParameterizedTest
    @EnumSource(value = MerchantStatus.class, names = {"PENDING_VERIFICATION", "SUSPENDED", "REJECTED"})
    void getMerchantById_whenMerchantIsHiddenAndViewerIsCustomer_shouldThrowMerchantNotFoundException(
            MerchantStatus status) {
        // Arrange
        Merchant merchant = givenMerchant(status, OWNER_ID);

        // Act & Assert
        assertThatThrownBy(() -> merchantService.getMerchantById(
                merchant.getId(), new CurrentUser(OTHER_USER_ID, false)))
                .isInstanceOf(MerchantNotFoundException.class);
    }

    @Test
    void getMerchantById_whenMerchantIsClosed_shouldReturnMerchantToCustomer() {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.CLOSED, OWNER_ID);

        // Act
        MerchantResponse response = merchantService.getMerchantById(
                merchant.getId(), new CurrentUser(OTHER_USER_ID, false));

        // Assert
        assertThat(response.id()).isEqualTo(merchant.getId());
        assertThat(response.status()).isEqualTo(MerchantStatus.CLOSED);
    }

    @Test
    void getMerchantById_whenViewerIsAdmin_shouldReturnHiddenMerchant() {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.SUSPENDED, OWNER_ID);

        // Act
        MerchantResponse response = merchantService.getMerchantById(
                merchant.getId(), new CurrentUser(OTHER_USER_ID, true));

        // Assert
        assertThat(response.id()).isEqualTo(merchant.getId());
        assertThat(response.status()).isEqualTo(MerchantStatus.SUSPENDED);
    }

    @Test
    void getMerchantById_whenViewerIsOwner_shouldReturnHiddenMerchant() {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.PENDING_VERIFICATION, OWNER_ID);

        // Act
        MerchantResponse response = merchantService.getMerchantById(
                merchant.getId(), new CurrentUser(OWNER_ID, false));

        // Assert
        assertThat(response.id()).isEqualTo(merchant.getId());
        assertThat(response.status()).isEqualTo(MerchantStatus.PENDING_VERIFICATION);
    }

    @Test
    void getMerchantById_whenViewerIsAssignedStaff_shouldReturnHiddenMerchant() {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.REJECTED, OWNER_ID);
        Branch branch = givenBranch(merchant, BranchStatus.CLOSED);
        givenStaff(branch, STAFF_ID);

        // Act
        MerchantResponse response = merchantService.getMerchantById(
                merchant.getId(), new CurrentUser(STAFF_ID, false));

        // Assert
        assertThat(response.id()).isEqualTo(merchant.getId());
        assertThat(response.status()).isEqualTo(MerchantStatus.REJECTED);
    }

    @Test
    void getMerchantById_whenViewerIsStaffOfAnotherMerchant_shouldThrowMerchantNotFoundException() {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.SUSPENDED, OWNER_ID);
        Merchant otherMerchant = givenMerchant(MerchantStatus.ACTIVE, OTHER_USER_ID);
        Branch otherBranch = givenBranch(otherMerchant, BranchStatus.OPEN);
        givenStaff(otherBranch, STAFF_ID);

        // Act & Assert
        assertThatThrownBy(() -> merchantService.getMerchantById(
                merchant.getId(), new CurrentUser(STAFF_ID, false)))
                .isInstanceOf(MerchantNotFoundException.class);
    }

    @Test
    void getMerchantById_whenMerchantNotFound_shouldThrowMerchantNotFoundException() {
        // Act & Assert
        assertThatThrownBy(() -> merchantService.getMerchantById(
                UUID.randomUUID(), new CurrentUser(OWNER_ID, false)))
                .isInstanceOf(MerchantNotFoundException.class);
    }

    // getMerchantsByOwnerId

    @Test
    void getMerchantsByOwnerId_whenOwnerHasMerchants_shouldReturnOnlyOwnInDescendingCreationOrder() {
        // Arrange
        Merchant older = givenMerchant(MerchantStatus.SUSPENDED, OWNER_ID, "Older merchant");
        Merchant newer = givenMerchant(MerchantStatus.PENDING_VERIFICATION, OWNER_ID, "Newer merchant");
        Merchant foreign = givenMerchant(MerchantStatus.ACTIVE, OTHER_USER_ID, "Foreign merchant");
        setCreatedAt(older.getId(), Instant.parse("2026-01-01T10:00:00Z"));
        setCreatedAt(newer.getId(), Instant.parse("2026-01-02T10:00:00Z"));
        setCreatedAt(foreign.getId(), Instant.parse("2026-01-03T10:00:00Z"));

        // Act
        List<MerchantResponse> responses = merchantService.getMerchantsByOwnerId(OWNER_ID);

        // Assert
        assertThat(responses)
                .extracting(MerchantResponse::id)
                .containsExactly(newer.getId(), older.getId());
        assertThat(responses.getFirst().name()).isEqualTo("Newer merchant");
        assertThat(responses.getFirst().status()).isEqualTo(MerchantStatus.PENDING_VERIFICATION);
        assertThat(responses.getLast().name()).isEqualTo("Older merchant");
        assertThat(responses.getLast().status()).isEqualTo(MerchantStatus.SUSPENDED);
    }

    @Test
    void getMerchantsByOwnerId_whenOwnerHasNoMerchants_shouldReturnEmptyList() {
        // Act
        List<MerchantResponse> responses = merchantService.getMerchantsByOwnerId(OTHER_USER_ID);

        // Assert
        assertThat(responses).isEmpty();
    }

    // getMerchants

    @Test
    void getMerchants_whenFilterIsEmpty_shouldReturnPagedMerchantsOrderedByPageable() {
        // Arrange
        Merchant first = givenMerchant(MerchantStatus.ACTIVE, OWNER_ID, "First");
        Merchant second = givenMerchant(MerchantStatus.SUSPENDED, OWNER_ID, "Second");
        Merchant third = givenMerchant(MerchantStatus.ACTIVE, OWNER_ID, "Third");
        setCreatedAt(first.getId(), Instant.parse("2026-01-01T10:00:00Z"));
        setCreatedAt(second.getId(), Instant.parse("2026-01-02T10:00:00Z"));
        setCreatedAt(third.getId(), Instant.parse("2026-01-03T10:00:00Z"));
        Pageable pageable = PageRequest.of(0, 2, Sort.by(Sort.Direction.DESC, "createdAt"));

        // Act
        PageResponse<MerchantResponse> page = merchantService.getMerchants(new MerchantFilter(), pageable);

        // Assert
        assertThat(page.content())
                .extracting(MerchantResponse::id)
                .containsExactly(third.getId(), second.getId());
        assertThat(page.page()).isZero();
        assertThat(page.size()).isEqualTo(2);
        assertThat(page.totalElements()).isEqualTo(3);
        assertThat(page.totalPages()).isEqualTo(2);
    }

    @Test
    void getMerchants_whenStatusFilterProvided_shouldReturnOnlyMatchingMerchants() {
        // Arrange
        Merchant active = givenMerchant(MerchantStatus.ACTIVE, OWNER_ID, "Active");
        givenMerchant(MerchantStatus.SUSPENDED, OWNER_ID, "Suspended");
        Merchant secondActive = givenMerchant(MerchantStatus.ACTIVE, OWNER_ID, "Second active");
        setCreatedAt(active.getId(), Instant.parse("2026-01-01T10:00:00Z"));
        setCreatedAt(secondActive.getId(), Instant.parse("2026-01-02T10:00:00Z"));
        MerchantFilter filter = new MerchantFilter();
        filter.setStatus(MerchantStatus.ACTIVE);

        // Act
        PageResponse<MerchantResponse> page = merchantService.getMerchants(
                filter,
                PageRequest.of(0, 10, Sort.by(Sort.Direction.DESC, "createdAt")));

        // Assert
        assertThat(page.content())
                .extracting(MerchantResponse::id)
                .containsExactly(secondActive.getId(), active.getId());
        assertThat(page.content())
                .allSatisfy(response -> assertThat(response.status()).isEqualTo(MerchantStatus.ACTIVE));
        assertThat(page.totalElements()).isEqualTo(2);
        assertThat(page.totalPages()).isEqualTo(1);
    }

    // createMerchant

    @Test
    void createMerchant_whenValidRequest_shouldPersistPendingMerchantAndPublishNothing() {
        // Act
        MerchantResponse response = merchantService.createMerchant(createRequest(), OWNER_ID);

        // Assert
        assertThat(response.id()).isNotNull();
        assertThat(response.name()).isEqualTo(MERCHANT_NAME);
        assertThat(response.description()).isEqualTo(MERCHANT_DESCRIPTION);
        assertThat(response.phone()).isEqualTo(MERCHANT_PHONE);
        assertThat(response.email()).isEqualTo(MERCHANT_EMAIL);
        assertThat(response.status()).isEqualTo(MerchantStatus.PENDING_VERIFICATION);

        Merchant stored = merchantState(response.id());
        assertThat(stored.getOwnerId()).isEqualTo(OWNER_ID);
        assertThat(stored.getStatus()).isEqualTo(MerchantStatus.PENDING_VERIFICATION);
        assertThat(stored.getName()).isEqualTo(MERCHANT_NAME);
        assertThat(stored.getDescription()).isEqualTo(MERCHANT_DESCRIPTION);
        assertThat(stored.getPhone()).isEqualTo(MERCHANT_PHONE);
        assertThat(stored.getEmail()).isEqualTo(MERCHANT_EMAIL);
        assertThat(events()).isEmpty();
    }

    // updateMerchant

    @ParameterizedTest
    @MethodSource("editableStatusesWithExpectedEventCount")
    void updateMerchant_whenMerchantIsEditable_shouldUpdateAndPublishAccordingToStatus(
            MerchantStatus status, int expectedEventCount) {
        // Arrange
        Merchant merchant = givenMerchant(status, OWNER_ID);
        UpdateMerchantRequest request = updateRequest("Updated name");

        // Act
        MerchantResponse response = merchantService.updateMerchant(merchant.getId(), request, OWNER_ID);

        // Assert
        assertThat(response.name()).isEqualTo("Updated name");
        assertThat(response.description()).isEqualTo("Updated description");
        assertThat(response.phone()).isEqualTo("+998911111111");
        assertThat(response.email()).isEqualTo("updated@fudly.test");
        assertThat(response.status()).isEqualTo(status);

        Merchant stored = merchantState(merchant.getId());
        assertThat(stored.getName()).isEqualTo("Updated name");
        assertThat(stored.getDescription()).isEqualTo("Updated description");
        assertThat(stored.getPhone()).isEqualTo("+998911111111");
        assertThat(stored.getEmail()).isEqualTo("updated@fudly.test");
        assertThat(stored.getOwnerId()).isEqualTo(OWNER_ID);
        assertThat(stored.getStatus()).isEqualTo(status);

        if (expectedEventCount == 0) {
            assertThat(events()).isEmpty();
        } else {
            OutboxEvent event = singleEvent(MerchantEventType.MERCHANT_UPSERTED);
            assertMerchantEvent(event, merchant.getId(), "Updated name", status);
            assertThat(events()).hasSize(expectedEventCount);
        }
    }

    @Test
    void updateMerchant_whenMerchantNotFound_shouldThrowMerchantNotFoundException() {
        // Act & Assert
        assertThatThrownBy(() -> merchantService.updateMerchant(
                UUID.randomUUID(), updateRequest("Updated name"), OWNER_ID))
                .isInstanceOf(MerchantNotFoundException.class);

        // Assert
        assertThat(events()).isEmpty();
    }

    @Test
    void updateMerchant_whenCallerIsNotOwner_shouldThrowAccessDeniedAndLeaveMerchantUnchanged() {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.ACTIVE, OWNER_ID);

        // Act & Assert
        assertThatThrownBy(() -> merchantService.updateMerchant(
                merchant.getId(), updateRequest("Updated name"), OTHER_USER_ID))
                .isInstanceOf(MerchantAccessDeniedException.class);

        // Assert
        Merchant stored = merchantState(merchant.getId());
        assertThat(stored.getName()).isEqualTo(MERCHANT_NAME);
        assertThat(stored.getDescription()).isEqualTo(MERCHANT_DESCRIPTION);
        assertThat(stored.getVersion()).isEqualTo(merchant.getVersion());
        assertThat(events()).isEmpty();
    }

    @ParameterizedTest
    @EnumSource(value = MerchantStatus.class, names = {"REJECTED", "CLOSED"})
    void updateMerchant_whenMerchantIsTerminal_shouldThrowNotEditableAndLeaveMerchantUnchanged(
            MerchantStatus status) {
        // Arrange
        Merchant merchant = givenMerchant(status, OWNER_ID);

        // Act & Assert
        assertThatThrownBy(() -> merchantService.updateMerchant(
                merchant.getId(), updateRequest("Updated name"), OWNER_ID))
                .isInstanceOf(MerchantNotEditableException.class);

        // Assert
        Merchant stored = merchantState(merchant.getId());
        assertThat(stored.getName()).isEqualTo(MERCHANT_NAME);
        assertThat(stored.getStatus()).isEqualTo(status);
        assertThat(stored.getVersion()).isEqualTo(merchant.getVersion());
        assertThat(events()).isEmpty();
    }

    // updateMerchantStatusAsAdmin

    @ParameterizedTest
    @MethodSource("allowedPublishingAdminTransitions")
    void updateMerchantStatusAsAdmin_whenTransitionIsAllowed_shouldPersistStatusAndPublishMerchantEvent(
            MerchantStatus source, MerchantStatus target) {
        // Arrange
        Merchant merchant = givenMerchant(source, OWNER_ID);

        // Act
        MerchantResponse response = merchantService.updateMerchantStatusAsAdmin(merchant.getId(), target);

        // Assert
        assertThat(response.id()).isEqualTo(merchant.getId());
        assertThat(response.status()).isEqualTo(target);
        assertThat(merchantState(merchant.getId()).getStatus()).isEqualTo(target);
        OutboxEvent event = singleEvent(MerchantEventType.MERCHANT_UPSERTED);
        assertMerchantEvent(event, merchant.getId(), MERCHANT_NAME, target);
        assertThat(eventsOfType(MerchantEventType.BRANCH_UPSERTED)).isEmpty();
    }

    @ParameterizedTest
    @EnumSource(value = MerchantStatus.class, names = {"REJECTED", "CLOSED"})
    void updateMerchantStatusAsAdmin_whenPendingMerchantMovesToTerminal_shouldNotPublishMerchantEvent(
            MerchantStatus target) {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.PENDING_VERIFICATION, OWNER_ID);

        // Act
        MerchantResponse response = merchantService.updateMerchantStatusAsAdmin(merchant.getId(), target);

        // Assert
        assertThat(response.status()).isEqualTo(target);
        assertThat(merchantState(merchant.getId()).getStatus()).isEqualTo(target);
        assertThat(events()).isEmpty();
    }

    @Test
    void updateMerchantStatusAsAdmin_whenStatusIsUnchanged_shouldReturnResponseWithoutEventsOrCascade() {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.ACTIVE, OWNER_ID);
        Branch branch = givenBranch(merchant, BranchStatus.OPEN);

        // Act
        MerchantResponse response = merchantService.updateMerchantStatusAsAdmin(
                merchant.getId(), MerchantStatus.ACTIVE);

        // Assert
        assertThat(response.status()).isEqualTo(MerchantStatus.ACTIVE);
        assertThat(branchStatus(branch.getId())).isEqualTo(BranchStatus.OPEN);
        assertThat(events()).isEmpty();
    }

    @ParameterizedTest
    @MethodSource("invalidAdminTransitions")
    void updateMerchantStatusAsAdmin_whenTransitionIsInvalid_shouldThrowAndLeaveStateUnchanged(
            MerchantStatus source, MerchantStatus target) {
        // Arrange
        Merchant merchant = givenMerchant(source, OWNER_ID);
        Branch branch = givenBranch(merchant, BranchStatus.OPEN);

        // Act & Assert
        assertThatThrownBy(() -> merchantService.updateMerchantStatusAsAdmin(merchant.getId(), target))
                .isInstanceOf(InvalidMerchantStatusTransitionException.class);

        // Assert
        Merchant stored = merchantState(merchant.getId());
        assertThat(stored.getStatus()).isEqualTo(source);
        assertThat(stored.getVersion()).isEqualTo(merchant.getVersion());
        assertThat(branchStatus(branch.getId())).isEqualTo(BranchStatus.OPEN);
        assertThat(events()).isEmpty();
    }

    @Test
    void updateMerchantStatusAsAdmin_whenMerchantNotFound_shouldThrowMerchantNotFoundException() {
        // Act & Assert
        assertThatThrownBy(() -> merchantService.updateMerchantStatusAsAdmin(
                UUID.randomUUID(), MerchantStatus.ACTIVE))
                .isInstanceOf(MerchantNotFoundException.class);

        // Assert
        assertThat(events()).isEmpty();
    }

    @Test
    void updateMerchantStatusAsAdmin_whenSuspendingMerchant_shouldLeaveBranchesUntouched() {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.ACTIVE, OWNER_ID);
        Branch open = givenBranch(merchant, BranchStatus.OPEN);
        Branch temporarilyClosed = givenBranch(merchant, BranchStatus.TEMPORARILY_CLOSED);

        // Act
        merchantService.updateMerchantStatusAsAdmin(merchant.getId(), MerchantStatus.SUSPENDED);

        // Assert
        assertThat(branchStatus(open.getId())).isEqualTo(BranchStatus.OPEN);
        assertThat(branchStatus(temporarilyClosed.getId())).isEqualTo(BranchStatus.TEMPORARILY_CLOSED);
        assertThat(eventsOfType(MerchantEventType.MERCHANT_UPSERTED)).hasSize(1);
        assertThat(eventsOfType(MerchantEventType.BRANCH_UPSERTED)).isEmpty();
    }

    @Test
    void updateMerchantStatusAsAdmin_whenClosingTerminalMerchant_shouldCloseBranchesAndPublishEvents() {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.ACTIVE, OWNER_ID);
        Branch open = givenBranch(merchant, BranchStatus.OPEN);
        Branch temporarilyClosed = givenBranch(merchant, BranchStatus.TEMPORARILY_CLOSED);
        Branch alreadyClosed = givenBranch(merchant, BranchStatus.CLOSED);

        // Act
        MerchantResponse response = merchantService.updateMerchantStatusAsAdmin(
                merchant.getId(), MerchantStatus.CLOSED);

        // Assert
        assertThat(response.status()).isEqualTo(MerchantStatus.CLOSED);
        assertThat(merchantState(merchant.getId()).getStatus()).isEqualTo(MerchantStatus.CLOSED);
        assertThat(branchStatus(open.getId())).isEqualTo(BranchStatus.CLOSED);
        assertThat(branchStatus(temporarilyClosed.getId())).isEqualTo(BranchStatus.CLOSED);
        assertThat(branchStatus(alreadyClosed.getId())).isEqualTo(BranchStatus.CLOSED);

        assertThat(events()).hasSize(3);
        OutboxEvent merchantEvent = singleEvent(MerchantEventType.MERCHANT_UPSERTED);
        assertMerchantEvent(merchantEvent, merchant.getId(), MERCHANT_NAME, MerchantStatus.CLOSED);
        List<OutboxEvent> branchEvents = eventsOfType(MerchantEventType.BRANCH_UPSERTED);
        assertThat(branchIds(branchEvents)).containsExactlyInAnyOrder(open.getId(), temporarilyClosed.getId());
        assertThat(branchEvents).allSatisfy(event -> {
            assertThat(event.getAggregateType()).isEqualTo(MERCHANT_STREAM);
            assertThat(event.getAggregateId()).isEqualTo(merchant.getId());
            assertThat(event.getPayload().get("merchantId").asString()).isEqualTo(merchant.getId().toString());
            assertThat(event.getPayload().get("status").asString()).isEqualTo(BranchStatus.CLOSED.name());
        });
        assertThat(branchIds(branchEvents)).doesNotContain(alreadyClosed.getId());
    }

    // closeMerchantAsOwner

    @Test
    void closeMerchantAsOwner_whenOwnerClosesActiveMerchant_shouldCloseMerchantAndBranchesAndPublishEvents() {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.ACTIVE, OWNER_ID);
        Branch open = givenBranch(merchant, BranchStatus.OPEN);
        Branch temporarilyClosed = givenBranch(merchant, BranchStatus.TEMPORARILY_CLOSED);
        Branch alreadyClosed = givenBranch(merchant, BranchStatus.CLOSED);

        // Act
        MerchantResponse response = merchantService.closeMerchantAsOwner(merchant.getId(), OWNER_ID);

        // Assert
        assertThat(response.status()).isEqualTo(MerchantStatus.CLOSED);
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
        assertThat(branchEvents)
                .allSatisfy(event -> assertThat(event.getPayload().get("status").asString())
                        .isEqualTo(BranchStatus.CLOSED.name()));
    }

    @ParameterizedTest
    @MethodSource("ownerCloseStatusesWithExpectedMerchantEventCount")
    void closeMerchantAsOwner_whenMerchantCanBeClosed_shouldPersistClosedStatusAndPublishAccordingToStatus(
            MerchantStatus source, int expectedMerchantEventCount) {
        // Arrange
        Merchant merchant = givenMerchant(source, OWNER_ID);

        // Act
        MerchantResponse response = merchantService.closeMerchantAsOwner(merchant.getId(), OWNER_ID);

        // Assert
        assertThat(response.status()).isEqualTo(MerchantStatus.CLOSED);
        assertThat(merchantState(merchant.getId()).getStatus()).isEqualTo(MerchantStatus.CLOSED);
        assertThat(eventsOfType(MerchantEventType.MERCHANT_UPSERTED)).hasSize(expectedMerchantEventCount);
        if (expectedMerchantEventCount > 0) {
            OutboxEvent event = singleEvent(MerchantEventType.MERCHANT_UPSERTED);
            assertMerchantEvent(event, merchant.getId(), MERCHANT_NAME, MerchantStatus.CLOSED);
        }
    }

    @Test
    void closeMerchantAsOwner_whenMerchantNotFound_shouldThrowMerchantNotFoundException() {
        // Act & Assert
        assertThatThrownBy(() -> merchantService.closeMerchantAsOwner(UUID.randomUUID(), OWNER_ID))
                .isInstanceOf(MerchantNotFoundException.class);

        // Assert
        assertThat(events()).isEmpty();
    }

    @Test
    void closeMerchantAsOwner_whenCallerIsNotOwner_shouldThrowAccessDeniedAndLeaveMerchantUnchanged() {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.ACTIVE, OWNER_ID);
        Branch branch = givenBranch(merchant, BranchStatus.OPEN);

        // Act & Assert
        assertThatThrownBy(() -> merchantService.closeMerchantAsOwner(merchant.getId(), OTHER_USER_ID))
                .isInstanceOf(MerchantAccessDeniedException.class);

        // Assert
        assertThat(merchantState(merchant.getId()).getStatus()).isEqualTo(MerchantStatus.ACTIVE);
        assertThat(branchStatus(branch.getId())).isEqualTo(BranchStatus.OPEN);
        assertThat(events()).isEmpty();
    }

    @Test
    void closeMerchantAsOwner_whenMerchantAlreadyClosed_shouldReturnResponseWithoutNewEvents() {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.CLOSED, OWNER_ID);

        // Act
        MerchantResponse response = merchantService.closeMerchantAsOwner(merchant.getId(), OWNER_ID);

        // Assert
        assertThat(response.status()).isEqualTo(MerchantStatus.CLOSED);
        assertThat(merchantState(merchant.getId()).getStatus()).isEqualTo(MerchantStatus.CLOSED);
        assertThat(events()).isEmpty();
    }

    @Test
    void closeMerchantAsOwner_whenMerchantIsRejected_shouldThrowInvalidTransitionAndLeaveStateUnchanged() {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.REJECTED, OWNER_ID);

        // Act & Assert
        assertThatThrownBy(() -> merchantService.closeMerchantAsOwner(merchant.getId(), OWNER_ID))
                .isInstanceOf(InvalidMerchantStatusTransitionException.class);

        // Assert
        assertThat(merchantState(merchant.getId()).getStatus()).isEqualTo(MerchantStatus.REJECTED);
        assertThat(events()).isEmpty();
    }

    // Fixtures and helpers

    private Merchant givenMerchant(MerchantStatus status, UUID ownerId) {
        return givenMerchant(status, ownerId, MERCHANT_NAME);
    }

    private Merchant givenMerchant(MerchantStatus status, UUID ownerId, String name) {
        return Objects.requireNonNull(transactionTemplate.execute(tx -> {
            Merchant merchant = new Merchant();
            merchant.setName(name);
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

    private void givenStaff(Branch branch, UUID userId) {
        transactionTemplate.executeWithoutResult(tx -> {
            BranchStaff staff = new BranchStaff();
            staff.setBranch(branchRepository.findById(branch.getId()).orElseThrow());
            staff.setUserId(userId);
            branchStaffRepository.saveAndFlush(staff);
        });
    }

    private void setCreatedAt(UUID merchantId, Instant createdAt) {
        jdbcTemplate.update(
                "update merchant set created_at = ? where id = ?",
                Timestamp.from(createdAt),
                merchantId);
    }

    private Merchant merchantState(UUID merchantId) {
        return Objects.requireNonNull(transactionTemplate.execute(tx ->
                merchantRepository.findById(merchantId).orElseThrow()));
    }

    private BranchStatus branchStatus(UUID branchId) {
        return Objects.requireNonNull(transactionTemplate.execute(tx ->
                branchRepository.findById(branchId).orElseThrow().getStatus()));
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

    private CreateMerchantRequest createRequest() {
        return new CreateMerchantRequest(
                MERCHANT_NAME, MERCHANT_DESCRIPTION, MERCHANT_PHONE, MERCHANT_EMAIL);
    }

    private UpdateMerchantRequest updateRequest(String name) {
        return new UpdateMerchantRequest(
                name, "Updated description", "+998911111111", "updated@fudly.test");
    }

    private static Stream<Arguments> editableStatusesWithExpectedEventCount() {
        return Stream.of(
                Arguments.of(MerchantStatus.PENDING_VERIFICATION, 0),
                Arguments.of(MerchantStatus.ACTIVE, 1),
                Arguments.of(MerchantStatus.SUSPENDED, 1));
    }

    private static Stream<Arguments> allowedPublishingAdminTransitions() {
        return Stream.of(
                Arguments.of(MerchantStatus.PENDING_VERIFICATION, MerchantStatus.ACTIVE),
                Arguments.of(MerchantStatus.ACTIVE, MerchantStatus.SUSPENDED),
                Arguments.of(MerchantStatus.SUSPENDED, MerchantStatus.ACTIVE));
    }

    private static Stream<Arguments> invalidAdminTransitions() {
        return Stream.of(
                Arguments.of(MerchantStatus.PENDING_VERIFICATION, MerchantStatus.SUSPENDED),
                Arguments.of(MerchantStatus.ACTIVE, MerchantStatus.PENDING_VERIFICATION),
                Arguments.of(MerchantStatus.ACTIVE, MerchantStatus.REJECTED),
                Arguments.of(MerchantStatus.SUSPENDED, MerchantStatus.PENDING_VERIFICATION),
                Arguments.of(MerchantStatus.SUSPENDED, MerchantStatus.REJECTED),
                Arguments.of(MerchantStatus.REJECTED, MerchantStatus.ACTIVE),
                Arguments.of(MerchantStatus.REJECTED, MerchantStatus.SUSPENDED),
                Arguments.of(MerchantStatus.REJECTED, MerchantStatus.CLOSED),
                Arguments.of(MerchantStatus.CLOSED, MerchantStatus.ACTIVE),
                Arguments.of(MerchantStatus.CLOSED, MerchantStatus.SUSPENDED),
                Arguments.of(MerchantStatus.CLOSED, MerchantStatus.REJECTED));
    }

    private static Stream<Arguments> ownerCloseStatusesWithExpectedMerchantEventCount() {
        return Stream.of(
                Arguments.of(MerchantStatus.PENDING_VERIFICATION, 0),
                Arguments.of(MerchantStatus.SUSPENDED, 1));
    }
}
