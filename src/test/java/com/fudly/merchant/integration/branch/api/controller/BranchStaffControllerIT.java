package com.fudly.merchant.integration.branch.api.controller;

import com.fudly.merchant.branch.api.dto.BranchStaffResponse;
import com.fudly.merchant.branch.domain.model.Branch;
import com.fudly.merchant.branch.domain.model.BranchStaff;
import com.fudly.merchant.branch.domain.model.BranchStatus;
import com.fudly.merchant.branch.domain.repository.BranchRepository;
import com.fudly.merchant.branch.domain.repository.BranchStaffRepository;
import com.fudly.merchant.integration.IntegrationTestBase;
import com.fudly.merchant.merchant.domain.model.Merchant;
import com.fudly.merchant.merchant.domain.model.MerchantStatus;
import com.fudly.merchant.merchant.domain.repository.MerchantRepository;
import com.fudly.merchant.shared.outbox.OutboxEvent;
import com.fudly.merchant.shared.outbox.OutboxEventRepository;
import com.fudly.merchant.shared.security.KeycloakJwtConverter;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.ObjectMapper;

import java.net.URI;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

public class BranchStaffControllerIT extends IntegrationTestBase {
    private static final String API_BRANCHES = "/api/v1/branches";
    private static final String ROLE_CUSTOMER = "CUSTOMER";
    private static final String ROLE_STAFF = "MERCHANT_STAFF";
    private static final String ROLE_OWNER = "MERCHANT_OWNER";
    private static final String ROLE_ADMIN = "ADMIN";
    private static final String ROLE_UNKNOWN = "UNKNOWN_ROLE";
    private static final UUID OWNER_ID = UUID.randomUUID();
    private static final UUID OTHER_OWNER_ID = UUID.randomUUID();
    private static final UUID STAFF_ID = UUID.randomUUID();
    private static final UUID OTHER_STAFF_ID = UUID.randomUUID();
    private static final UUID OTHER_USER_ID = UUID.randomUUID();
    private static final String MERCHANT_NAME = "Test Merchant";
    private static final String MERCHANT_DESCRIPTION = "Merchant description";
    private static final String MERCHANT_PHONE = "+998900000000";
    private static final String MERCHANT_EMAIL = "merchant@fudly.test";
    private static final String BRANCH_ADDRESS = "Amir Temur 1";

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private ObjectMapper objectMapper;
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

    // Security

    @ParameterizedTest
    @MethodSource("protectedRequests")
    void requests_whenUnauthenticated_shouldReturnUnauthorized(String method, String pathTemplate) throws Exception {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.ACTIVE, OWNER_ID);
        Branch branch = givenBranch(merchant, BranchStatus.OPEN);
        MockHttpServletRequestBuilder requestBuilder = request(
                HttpMethod.valueOf(method), resolvePath(pathTemplate, branch.getId(), STAFF_ID));

        // Act & Assert
        mockMvc.perform(requestBuilder)
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.title").value("Unauthorized"))
                .andExpect(jsonPath("$.detail").value("Authentication required"));
    }

    @ParameterizedTest
    @MethodSource("forbiddenRequests")
    void endpoints_whenViewerHasForbiddenRole_shouldReturnForbidden(
            String method, String pathTemplate, String role) throws Exception {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.ACTIVE, OWNER_ID);
        Branch branch = givenBranch(merchant, BranchStatus.OPEN);
        givenStaff(branch, STAFF_ID);
        RequestPostProcessor token = tokenFor(role);
        MockHttpServletRequestBuilder requestBuilder = request(
                HttpMethod.valueOf(method), resolvePath(pathTemplate, branch.getId(), STAFF_ID))
                .with(token);

        // Act & Assert
        mockMvc.perform(requestBuilder)
                .andExpect(status().isForbidden())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(403))
                .andExpect(jsonPath("$.title").value("Forbidden"))
                .andExpect(jsonPath("$.detail").value("Access denied"));
    }

    @ParameterizedTest
    @ValueSource(strings = {ROLE_CUSTOMER, ROLE_STAFF, ROLE_ADMIN, ROLE_UNKNOWN})
    void getStaff_whenViewerHasForbiddenRole_shouldReturnForbidden(String role) throws Exception {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.ACTIVE, OWNER_ID);
        Branch branch = givenBranch(merchant, BranchStatus.OPEN);

        // Act & Assert
        mockMvc.perform(get(staffPath(branch.getId()))
                        .with(authenticatedAs(OTHER_USER_ID, role)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.detail").value("Access denied"));
    }

    @Test
    void getStaff_whenViewerHasNoRoles_shouldReturnForbidden() throws Exception {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.ACTIVE, OWNER_ID);
        Branch branch = givenBranch(merchant, BranchStatus.OPEN);

        // Act & Assert
        mockMvc.perform(get(staffPath(branch.getId()))
                        .with(authenticatedAs(OTHER_USER_ID)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.detail").value("Access denied"));
    }

    // getStaff

    @Test
    void getStaff_whenOwnerRequestsStaff_shouldReturnMappedStaffOrderedByCreatedAtAsc() throws Exception {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.ACTIVE, OWNER_ID);
        Branch branch = givenBranch(merchant, BranchStatus.OPEN);
        BranchStaff later = givenStaff(branch, STAFF_ID);
        BranchStaff earlier = givenStaff(branch, OTHER_STAFF_ID);
        Branch otherBranch = givenBranch(merchant, BranchStatus.OPEN);
        givenStaff(otherBranch, OTHER_USER_ID);
        setStaffCreatedAt(later.getId(), Instant.parse("2026-01-02T10:00:00Z"));
        setStaffCreatedAt(earlier.getId(), Instant.parse("2026-01-01T10:00:00Z"));

        // Act & Assert
        mockMvc.perform(get(staffPath(branch.getId()))
                        .with(authenticatedAs(OWNER_ID, ROLE_OWNER)))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$", hasSize(2)))
                .andExpect(jsonPath("$[0].id").value(earlier.getId().toString()))
                .andExpect(jsonPath("$[0].branchId").value(branch.getId().toString()))
                .andExpect(jsonPath("$[0].userId").value(OTHER_STAFF_ID.toString()))
                .andExpect(jsonPath("$[0].createdAt").isNotEmpty())
                .andExpect(jsonPath("$[1].id").value(later.getId().toString()))
                .andExpect(jsonPath("$[1].branchId").value(branch.getId().toString()))
                .andExpect(jsonPath("$[1].userId").value(STAFF_ID.toString()))
                .andExpect(jsonPath("$[1].createdAt").isNotEmpty());
        assertThat(outboxEvents()).isEmpty();
    }

    @Test
    void getStaff_whenBranchHasNoStaff_shouldReturnEmptyList() throws Exception {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.ACTIVE, OWNER_ID);
        Branch branch = givenBranch(merchant, BranchStatus.OPEN);

        // Act & Assert
        mockMvc.perform(get(staffPath(branch.getId()))
                        .with(authenticatedAs(OWNER_ID, ROLE_OWNER)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(0)));
        assertThat(outboxEvents()).isEmpty();
    }

    @ParameterizedTest
    @EnumSource(value = MerchantStatus.class, names = {
            "PENDING_VERIFICATION", "SUSPENDED", "REJECTED", "CLOSED"})
    void getStaff_whenMerchantNotActiveAndBranchClosed_shouldStillReturnStaff(MerchantStatus status)
            throws Exception {
        // Arrange
        Merchant merchant = givenMerchant(status, OWNER_ID);
        Branch branch = givenBranch(merchant, BranchStatus.CLOSED);
        givenStaff(branch, STAFF_ID);

        // Act & Assert
        mockMvc.perform(get(staffPath(branch.getId()))
                        .with(authenticatedAs(OWNER_ID, ROLE_OWNER)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].userId").value(STAFF_ID.toString()));
    }

    @Test
    void getStaff_whenBranchNotFound_shouldReturnNotFound() throws Exception {
        // Arrange
        UUID branchId = UUID.randomUUID();

        // Act & Assert
        mockMvc.perform(get(staffPath(branchId))
                        .with(authenticatedAs(OWNER_ID, ROLE_OWNER)))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.detail").value("Branch not found " + branchId));
    }

    @Test
    void getStaff_whenCallerIsNotOwner_shouldReturnForbidden() throws Exception {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.ACTIVE, OWNER_ID);
        Branch branch = givenBranch(merchant, BranchStatus.OPEN);
        givenStaff(branch, STAFF_ID);

        // Act & Assert
        mockMvc.perform(get(staffPath(branch.getId()))
                        .with(authenticatedAs(OTHER_OWNER_ID, ROLE_OWNER)))
                .andExpect(status().isForbidden())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.detail").value("Access to branch denied " + branch.getId()));
    }

    @Test
    void getStaff_whenBranchIdIsInvalid_shouldReturnBadRequest() throws Exception {
        // Act & Assert
        mockMvc.perform(get(API_BRANCHES + "/not-a-uuid/staff")
                        .with(authenticatedAs(OWNER_ID, ROLE_OWNER)))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));
    }

    // addStaff

    @Test
    void addStaff_whenOwnerAddsStaffToActiveBranch_shouldReturnCreatedWithLocation() throws Exception {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.ACTIVE, OWNER_ID);
        Branch branch = givenBranch(merchant, BranchStatus.OPEN);
        long initialVersion = branch.getVersion();

        // Act
        MvcResult result = mockMvc.perform(post(staffPath(branch.getId()) + "/" + STAFF_ID)
                        .with(authenticatedAs(OWNER_ID, ROLE_OWNER)))
                .andExpect(status().isCreated())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.id").isNotEmpty())
                .andExpect(jsonPath("$.branchId").value(branch.getId().toString()))
                .andExpect(jsonPath("$.userId").value(STAFF_ID.toString()))
                .andExpect(jsonPath("$.createdAt").isNotEmpty())
                .andReturn();

        // Assert
        BranchStaffResponse response = objectMapper.readValue(
                result.getResponse().getContentAsString(), BranchStaffResponse.class);
        String location = result.getResponse().getHeader(HttpHeaders.LOCATION);
        assertThat(location).isNotNull();
        assertThat(URI.create(location).getPath())
                .isEqualTo(staffPath(branch.getId()) + "/" + STAFF_ID);

        BranchStaff stored = staffState(response.id());
        assertThat(stored.getUserId()).isEqualTo(STAFF_ID);
        assertThat(stored.getCreatedAt()).isEqualTo(response.createdAt());
        assertThat(branchStaffRepository.findByBranchIdAndUserId(branch.getId(), STAFF_ID)).isPresent();
        assertThat(staffCount()).isEqualTo(1);
        assertThat(branchState(branch.getId()).getVersion()).isEqualTo(initialVersion);
        assertThat(outboxEvents()).isEmpty();
    }

    @Test
    void addStaff_whenBranchIsTemporarilyClosed_shouldReturnCreated() throws Exception {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.ACTIVE, OWNER_ID);
        Branch branch = givenBranch(merchant, BranchStatus.TEMPORARILY_CLOSED);

        // Act & Assert
        mockMvc.perform(post(staffPath(branch.getId()) + "/" + STAFF_ID)
                        .with(authenticatedAs(OWNER_ID, ROLE_OWNER)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.branchId").value(branch.getId().toString()))
                .andExpect(jsonPath("$.userId").value(STAFF_ID.toString()));
        assertThat(staffCount()).isEqualTo(1);
    }

    @Test
    void addStaff_whenSameUserAddedToAnotherBranch_shouldReturnCreated() throws Exception {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.ACTIVE, OWNER_ID);
        Branch firstBranch = givenBranch(merchant, BranchStatus.OPEN);
        Branch secondBranch = givenBranch(merchant, BranchStatus.OPEN);
        givenStaff(firstBranch, STAFF_ID);

        // Act & Assert
        mockMvc.perform(post(staffPath(secondBranch.getId()) + "/" + STAFF_ID)
                        .with(authenticatedAs(OWNER_ID, ROLE_OWNER)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.branchId").value(secondBranch.getId().toString()));
        assertThat(staffCount()).isEqualTo(2);
    }

    @Test
    void addStaff_whenBranchNotFound_shouldReturnNotFound() throws Exception {
        // Arrange
        UUID branchId = UUID.randomUUID();

        // Act & Assert
        mockMvc.perform(post(staffPath(branchId) + "/" + STAFF_ID)
                        .with(authenticatedAs(OWNER_ID, ROLE_OWNER)))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.detail").value("Branch not found " + branchId));
        assertThat(staffCount()).isZero();
    }

    @Test
    void addStaff_whenCallerIsNotOwner_shouldReturnForbidden() throws Exception {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.ACTIVE, OWNER_ID);
        Branch branch = givenBranch(merchant, BranchStatus.OPEN);

        // Act & Assert
        mockMvc.perform(post(staffPath(branch.getId()) + "/" + STAFF_ID)
                        .with(authenticatedAs(OTHER_OWNER_ID, ROLE_OWNER)))
                .andExpect(status().isForbidden())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.detail").value("Access to branch denied " + branch.getId()));
        assertThat(staffCount()).isZero();
    }

    @ParameterizedTest
    @EnumSource(value = MerchantStatus.class, names = {
            "PENDING_VERIFICATION", "SUSPENDED", "REJECTED", "CLOSED"})
    void addStaff_whenMerchantNotActive_shouldReturnConflict(MerchantStatus status) throws Exception {
        // Arrange
        Merchant merchant = givenMerchant(status, OWNER_ID);
        Branch branch = givenBranch(merchant, BranchStatus.OPEN);

        // Act & Assert
        mockMvc.perform(post(staffPath(branch.getId()) + "/" + STAFF_ID)
                        .with(authenticatedAs(OWNER_ID, ROLE_OWNER)))
                .andExpect(status().isConflict())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.detail").value(
                        "Merchant is not active in status %s: %s".formatted(status, merchant.getId())));
        assertThat(staffCount()).isZero();
        assertThat(outboxEvents()).isEmpty();
    }

    @Test
    void addStaff_whenBranchIsClosed_shouldReturnConflict() throws Exception {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.ACTIVE, OWNER_ID);
        Branch branch = givenBranch(merchant, BranchStatus.CLOSED);

        // Act & Assert
        mockMvc.perform(post(staffPath(branch.getId()) + "/" + STAFF_ID)
                        .with(authenticatedAs(OWNER_ID, ROLE_OWNER)))
                .andExpect(status().isConflict())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.detail").value(
                        "Branch cannot be edited in status CLOSED: " + branch.getId()));
        assertThat(staffCount()).isZero();
    }

    @Test
    void addStaff_whenStaffAlreadyAssigned_shouldReturnConflict() throws Exception {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.ACTIVE, OWNER_ID);
        Branch branch = givenBranch(merchant, BranchStatus.OPEN);
        givenStaff(branch, STAFF_ID);

        // Act & Assert
        mockMvc.perform(post(staffPath(branch.getId()) + "/" + STAFF_ID)
                        .with(authenticatedAs(OWNER_ID, ROLE_OWNER)))
                .andExpect(status().isConflict())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.detail").value(
                        "Staff %s already works in branch %s".formatted(STAFF_ID, branch.getId())));
        assertThat(staffCount()).isEqualTo(1);
        assertThat(outboxEvents()).isEmpty();
    }

    @Test
    void addStaff_whenBranchIdIsInvalid_shouldReturnBadRequest() throws Exception {
        // Act & Assert
        mockMvc.perform(post(API_BRANCHES + "/not-a-uuid/staff/" + STAFF_ID)
                        .with(authenticatedAs(OWNER_ID, ROLE_OWNER)))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));
    }

    @Test
    void addStaff_whenUserIdIsInvalid_shouldReturnBadRequest() throws Exception {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.ACTIVE, OWNER_ID);
        Branch branch = givenBranch(merchant, BranchStatus.OPEN);

        // Act & Assert
        mockMvc.perform(post(staffPath(branch.getId()) + "/not-a-uuid")
                        .with(authenticatedAs(OWNER_ID, ROLE_OWNER)))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));
        assertThat(staffCount()).isZero();
    }

    // removeStaff

    @Test
    void removeStaff_whenOwnerRemovesAssignedStaff_shouldReturnNoContentAndDeleteOnlyAssignment()
            throws Exception {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.ACTIVE, OWNER_ID);
        Branch branch = givenBranch(merchant, BranchStatus.OPEN);
        BranchStaff toRemove = givenStaff(branch, STAFF_ID);
        BranchStaff remaining = givenStaff(branch, OTHER_STAFF_ID);

        // Act & Assert
        mockMvc.perform(delete(staffPath(branch.getId()) + "/" + STAFF_ID)
                        .with(authenticatedAs(OWNER_ID, ROLE_OWNER)))
                .andExpect(status().isNoContent())
                .andExpect(content().string(""));
        assertThat(branchStaffRepository.findById(toRemove.getId())).isEmpty();
        assertThat(branchStaffRepository.findById(remaining.getId())).isPresent();
        assertThat(branchRepository.findById(branch.getId())).isPresent();
        assertThat(staffCount()).isEqualTo(1);
        assertThat(outboxEvents()).isEmpty();
    }

    @Test
    void removeStaff_whenMerchantSuspendedAndBranchClosed_shouldStillRemoveStaff() throws Exception {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.SUSPENDED, OWNER_ID);
        Branch branch = givenBranch(merchant, BranchStatus.CLOSED);
        givenStaff(branch, STAFF_ID);

        // Act & Assert
        mockMvc.perform(delete(staffPath(branch.getId()) + "/" + STAFF_ID)
                        .with(authenticatedAs(OWNER_ID, ROLE_OWNER)))
                .andExpect(status().isNoContent());
        assertThat(staffCount()).isZero();
        assertThat(branchRepository.findById(branch.getId())).isPresent();
        assertThat(outboxEvents()).isEmpty();
    }

    @Test
    void removeStaff_whenStaffRemovedTwice_shouldReturnNotFoundOnSecondCall() throws Exception {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.ACTIVE, OWNER_ID);
        Branch branch = givenBranch(merchant, BranchStatus.OPEN);
        givenStaff(branch, STAFF_ID);
        mockMvc.perform(delete(staffPath(branch.getId()) + "/" + STAFF_ID)
                        .with(authenticatedAs(OWNER_ID, ROLE_OWNER)))
                .andExpect(status().isNoContent());

        // Act & Assert
        mockMvc.perform(delete(staffPath(branch.getId()) + "/" + STAFF_ID)
                        .with(authenticatedAs(OWNER_ID, ROLE_OWNER)))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.detail").value(
                        "Staff %s not found in branch %s".formatted(STAFF_ID, branch.getId())));
        assertThat(staffCount()).isZero();
    }

    @Test
    void removeStaff_whenBranchNotFound_shouldReturnNotFound() throws Exception {
        // Arrange
        UUID branchId = UUID.randomUUID();

        // Act & Assert
        mockMvc.perform(delete(staffPath(branchId) + "/" + STAFF_ID)
                        .with(authenticatedAs(OWNER_ID, ROLE_OWNER)))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.detail").value("Branch not found " + branchId));
    }

    @Test
    void removeStaff_whenStaffNotFound_shouldReturnNotFound() throws Exception {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.ACTIVE, OWNER_ID);
        Branch branch = givenBranch(merchant, BranchStatus.OPEN);
        givenStaff(branch, OTHER_STAFF_ID);

        // Act & Assert
        mockMvc.perform(delete(staffPath(branch.getId()) + "/" + STAFF_ID)
                        .with(authenticatedAs(OWNER_ID, ROLE_OWNER)))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.detail").value(
                        "Staff %s not found in branch %s".formatted(STAFF_ID, branch.getId())));
        assertThat(staffCount()).isEqualTo(1);
    }

    @Test
    void removeStaff_whenCallerIsNotOwner_shouldReturnForbidden() throws Exception {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.ACTIVE, OWNER_ID);
        Branch branch = givenBranch(merchant, BranchStatus.OPEN);
        givenStaff(branch, STAFF_ID);

        // Act & Assert
        mockMvc.perform(delete(staffPath(branch.getId()) + "/" + STAFF_ID)
                        .with(authenticatedAs(OTHER_OWNER_ID, ROLE_OWNER)))
                .andExpect(status().isForbidden())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.detail").value("Access to branch denied " + branch.getId()));
        assertThat(staffCount()).isEqualTo(1);
        assertThat(outboxEvents()).isEmpty();
    }

    @Test
    void removeStaff_whenBranchIdIsInvalid_shouldReturnBadRequest() throws Exception {
        // Act & Assert
        mockMvc.perform(delete(API_BRANCHES + "/not-a-uuid/staff/" + STAFF_ID)
                        .with(authenticatedAs(OWNER_ID, ROLE_OWNER)))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));
    }

    @Test
    void removeStaff_whenUserIdIsInvalid_shouldReturnBadRequest() throws Exception {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.ACTIVE, OWNER_ID);
        Branch branch = givenBranch(merchant, BranchStatus.OPEN);

        // Act & Assert
        mockMvc.perform(delete(staffPath(branch.getId()) + "/not-a-uuid")
                        .with(authenticatedAs(OWNER_ID, ROLE_OWNER)))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));
    }

    // Fixtures and helpers

    private RequestPostProcessor authenticatedAs(UUID userId, String... roles) {
        return jwt()
                .jwt(builder -> builder
                        .subject(userId.toString())
                        .claim("realm_access", Map.of("roles", List.of(roles))))
                .authorities(new KeycloakJwtConverter());
    }

    private static RequestPostProcessor tokenFor(String role) {
        return jwt()
                .jwt(builder -> builder
                        .subject(OTHER_USER_ID.toString())
                        .claim("realm_access", Map.of("roles", role == null ? List.of() : List.of(role))))
                .authorities(new KeycloakJwtConverter());
    }

    private static String staffPath(UUID branchId) {
        return API_BRANCHES + "/" + branchId + "/staff";
    }

    private static String resolvePath(String pathTemplate, UUID branchId, UUID userId) {
        return pathTemplate
                .replace("{branchId}", branchId.toString())
                .replace("{userId}", userId.toString());
    }

    private static Stream<Arguments> protectedRequests() {
        return Stream.of(
                Arguments.of("GET", API_BRANCHES + "/{branchId}/staff"),
                Arguments.of("POST", API_BRANCHES + "/{branchId}/staff/{userId}"),
                Arguments.of("DELETE", API_BRANCHES + "/{branchId}/staff/{userId}"));
    }

    private static Stream<Arguments> forbiddenRequests() {
        List<RequestSpec> requests = List.of(
                new RequestSpec("GET", API_BRANCHES + "/{branchId}/staff"),
                new RequestSpec("POST", API_BRANCHES + "/{branchId}/staff/{userId}"),
                new RequestSpec("DELETE", API_BRANCHES + "/{branchId}/staff/{userId}"));
        List<String> forbiddenRoles = Arrays.asList(
                ROLE_CUSTOMER, ROLE_STAFF, ROLE_ADMIN, ROLE_UNKNOWN, null);
        return requests.stream()
                .flatMap(spec -> forbiddenRoles.stream()
                        .map(role -> Arguments.of(spec.method(), spec.path(), role)));
    }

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

    private BranchStaff givenStaff(Branch branch, UUID userId) {
        return Objects.requireNonNull(transactionTemplate.execute(tx -> {
            BranchStaff staff = new BranchStaff();
            staff.setBranch(branchRepository.findById(branch.getId()).orElseThrow());
            staff.setUserId(userId);
            return branchStaffRepository.saveAndFlush(staff);
        }));
    }

    private void setStaffCreatedAt(UUID staffId, Instant createdAt) {
        jdbcTemplate.update(
                "update branch_staff set created_at = ? where id = ?",
                Timestamp.from(createdAt),
                staffId);
    }

    private Branch branchState(UUID branchId) {
        return Objects.requireNonNull(transactionTemplate.execute(tx ->
                branchRepository.findById(branchId).orElseThrow()));
    }

    private BranchStaff staffState(UUID staffId) {
        return Objects.requireNonNull(transactionTemplate.execute(tx ->
                branchStaffRepository.findById(staffId).orElseThrow()));
    }

    private long staffCount() {
        return Objects.requireNonNull(transactionTemplate.execute(tx ->
                branchStaffRepository.count()));
    }

    private List<OutboxEvent> outboxEvents() {
        return Objects.requireNonNull(transactionTemplate.execute(tx -> outboxEventRepository.findAll()));
    }

    private void cleanDatabase() {
        transactionTemplate.executeWithoutResult(tx -> {
            outboxEventRepository.deleteAll();
            branchStaffRepository.deleteAll();
            branchRepository.deleteAll();
            merchantRepository.deleteAll();
        });
    }

    private record RequestSpec(String method, String path) {
    }
}
