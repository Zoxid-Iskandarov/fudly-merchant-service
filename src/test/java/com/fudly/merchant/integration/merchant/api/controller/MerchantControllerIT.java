package com.fudly.merchant.integration.merchant.api.controller;

import com.fudly.merchant.branch.domain.model.Branch;
import com.fudly.merchant.branch.domain.model.BranchStaff;
import com.fudly.merchant.branch.domain.model.BranchStatus;
import com.fudly.merchant.branch.domain.repository.BranchRepository;
import com.fudly.merchant.branch.domain.repository.BranchStaffRepository;
import com.fudly.merchant.integration.IntegrationTestBase;
import com.fudly.merchant.merchant.api.dto.CreateMerchantRequest;
import com.fudly.merchant.merchant.api.dto.MerchantResponse;
import com.fudly.merchant.merchant.api.dto.UpdateMerchantRequest;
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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

public class MerchantControllerIT extends IntegrationTestBase {
    private static final String API_MERCHANTS = "/api/v1/merchants";
    private static final String ROLE_CUSTOMER = "CUSTOMER";
    private static final String ROLE_STAFF = "MERCHANT_STAFF";
    private static final String ROLE_OWNER = "MERCHANT_OWNER";
    private static final String ROLE_ADMIN = "ADMIN";
    private static final String ROLE_UNKNOWN = "UNKNOWN_ROLE";
    private static final UUID OWNER_ID = UUID.randomUUID();
    private static final UUID OTHER_OWNER_ID = UUID.randomUUID();
    private static final UUID STAFF_ID = UUID.randomUUID();
    private static final UUID OTHER_USER_ID = UUID.randomUUID();
    private static final String MERCHANT_NAME = "Test Merchant";
    private static final String MERCHANT_DESCRIPTION = "Merchant description";
    private static final String MERCHANT_PHONE = "+998900000000";
    private static final String MERCHANT_EMAIL = "merchant@fudly.test";
    private static final String BRANCH_ADDRESS = "Amir Temur 1";
    private static final String CREATE_REQUEST_BODY = """
            {
              "name": "Test Merchant",
              "description": "Merchant description",
              "phone": "+998900000000",
              "email": "merchant@fudly.test"
            }
            """;
    private static final String UPDATE_REQUEST_BODY = """
            {
              "name": "Updated Merchant",
              "description": "Updated description",
              "phone": "+998911111111",
              "email": "updated@fudly.test"
            }
            """;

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
    void requests_whenUnauthenticated_shouldReturnUnauthorized(
            String method,
            String pathTemplate,
            String body) throws Exception {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.ACTIVE, OWNER_ID);
        MockHttpServletRequestBuilder requestBuilder = buildRequest(
                method, resolvePath(pathTemplate, merchant.getId()), body);

        // Act & Assert
        mockMvc.perform(requestBuilder)
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.title").value("Unauthorized"))
                .andExpect(jsonPath("$.detail").value("Authentication required"));
    }

    @ParameterizedTest
    @MethodSource("forbiddenOwnerOnlyRequests")
    void ownerOnlyEndpoints_whenViewerHasForbiddenRole_shouldReturnForbidden(
            String method,
            String pathTemplate,
            String body,
            String role) throws Exception {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.ACTIVE, OWNER_ID);
        RequestPostProcessor token = role == null
                ? authenticatedAs(OTHER_USER_ID)
                : authenticatedAs(OTHER_USER_ID, role);
        MockHttpServletRequestBuilder requestBuilder = buildRequest(method, resolvePath(pathTemplate, merchant.getId()), body)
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
    @ValueSource(strings = {ROLE_CUSTOMER, ROLE_STAFF, ROLE_OWNER, ROLE_ADMIN})
    void getMerchantById_whenViewerHasAllowedRole_shouldReturnActiveMerchant(String role) throws Exception {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.ACTIVE, OWNER_ID);

        // Act & Assert
        mockMvc.perform(get(API_MERCHANTS + "/" + merchant.getId())
                        .with(authenticatedAs(OTHER_USER_ID, role)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(merchant.getId().toString()));
    }

    @Test
    void getMerchantById_whenViewerHasUnknownRole_shouldReturnForbidden() throws Exception {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.ACTIVE, OWNER_ID);

        // Act & Assert
        mockMvc.perform(get(API_MERCHANTS + "/" + merchant.getId())
                        .with(authenticatedAs(OTHER_USER_ID, ROLE_UNKNOWN)))
                .andExpect(status().isForbidden())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(403))
                .andExpect(jsonPath("$.detail").value("Access denied"));
    }

    @Test
    void getMerchantById_whenViewerHasNoRoles_shouldReturnForbidden() throws Exception {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.ACTIVE, OWNER_ID);

        // Act & Assert
        mockMvc.perform(get(API_MERCHANTS + "/" + merchant.getId())
                        .with(authenticatedAs(OTHER_USER_ID)))
                .andExpect(status().isForbidden())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(403))
                .andExpect(jsonPath("$.detail").value("Access denied"));
    }

    // createMerchant

    @Test
    void createMerchant_whenRequestIsValidAndViewerIsOwner_shouldReturnCreatedMerchant() throws Exception {
        // Arrange
        CreateMerchantRequest request = createRequest();

        // Act
        MvcResult result = mockMvc.perform(post(API_MERCHANTS)
                        .with(authenticatedAs(OWNER_ID, ROLE_OWNER))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isCreated())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.id").isNotEmpty())
                .andExpect(jsonPath("$.name").value(MERCHANT_NAME))
                .andExpect(jsonPath("$.description").value(MERCHANT_DESCRIPTION))
                .andExpect(jsonPath("$.phone").value(MERCHANT_PHONE))
                .andExpect(jsonPath("$.email").value(MERCHANT_EMAIL))
                .andExpect(jsonPath("$.status").value(MerchantStatus.PENDING_VERIFICATION.name()))
                .andReturn();

        // Assert
        MerchantResponse response = objectMapper.readValue(
                result.getResponse().getContentAsString(), MerchantResponse.class);
        String location = result.getResponse().getHeader(HttpHeaders.LOCATION);
        assertThat(location).isNotNull();
        assertThat(URI.create(location).getPath()).isEqualTo(API_MERCHANTS + "/" + response.id());

        Merchant stored = merchantState(response.id());
        assertThat(stored.getName()).isEqualTo(MERCHANT_NAME);
        assertThat(stored.getDescription()).isEqualTo(MERCHANT_DESCRIPTION);
        assertThat(stored.getPhone()).isEqualTo(MERCHANT_PHONE);
        assertThat(stored.getEmail()).isEqualTo(MERCHANT_EMAIL);
        assertThat(stored.getOwnerId()).isEqualTo(OWNER_ID);
        assertThat(stored.getStatus()).isEqualTo(MerchantStatus.PENDING_VERIFICATION);
        assertThat(outboxEvents()).isEmpty();
    }

    @Test
    void createMerchant_whenDescriptionIsNull_shouldCreateMerchant() throws Exception {
        // Arrange
        CreateMerchantRequest request = new CreateMerchantRequest(
                MERCHANT_NAME, null, MERCHANT_PHONE, MERCHANT_EMAIL);

        // Act
        MvcResult result = mockMvc.perform(post(API_MERCHANTS)
                        .with(authenticatedAs(OWNER_ID, ROLE_OWNER))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isCreated())
                .andReturn();

        // Assert
        MerchantResponse response = objectMapper.readValue(
                result.getResponse().getContentAsString(), MerchantResponse.class);
        assertThat(response.description()).isNull();
        assertThat(merchantState(response.id()).getDescription()).isNull();
    }

    @Test
    void createMerchant_whenRequiredFieldsAreMissing_shouldReturnBadRequest() throws Exception {
        // Act & Assert
        mockMvc.perform(post(API_MERCHANTS)
                        .with(authenticatedAs(OWNER_ID, ROLE_OWNER))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.title").value("Bad Request"))
                .andExpect(jsonPath("$.detail").value("Validation failed"))
                .andExpect(jsonPath("$.errors.name").exists())
                .andExpect(jsonPath("$.errors.phone").exists())
                .andExpect(jsonPath("$.errors.email").exists());

        assertThat(merchants()).isEmpty();
    }

    @ParameterizedTest
    @MethodSource("invalidCreateRequests")
    void createMerchant_whenRequestHasInvalidField_shouldReturnBadRequest(
            String body,
            String invalidField) throws Exception {
        // Act & Assert
        mockMvc.perform(post(API_MERCHANTS)
                        .with(authenticatedAs(OWNER_ID, ROLE_OWNER))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.detail").value("Validation failed"))
                .andExpect(jsonPath("$.errors." + invalidField).exists());

        assertThat(merchants()).isEmpty();
    }

    @Test
    void createMerchant_whenRequestBodyIsMalformed_shouldReturnBadRequest() throws Exception {
        // Act & Assert
        mockMvc.perform(post(API_MERCHANTS)
                        .with(authenticatedAs(OWNER_ID, ROLE_OWNER))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(400));
    }

    // getMyMerchants

    @Test
    void getMyMerchants_whenOwnerHasMerchants_shouldReturnOnlyOwnMerchantsOrderedByCreatedAtDesc() throws Exception {
        // Arrange
        Merchant oldest = givenMerchant(MerchantStatus.PENDING_VERIFICATION, OWNER_ID, "Oldest");
        Merchant middle = givenMerchant(MerchantStatus.ACTIVE, OWNER_ID, "Middle");
        Merchant newest = givenMerchant(MerchantStatus.CLOSED, OWNER_ID, "Newest");
        givenMerchant(MerchantStatus.ACTIVE, OTHER_OWNER_ID, "Foreign");
        setCreatedAt(oldest.getId(), Instant.parse("2026-01-01T10:00:00Z"));
        setCreatedAt(middle.getId(), Instant.parse("2026-01-02T10:00:00Z"));
        setCreatedAt(newest.getId(), Instant.parse("2026-01-03T10:00:00Z"));

        // Act & Assert
        mockMvc.perform(get(API_MERCHANTS + "/mine")
                        .with(authenticatedAs(OWNER_ID, ROLE_OWNER)))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$", hasSize(3)))
                .andExpect(jsonPath("$[0].id").value(newest.getId().toString()))
                .andExpect(jsonPath("$[0].name").value("Newest"))
                .andExpect(jsonPath("$[0].status").value(MerchantStatus.CLOSED.name()))
                .andExpect(jsonPath("$[1].id").value(middle.getId().toString()))
                .andExpect(jsonPath("$[1].name").value("Middle"))
                .andExpect(jsonPath("$[1].status").value(MerchantStatus.ACTIVE.name()))
                .andExpect(jsonPath("$[2].id").value(oldest.getId().toString()))
                .andExpect(jsonPath("$[2].name").value("Oldest"))
                .andExpect(jsonPath("$[2].status").value(MerchantStatus.PENDING_VERIFICATION.name()));
    }

    @Test
    void getMyMerchants_whenOwnerHasNoMerchants_shouldReturnEmptyList() throws Exception {
        // Arrange
        givenMerchant(MerchantStatus.ACTIVE, OTHER_OWNER_ID);

        // Act & Assert
        mockMvc.perform(get(API_MERCHANTS + "/mine")
                        .with(authenticatedAs(OWNER_ID, ROLE_OWNER)))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$", hasSize(0)));
    }

    // getMerchantById

    @ParameterizedTest
    @EnumSource(value = MerchantStatus.class, names = {"ACTIVE", "CLOSED"})
    void getMerchantById_whenMerchantIsPubliclyVisible_shouldReturnMerchant(MerchantStatus status) throws Exception {
        // Arrange
        Merchant merchant = givenMerchant(status, OWNER_ID);

        // Act & Assert
        mockMvc.perform(get(API_MERCHANTS + "/" + merchant.getId())
                        .with(authenticatedAs(OTHER_USER_ID, ROLE_CUSTOMER)))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.id").value(merchant.getId().toString()))
                .andExpect(jsonPath("$.name").value(MERCHANT_NAME))
                .andExpect(jsonPath("$.description").value(MERCHANT_DESCRIPTION))
                .andExpect(jsonPath("$.phone").value(MERCHANT_PHONE))
                .andExpect(jsonPath("$.email").value(MERCHANT_EMAIL))
                .andExpect(jsonPath("$.status").value(status.name()));
    }

    @ParameterizedTest
    @EnumSource(value = MerchantStatus.class, names = {"PENDING_VERIFICATION", "SUSPENDED", "REJECTED"})
    void getMerchantById_whenMerchantIsHiddenAndViewerIsCustomer_shouldReturnNotFound(MerchantStatus status)
            throws Exception {
        // Arrange
        Merchant merchant = givenMerchant(status, OWNER_ID);

        // Act & Assert
        mockMvc.perform(get(API_MERCHANTS + "/" + merchant.getId())
                        .with(authenticatedAs(OTHER_USER_ID, ROLE_CUSTOMER)))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.title").value("Not Found"))
                .andExpect(jsonPath("$.detail").value("Merchant not found " + merchant.getId()));
    }

    @ParameterizedTest
    @EnumSource(value = MerchantStatus.class, names = {"PENDING_VERIFICATION", "SUSPENDED", "REJECTED"})
    void getMerchantById_whenViewerIsOwnerOfHiddenMerchant_shouldReturnMerchant(MerchantStatus status)
            throws Exception {
        // Arrange
        Merchant merchant = givenMerchant(status, OWNER_ID);

        // Act & Assert
        mockMvc.perform(get(API_MERCHANTS + "/" + merchant.getId())
                        .with(authenticatedAs(OWNER_ID, ROLE_OWNER)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(merchant.getId().toString()))
                .andExpect(jsonPath("$.status").value(status.name()));
    }

    @Test
    void getMerchantById_whenViewerIsOwnerRoleButNotOwner_shouldReturnNotFound() throws Exception {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.SUSPENDED, OWNER_ID);

        // Act & Assert
        mockMvc.perform(get(API_MERCHANTS + "/" + merchant.getId())
                        .with(authenticatedAs(OTHER_OWNER_ID, ROLE_OWNER)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.detail").value("Merchant not found " + merchant.getId()));
    }

    @Test
    void getMerchantById_whenViewerIsAssignedStaffOfHiddenMerchant_shouldReturnMerchant() throws Exception {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.SUSPENDED, OWNER_ID);
        Branch branch = givenBranch(merchant, BranchStatus.OPEN);
        givenStaff(branch, STAFF_ID);

        // Act & Assert
        mockMvc.perform(get(API_MERCHANTS + "/" + merchant.getId())
                        .with(authenticatedAs(STAFF_ID, ROLE_STAFF)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(merchant.getId().toString()))
                .andExpect(jsonPath("$.status").value(MerchantStatus.SUSPENDED.name()));
    }

    @Test
    void getMerchantById_whenViewerIsStaffOfAnotherMerchant_shouldReturnNotFound() throws Exception {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.SUSPENDED, OWNER_ID);
        Merchant otherMerchant = givenMerchant(MerchantStatus.ACTIVE, OTHER_OWNER_ID);
        Branch otherBranch = givenBranch(otherMerchant, BranchStatus.OPEN);
        givenStaff(otherBranch, STAFF_ID);

        // Act & Assert
        mockMvc.perform(get(API_MERCHANTS + "/" + merchant.getId())
                        .with(authenticatedAs(STAFF_ID, ROLE_STAFF)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.detail").value("Merchant not found " + merchant.getId()));
    }

    @ParameterizedTest
    @EnumSource(value = MerchantStatus.class, names = {"PENDING_VERIFICATION", "SUSPENDED", "REJECTED"})
    void getMerchantById_whenViewerIsAdmin_shouldReturnHiddenMerchant(MerchantStatus status) throws Exception {
        // Arrange
        Merchant merchant = givenMerchant(status, OWNER_ID);

        // Act & Assert
        mockMvc.perform(get(API_MERCHANTS + "/" + merchant.getId())
                        .with(authenticatedAs(OTHER_USER_ID, ROLE_ADMIN)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(merchant.getId().toString()))
                .andExpect(jsonPath("$.status").value(status.name()));
    }

    @Test
    void getMerchantById_whenMerchantDoesNotExist_shouldReturnNotFound() throws Exception {
        // Arrange
        UUID merchantId = UUID.randomUUID();

        // Act & Assert
        mockMvc.perform(get(API_MERCHANTS + "/" + merchantId)
                        .with(authenticatedAs(OTHER_USER_ID, ROLE_CUSTOMER)))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.detail").value("Merchant not found " + merchantId));
    }

    @Test
    void getMerchantById_whenMerchantIdIsNotUuid_shouldReturnBadRequest() throws Exception {
        // Act & Assert
        mockMvc.perform(get(API_MERCHANTS + "/not-a-uuid")
                        .with(authenticatedAs(OTHER_USER_ID, ROLE_CUSTOMER)))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(400));
    }

    // updateMerchant

    @ParameterizedTest
    @EnumSource(value = MerchantStatus.class, names = {"PENDING_VERIFICATION", "ACTIVE", "SUSPENDED"})
    void updateMerchant_whenOwnerUpdatesEditableMerchant_shouldReturnUpdatedMerchant(MerchantStatus status)
            throws Exception {
        // Arrange
        Merchant merchant = givenMerchant(status, OWNER_ID);
        UpdateMerchantRequest request = updateRequest("Updated Merchant");

        // Act
        MvcResult result = mockMvc.perform(put(API_MERCHANTS + "/" + merchant.getId())
                        .with(authenticatedAs(OWNER_ID, ROLE_OWNER))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.id").value(merchant.getId().toString()))
                .andExpect(jsonPath("$.name").value("Updated Merchant"))
                .andExpect(jsonPath("$.description").value(request.description()))
                .andExpect(jsonPath("$.phone").value(request.phone()))
                .andExpect(jsonPath("$.email").value(request.email()))
                .andExpect(jsonPath("$.status").value(status.name()))
                .andReturn();

        // Assert
        MerchantResponse response = objectMapper.readValue(
                result.getResponse().getContentAsString(), MerchantResponse.class);
        Merchant stored = merchantState(response.id());
        assertThat(stored.getName()).isEqualTo("Updated Merchant");
        assertThat(stored.getDescription()).isEqualTo(request.description());
        assertThat(stored.getPhone()).isEqualTo(request.phone());
        assertThat(stored.getEmail()).isEqualTo(request.email());
        assertThat(stored.getStatus()).isEqualTo(status);
    }

    @Test
    void updateMerchant_whenViewerIsNotOwner_shouldReturnForbidden() throws Exception {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.ACTIVE, OWNER_ID);

        // Act & Assert
        mockMvc.perform(put(API_MERCHANTS + "/" + merchant.getId())
                        .with(authenticatedAs(OTHER_OWNER_ID, ROLE_OWNER))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(updateRequest("Updated Merchant"))))
                .andExpect(status().isForbidden())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(403))
                .andExpect(jsonPath("$.title").value("Forbidden"))
                .andExpect(jsonPath("$.detail").value("Access to merchant denied " + merchant.getId()));

        assertThat(merchantState(merchant.getId()).getName()).isEqualTo(MERCHANT_NAME);
    }

    @ParameterizedTest
    @EnumSource(value = MerchantStatus.class, names = {"REJECTED", "CLOSED"})
    void updateMerchant_whenMerchantIsNotEditable_shouldReturnConflict(MerchantStatus status) throws Exception {
        // Arrange
        Merchant merchant = givenMerchant(status, OWNER_ID);

        // Act & Assert
        mockMvc.perform(put(API_MERCHANTS + "/" + merchant.getId())
                        .with(authenticatedAs(OWNER_ID, ROLE_OWNER))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(updateRequest("Updated Merchant"))))
                .andExpect(status().isConflict())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(409))
                .andExpect(jsonPath("$.title").value("Conflict"))
                .andExpect(jsonPath("$.detail").value(
                        "Merchant cannot be edited in status %s: %s".formatted(status, merchant.getId())));

        assertThat(merchantState(merchant.getId()).getName()).isEqualTo(MERCHANT_NAME);
    }

    @Test
    void updateMerchant_whenMerchantDoesNotExist_shouldReturnNotFound() throws Exception {
        // Arrange
        UUID merchantId = UUID.randomUUID();

        // Act & Assert
        mockMvc.perform(put(API_MERCHANTS + "/" + merchantId)
                        .with(authenticatedAs(OWNER_ID, ROLE_OWNER))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(updateRequest("Updated Merchant"))))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.detail").value("Merchant not found " + merchantId));
    }

    @Test
    void updateMerchant_whenRequestIsInvalid_shouldReturnBadRequest() throws Exception {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.ACTIVE, OWNER_ID);
        String body = """
                {"name":"","description":"Updated","phone":"","email":"not-an-email"}
                """;

        // Act & Assert
        mockMvc.perform(put(API_MERCHANTS + "/" + merchant.getId())
                        .with(authenticatedAs(OWNER_ID, ROLE_OWNER))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.detail").value("Validation failed"))
                .andExpect(jsonPath("$.errors.name").exists())
                .andExpect(jsonPath("$.errors.phone").exists())
                .andExpect(jsonPath("$.errors.email").exists());

        Merchant stored = merchantState(merchant.getId());
        assertThat(stored.getName()).isEqualTo(MERCHANT_NAME);
        assertThat(stored.getEmail()).isEqualTo(MERCHANT_EMAIL);
    }

    @Test
    void updateMerchant_whenMerchantIdIsNotUuid_shouldReturnBadRequest() throws Exception {
        // Act & Assert
        mockMvc.perform(put(API_MERCHANTS + "/not-a-uuid")
                        .with(authenticatedAs(OWNER_ID, ROLE_OWNER))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(UPDATE_REQUEST_BODY))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(400));
    }

    // closeMerchant

    @ParameterizedTest
    @EnumSource(value = MerchantStatus.class, names = {"PENDING_VERIFICATION", "ACTIVE", "SUSPENDED"})
    void closeMerchant_whenOwnerClosesMerchant_shouldReturnClosedMerchant(MerchantStatus status) throws Exception {
        // Arrange
        Merchant merchant = givenMerchant(status, OWNER_ID);

        // Act & Assert
        mockMvc.perform(post(API_MERCHANTS + "/" + merchant.getId() + "/close")
                        .with(authenticatedAs(OWNER_ID, ROLE_OWNER)))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.id").value(merchant.getId().toString()))
                .andExpect(jsonPath("$.status").value(MerchantStatus.CLOSED.name()));

        assertThat(merchantState(merchant.getId()).getStatus()).isEqualTo(MerchantStatus.CLOSED);
    }

    @Test
    void closeMerchant_whenOwnerClosesActiveMerchant_shouldCloseNotTerminalBranches() throws Exception {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.ACTIVE, OWNER_ID);
        Branch openBranch = givenBranch(merchant, BranchStatus.OPEN);
        Branch temporarilyClosedBranch = givenBranch(merchant, BranchStatus.TEMPORARILY_CLOSED);
        Branch closedBranch = givenBranch(merchant, BranchStatus.CLOSED);

        // Act & Assert
        mockMvc.perform(post(API_MERCHANTS + "/" + merchant.getId() + "/close")
                        .with(authenticatedAs(OWNER_ID, ROLE_OWNER)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value(MerchantStatus.CLOSED.name()));

        assertThat(merchantState(merchant.getId()).getStatus()).isEqualTo(MerchantStatus.CLOSED);
        assertThat(branchStatus(openBranch.getId())).isEqualTo(BranchStatus.CLOSED);
        assertThat(branchStatus(temporarilyClosedBranch.getId())).isEqualTo(BranchStatus.CLOSED);
        assertThat(branchStatus(closedBranch.getId())).isEqualTo(BranchStatus.CLOSED);
    }

    @Test
    void closeMerchant_whenMerchantIsAlreadyClosed_shouldReturnClosedMerchantWithoutEvent() throws Exception {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.CLOSED, OWNER_ID);

        // Act & Assert
        mockMvc.perform(post(API_MERCHANTS + "/" + merchant.getId() + "/close")
                        .with(authenticatedAs(OWNER_ID, ROLE_OWNER)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(merchant.getId().toString()))
                .andExpect(jsonPath("$.status").value(MerchantStatus.CLOSED.name()));

        assertThat(merchantState(merchant.getId()).getStatus()).isEqualTo(MerchantStatus.CLOSED);
        assertThat(outboxEvents()).isEmpty();
    }

    @Test
    void closeMerchant_whenViewerIsNotOwner_shouldReturnForbidden() throws Exception {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.ACTIVE, OWNER_ID);

        // Act & Assert
        mockMvc.perform(post(API_MERCHANTS + "/" + merchant.getId() + "/close")
                        .with(authenticatedAs(OTHER_OWNER_ID, ROLE_OWNER)))
                .andExpect(status().isForbidden())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(403))
                .andExpect(jsonPath("$.title").value("Forbidden"))
                .andExpect(jsonPath("$.detail").value("Access to merchant denied " + merchant.getId()));

        assertThat(merchantState(merchant.getId()).getStatus()).isEqualTo(MerchantStatus.ACTIVE);
    }

    @Test
    void closeMerchant_whenMerchantDoesNotExist_shouldReturnNotFound() throws Exception {
        // Arrange
        UUID merchantId = UUID.randomUUID();

        // Act & Assert
        mockMvc.perform(post(API_MERCHANTS + "/" + merchantId + "/close")
                        .with(authenticatedAs(OWNER_ID, ROLE_OWNER)))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.detail").value("Merchant not found " + merchantId));
    }

    // Fixtures and helpers

    private RequestPostProcessor authenticatedAs(UUID userId, String... roles) {
        return jwt()
                .jwt(builder -> builder
                        .subject(userId.toString())
                        .claim("realm_access", Map.of("roles", List.of(roles))))
                .authorities(new KeycloakJwtConverter());
    }

    private static Stream<Arguments> protectedRequests() {
        return Stream.of(
                Arguments.of("POST", API_MERCHANTS, CREATE_REQUEST_BODY),
                Arguments.of("GET", API_MERCHANTS + "/mine", null),
                Arguments.of("GET", API_MERCHANTS + "/%s", null),
                Arguments.of("PUT", API_MERCHANTS + "/%s", UPDATE_REQUEST_BODY),
                Arguments.of("POST", API_MERCHANTS + "/%s/close", null));
    }

    private static Stream<Arguments> forbiddenOwnerOnlyRequests() {
        List<RequestSpec> requests = List.of(
                new RequestSpec("POST", API_MERCHANTS, CREATE_REQUEST_BODY),
                new RequestSpec("GET", API_MERCHANTS + "/mine", null),
                new RequestSpec("PUT", API_MERCHANTS + "/%s", UPDATE_REQUEST_BODY),
                new RequestSpec("POST", API_MERCHANTS + "/%s/close", null));
        List<String> forbiddenRoles = Arrays.asList(
                ROLE_CUSTOMER, ROLE_STAFF, ROLE_ADMIN, null);

        return requests.stream()
                .flatMap(spec -> forbiddenRoles.stream()
                        .map(role -> Arguments.of(spec.method(), spec.path(), spec.body(), role)));
    }

    private static Stream<Arguments> invalidCreateRequests() {
        return Stream.of(
                Arguments.of("""
                        {"name":"Test Merchant","description":"d","phone":"+998900000000","email":"not-an-email"}
                        """, "email"),
                Arguments.of("""
                        {"name":"%s","description":"d","phone":"+998900000000","email":"merchant@fudly.test"}
                        """.formatted("a".repeat(101)), "name"),
                Arguments.of("""
                        {"name":"Test Merchant","description":"d","phone":"%s","email":"merchant@fudly.test"}
                        """.formatted("1".repeat(101)), "phone"),
                Arguments.of("""
                        {"name":"Test Merchant","description":"d","phone":"+998900000000","email":"%s"}
                        """.formatted("a".repeat(95) + "@fudly.test"), "email"));
    }

    private static String resolvePath(String pathTemplate, UUID merchantId) {
        return pathTemplate.contains("%s") ? pathTemplate.formatted(merchantId) : pathTemplate;
    }

    private static MockHttpServletRequestBuilder buildRequest(String method, String path, String body) {
        MockHttpServletRequestBuilder requestBuilder = request(HttpMethod.valueOf(method), path);
        if (body != null) {
            requestBuilder.contentType(MediaType.APPLICATION_JSON).content(body);
        }
        return requestBuilder;
    }

    private CreateMerchantRequest createRequest() {
        return new CreateMerchantRequest(
                MERCHANT_NAME, MERCHANT_DESCRIPTION, MERCHANT_PHONE, MERCHANT_EMAIL);
    }

    private UpdateMerchantRequest updateRequest(String name) {
        return new UpdateMerchantRequest(
                name, "Updated description", "+998911111111", "updated@fudly.test");
    }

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

    private List<Merchant> merchants() {
        return Objects.requireNonNull(transactionTemplate.execute(tx -> merchantRepository.findAll()));
    }

    private BranchStatus branchStatus(UUID branchId) {
        return Objects.requireNonNull(transactionTemplate.execute(tx ->
                branchRepository.findById(branchId).orElseThrow().getStatus()));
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

    private record RequestSpec(String method, String path, String body) {
    }
}
