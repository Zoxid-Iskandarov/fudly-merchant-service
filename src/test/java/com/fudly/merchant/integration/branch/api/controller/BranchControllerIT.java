package com.fudly.merchant.integration.branch.api.controller;

import com.fudly.common.merchant.MerchantEventType;
import com.fudly.merchant.branch.api.dto.BranchResponse;
import com.fudly.merchant.branch.domain.model.Branch;
import com.fudly.merchant.branch.domain.model.BranchStaff;
import com.fudly.merchant.branch.domain.model.BranchStatus;
import com.fudly.merchant.branch.domain.model.OpeningHours;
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
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalTime;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

public class BranchControllerIT extends IntegrationTestBase {
    private static final String API_MERCHANTS = "/api/v1/merchants";
    private static final String API_BRANCHES = "/api/v1/branches";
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
    private static final String UPDATED_ADDRESS = "Updated address";
    private static final double LATITUDE = 41.311;
    private static final double LONGITUDE = 69.24;
    private static final double UPDATED_LATITUDE = 41.32;
    private static final double UPDATED_LONGITUDE = 69.25;
    private static final String CREATE_BODY = """
            {
              "address": "Amir Temur 1",
              "latitude": 41.311,
              "longitude": 69.24,
              "timezone": "Asia/Tashkent",
              "open24x7": false,
              "openingHours": [
                {"dayOfWeek": "MONDAY", "opensAt": "18:00:00", "closesAt": "20:00:00"},
                {"dayOfWeek": "MONDAY", "opensAt": "08:00:00", "closesAt": "10:00:00"}
              ]
            }
            """;
    private static final String UPDATE_BODY = """
            {
              "address": "Updated address",
              "latitude": 41.32,
              "longitude": 69.25,
              "timezone": "Asia/Tashkent",
              "open24x7": false,
              "openingHours": [
                {"dayOfWeek": "MONDAY", "opensAt": "18:00:00", "closesAt": "20:00:00"},
                {"dayOfWeek": "MONDAY", "opensAt": "08:00:00", "closesAt": "10:00:00"}
              ]
            }
            """;
    private static final String OPEN_24X7_BODY = """
            {
              "address": "Amir Temur 1",
              "latitude": 41.311,
              "longitude": 69.24,
              "timezone": "Asia/Tashkent",
              "open24x7": true,
              "openingHours": []
            }
            """;
    private static final String UPDATE_OPEN_24X7_BODY = """
            {
              "address": "Updated address",
              "latitude": 41.32,
              "longitude": 69.25,
              "timezone": "Asia/Tashkent",
              "open24x7": true,
              "openingHours": null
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
            String method, String pathTemplate, String body) throws Exception {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.ACTIVE, OWNER_ID);
        Branch branch = givenBranch(merchant, BranchStatus.OPEN);
        String path = resolvePath(pathTemplate, merchant.getId(), branch.getId());
        MockHttpServletRequestBuilder requestBuilder = buildRequest(method, path, body);

        // Act & Assert
        mockMvc.perform(requestBuilder)
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.title").value("Unauthorized"))
                .andExpect(jsonPath("$.detail").value("Authentication required"));
    }

    @ParameterizedTest
    @MethodSource("ownerOnlyForbiddenRequests")
    void ownerOnlyEndpoints_whenViewerHasForbiddenRole_shouldReturnForbidden(
            String method, String pathTemplate, String body, String role) throws Exception {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.ACTIVE, OWNER_ID);
        Branch branch = givenBranch(merchant, BranchStatus.OPEN);
        RequestPostProcessor token = tokenFor(role);
        MockHttpServletRequestBuilder requestBuilder = buildRequest(
                method, resolvePath(pathTemplate, merchant.getId(), branch.getId()), body)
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
    @ValueSource(strings = {ROLE_CUSTOMER, ROLE_OWNER, ROLE_ADMIN, ROLE_UNKNOWN})
    void getMyBranches_whenViewerHasForbiddenRole_shouldReturnForbidden(String role) throws Exception {
        // Act & Assert
        mockMvc.perform(get(API_BRANCHES + "/mine")
                        .with(authenticatedAs(OTHER_USER_ID, role)))
                .andExpect(status().isForbidden())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.detail").value("Access denied"));
    }

    @Test
    void getMyBranches_whenViewerHasNoRoles_shouldReturnForbidden() throws Exception {
        // Act & Assert
        mockMvc.perform(get(API_BRANCHES + "/mine")
                        .with(authenticatedAs(OTHER_USER_ID)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.detail").value("Access denied"));
    }

    @ParameterizedTest
    @MethodSource("statusUpdateForbiddenRoles")
    void updateBranchStatus_whenViewerHasForbiddenRole_shouldReturnForbidden(String role) throws Exception {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.ACTIVE, OWNER_ID);
        Branch branch = givenBranch(merchant, BranchStatus.OPEN);
        RequestPostProcessor token = tokenFor(role);

        // Act & Assert
        mockMvc.perform(patch(API_BRANCHES + "/" + branch.getId() + "/status")
                        .with(token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(statusBody(BranchStatus.TEMPORARILY_CLOSED)))
                .andExpect(status().isForbidden())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.detail").value("Access denied"));
    }

    @ParameterizedTest
    @MethodSource("readEndpointsWhenViewerHasForbiddenRole")
    void readEndpoints_whenViewerHasForbiddenRole_shouldReturnForbidden(
            String pathTemplate, String role) throws Exception {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.ACTIVE, OWNER_ID);
        Branch branch = givenBranch(merchant, BranchStatus.OPEN);
        RequestPostProcessor token = role == null
                ? authenticatedAs(OTHER_USER_ID)
                : authenticatedAs(OTHER_USER_ID, role);

        // Act & Assert
        mockMvc.perform(get(resolvePath(pathTemplate, merchant.getId(), branch.getId())).with(token))
                .andExpect(status().isForbidden())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.detail").value("Access denied"));
    }

    @ParameterizedTest
    @MethodSource("readEndpointsWhenViewerHasAllowedRole")
    void readEndpoints_whenViewerHasAllowedRole_shouldReturnOk(String pathTemplate, String role) throws Exception {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.ACTIVE, OWNER_ID);
        Branch branch = givenBranch(merchant, BranchStatus.OPEN);
        String path = resolvePath(pathTemplate, merchant.getId(), branch.getId());
        // Act & Assert
        mockMvc.perform(get(path).with(authenticatedAs(OTHER_USER_ID, role)))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON));
    }

    // getBranchesByMerchant

    @Test
    void getBranchesByMerchant_whenViewerIsCustomer_shouldReturnVisibleBranchesOrderedByCreatedAtAsc()
            throws Exception {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.ACTIVE, OWNER_ID);
        Branch open = givenBranch(merchant, BranchStatus.OPEN, BRANCH_ADDRESS, "Asia/Tashkent", true, List.of());
        Branch temporarilyClosed = givenBranch(
                merchant, BranchStatus.TEMPORARILY_CLOSED, BRANCH_ADDRESS, "Asia/Tashkent", false, List.of());
        givenBranch(merchant, BranchStatus.CLOSED);
        setCreatedAt(open.getId(), Instant.parse("2026-01-02T10:00:00Z"));
        setCreatedAt(temporarilyClosed.getId(), Instant.parse("2026-01-01T10:00:00Z"));

        // Act & Assert
        mockMvc.perform(get(API_MERCHANTS + "/" + merchant.getId() + "/branches")
                        .with(authenticatedAs(OTHER_USER_ID, ROLE_CUSTOMER)))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$", hasSize(2)))
                .andExpect(jsonPath("$[0].id").value(temporarilyClosed.getId().toString()))
                .andExpect(jsonPath("$[0].merchantId").value(merchant.getId().toString()))
                .andExpect(jsonPath("$[0].status").value(BranchStatus.TEMPORARILY_CLOSED.name()))
                .andExpect(jsonPath("$[0].openNow").value(false))
                .andExpect(jsonPath("$[1].id").value(open.getId().toString()))
                .andExpect(jsonPath("$[1].address").value(BRANCH_ADDRESS))
                .andExpect(jsonPath("$[1].latitude").value(LATITUDE))
                .andExpect(jsonPath("$[1].longitude").value(LONGITUDE))
                .andExpect(jsonPath("$[1].timezone").value("Asia/Tashkent"))
                .andExpect(jsonPath("$[1].open24x7").value(true))
                .andExpect(jsonPath("$[1].openNow").value(true))
                .andExpect(jsonPath("$[1].status").value(BranchStatus.OPEN.name()));
    }

    @Test
    void getBranchesByMerchant_whenViewerIsOwner_shouldIncludeClosedBranches() throws Exception {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.ACTIVE, OWNER_ID);
        Branch open = givenBranch(merchant, BranchStatus.OPEN);
        Branch closed = givenBranch(merchant, BranchStatus.CLOSED);

        // Act & Assert
        mockMvc.perform(get(API_MERCHANTS + "/" + merchant.getId() + "/branches")
                        .with(authenticatedAs(OWNER_ID, ROLE_OWNER)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(2)))
                .andExpect(jsonPath("$[0].id").value(open.getId().toString()))
                .andExpect(jsonPath("$[1].id").value(closed.getId().toString()));
    }

    @Test
    void getBranchesByMerchant_whenViewerIsAdmin_shouldIncludeClosedBranches() throws Exception {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.ACTIVE, OWNER_ID);
        givenBranch(merchant, BranchStatus.OPEN);
        givenBranch(merchant, BranchStatus.CLOSED);

        // Act & Assert
        mockMvc.perform(get(API_MERCHANTS + "/" + merchant.getId() + "/branches")
                        .with(authenticatedAs(OTHER_USER_ID, ROLE_ADMIN)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(2)));
    }

    @Test
    void getBranchesByMerchant_whenStaffSeesHiddenMerchant_shouldExcludeClosedBranches() throws Exception {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.SUSPENDED, OWNER_ID);
        Branch open = givenBranch(merchant, BranchStatus.OPEN);
        Branch temporarilyClosed = givenBranch(merchant, BranchStatus.TEMPORARILY_CLOSED);
        givenBranch(merchant, BranchStatus.CLOSED);
        givenStaff(open, STAFF_ID);

        // Act & Assert
        mockMvc.perform(get(API_MERCHANTS + "/" + merchant.getId() + "/branches")
                        .with(authenticatedAs(STAFF_ID, ROLE_STAFF)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(2)))
                .andExpect(jsonPath("$[0].id").value(open.getId().toString()))
                .andExpect(jsonPath("$[1].id").value(temporarilyClosed.getId().toString()));
    }

    @Test
    void getBranchesByMerchant_whenMerchantHasNoBranches_shouldReturnEmptyList() throws Exception {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.ACTIVE, OWNER_ID);

        // Act & Assert
        mockMvc.perform(get(API_MERCHANTS + "/" + merchant.getId() + "/branches")
                        .with(authenticatedAs(OTHER_USER_ID, ROLE_CUSTOMER)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(0)));
    }

    @Test
    void getBranchesByMerchant_whenMerchantNotFound_shouldReturnNotFound() throws Exception {
        // Arrange
        UUID merchantId = UUID.randomUUID();

        // Act & Assert
        mockMvc.perform(get(API_MERCHANTS + "/" + merchantId + "/branches")
                        .with(authenticatedAs(OTHER_USER_ID, ROLE_CUSTOMER)))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.detail").value("Merchant not found " + merchantId));
    }

    @ParameterizedTest
    @EnumSource(value = MerchantStatus.class, names = {"PENDING_VERIFICATION", "SUSPENDED", "REJECTED"})
    void getBranchesByMerchant_whenMerchantHiddenForCustomer_shouldReturnNotFound(
            MerchantStatus status) throws Exception {
        // Arrange
        Merchant merchant = givenMerchant(status, OWNER_ID);
        givenBranch(merchant, BranchStatus.OPEN);

        // Act & Assert
        mockMvc.perform(get(API_MERCHANTS + "/" + merchant.getId() + "/branches")
                        .with(authenticatedAs(OTHER_USER_ID, ROLE_CUSTOMER)))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.detail").value("Merchant not found " + merchant.getId()));
    }

    @Test
    void getBranchesByMerchant_whenMerchantIdIsInvalid_shouldReturnBadRequest() throws Exception {
        // Act & Assert
        mockMvc.perform(get(API_MERCHANTS + "/not-a-uuid/branches")
                        .with(authenticatedAs(OTHER_USER_ID, ROLE_CUSTOMER)))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));
    }

    // createBranch

    @Test
    void createBranch_whenRequestIsValid_shouldReturnCreatedWithLocationAndPublishEvent() throws Exception {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.ACTIVE, OWNER_ID);

        // Act
        MvcResult result = mockMvc.perform(post(API_MERCHANTS + "/" + merchant.getId() + "/branches")
                        .with(authenticatedAs(OWNER_ID, ROLE_OWNER))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(CREATE_BODY))
                .andExpect(status().isCreated())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.id").isNotEmpty())
                .andExpect(jsonPath("$.merchantId").value(merchant.getId().toString()))
                .andExpect(jsonPath("$.address").value(BRANCH_ADDRESS))
                .andExpect(jsonPath("$.latitude").value(LATITUDE))
                .andExpect(jsonPath("$.longitude").value(LONGITUDE))
                .andExpect(jsonPath("$.timezone").value("Asia/Tashkent"))
                .andExpect(jsonPath("$.status").value(BranchStatus.OPEN.name()))
                .andExpect(jsonPath("$.openingHours", hasSize(2)))
                .andExpect(jsonPath("$.openingHours[0].opensAt").value("08:00:00"))
                .andExpect(jsonPath("$.openingHours[1].opensAt").value("18:00:00"))
                .andReturn();

        // Assert
        BranchResponse response = objectMapper.readValue(
                result.getResponse().getContentAsString(), BranchResponse.class);
        String location = result.getResponse().getHeader(HttpHeaders.LOCATION);
        assertThat(location).isNotNull();
        assertThat(URI.create(location).getPath()).isEqualTo(API_BRANCHES + "/" + response.id());

        Branch stored = branchState(response.id());
        assertThat(stored.getStatus()).isEqualTo(BranchStatus.OPEN);
        assertThat(stored.getAddress()).isEqualTo(BRANCH_ADDRESS);
        assertThat(stored.getOpeningHours()).hasSize(2);
        assertThat(stored.getOpeningHours().getFirst().opensAt()).isEqualTo(LocalTime.of(8, 0));
        assertBranchEvent(singleBranchEvent(), response.id(), merchant.getId(), BranchStatus.OPEN);
        assertThat(eventsOfType(MerchantEventType.MERCHANT_UPSERTED)).isEmpty();
    }

    @Test
    void createBranch_whenRequestIsOpen24x7_shouldReturnOpenNowTrueAndEmptySchedule() throws Exception {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.ACTIVE, OWNER_ID);

        // Act
        MvcResult result = mockMvc.perform(post(API_MERCHANTS + "/" + merchant.getId() + "/branches")
                        .with(authenticatedAs(OWNER_ID, ROLE_OWNER))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(OPEN_24X7_BODY))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.open24x7").value(true))
                .andExpect(jsonPath("$.openNow").value(true))
                .andExpect(jsonPath("$.openingHours", hasSize(0)))
                .andReturn();

        // Assert
        BranchResponse response = objectMapper.readValue(
                result.getResponse().getContentAsString(), BranchResponse.class);
        assertThat(branchState(response.id()).getOpeningHours()).isEmpty();
        assertBranchEvent(singleBranchEvent(), response.id(), merchant.getId(), BranchStatus.OPEN);
    }

    @Test
    void createBranch_whenTimezoneIsOmitted_shouldUseDefaultTimezone() throws Exception {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.ACTIVE, OWNER_ID);
        String body = """
                {
                  "address": "Amir Temur 1",
                  "latitude": 41.311,
                  "longitude": 69.24,
                  "open24x7": true
                }
                """;

        // Act & Assert
        mockMvc.perform(post(API_MERCHANTS + "/" + merchant.getId() + "/branches")
                        .with(authenticatedAs(OWNER_ID, ROLE_OWNER))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.timezone").value(Branch.DEFAULT_TIMEZONE));
    }

    @Test
    void createBranch_whenRequiredFieldsAreMissing_shouldReturnBadRequest() throws Exception {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.ACTIVE, OWNER_ID);

        // Act & Assert
        mockMvc.perform(post(API_MERCHANTS + "/" + merchant.getId() + "/branches")
                        .with(authenticatedAs(OWNER_ID, ROLE_OWNER))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"open24x7\":false}"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.detail").value("Validation failed"))
                .andExpect(jsonPath("$.errors.address").exists())
                .andExpect(jsonPath("$.errors.latitude").exists())
                .andExpect(jsonPath("$.errors.longitude").exists());
        assertNoBranchesOrEvents(merchant.getId());
    }

    @ParameterizedTest
    @MethodSource("invalidCreateRequests")
    void createBranch_whenRequestHasInvalidField_shouldReturnBadRequest(
            String body, String invalidField) throws Exception {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.ACTIVE, OWNER_ID);

        // Act & Assert
        mockMvc.perform(post(API_MERCHANTS + "/" + merchant.getId() + "/branches")
                        .with(authenticatedAs(OWNER_ID, ROLE_OWNER))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.detail").value("Validation failed"))
                .andExpect(jsonPath("$.errors." + invalidField).exists());
        assertNoBranchesOrEvents(merchant.getId());
    }

    @Test
    void createBranch_whenRequestBodyIsMalformed_shouldReturnBadRequest() throws Exception {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.ACTIVE, OWNER_ID);

        // Act & Assert
        mockMvc.perform(post(API_MERCHANTS + "/" + merchant.getId() + "/branches")
                        .with(authenticatedAs(OWNER_ID, ROLE_OWNER))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));
        assertNoBranchesOrEvents(merchant.getId());
    }

    @Test
    void createBranch_whenMerchantNotFound_shouldReturnNotFound() throws Exception {
        // Arrange
        UUID merchantId = UUID.randomUUID();

        // Act & Assert
        mockMvc.perform(post(API_MERCHANTS + "/" + merchantId + "/branches")
                        .with(authenticatedAs(OWNER_ID, ROLE_OWNER))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(CREATE_BODY))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.detail").value("Merchant not found " + merchantId));
        assertThat(outboxEvents()).isEmpty();
    }

    @Test
    void createBranch_whenCallerIsNotMerchantOwner_shouldReturnForbidden() throws Exception {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.ACTIVE, OWNER_ID);

        // Act & Assert
        mockMvc.perform(post(API_MERCHANTS + "/" + merchant.getId() + "/branches")
                        .with(authenticatedAs(OTHER_OWNER_ID, ROLE_OWNER))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(CREATE_BODY))
                .andExpect(status().isForbidden())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.detail").value("Access to merchant denied " + merchant.getId()));
        assertNoBranchesOrEvents(merchant.getId());
    }

    @ParameterizedTest
    @EnumSource(value = MerchantStatus.class, names = {
            "PENDING_VERIFICATION", "SUSPENDED", "REJECTED", "CLOSED"})
    void createBranch_whenMerchantIsNotActive_shouldReturnConflict(MerchantStatus status) throws Exception {
        // Arrange
        Merchant merchant = givenMerchant(status, OWNER_ID);

        // Act & Assert
        mockMvc.perform(post(API_MERCHANTS + "/" + merchant.getId() + "/branches")
                        .with(authenticatedAs(OWNER_ID, ROLE_OWNER))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(CREATE_BODY))
                .andExpect(status().isConflict())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.detail").value(
                        "Merchant is not active in status %s: %s".formatted(status, merchant.getId())));
        assertNoBranchesOrEvents(merchant.getId());
    }

    @Test
    void createBranch_whenMerchantIdIsInvalid_shouldReturnBadRequest() throws Exception {
        // Act & Assert
        mockMvc.perform(post(API_MERCHANTS + "/not-a-uuid/branches")
                        .with(authenticatedAs(OWNER_ID, ROLE_OWNER))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(CREATE_BODY))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));
    }

    // getMyBranches

    @Test
    void getMyBranches_whenStaffHasAssignments_shouldReturnAllAssignedBranchesRegardlessOfStatuses()
            throws Exception {
        // Arrange
        Merchant activeMerchant = givenMerchant(MerchantStatus.ACTIVE, OWNER_ID);
        Branch open = givenBranch(activeMerchant, BranchStatus.OPEN);
        Branch closed = givenBranch(activeMerchant, BranchStatus.CLOSED);
        Merchant suspendedMerchant = givenMerchant(MerchantStatus.SUSPENDED, OTHER_OWNER_ID);
        Branch temporarilyClosed = givenBranch(suspendedMerchant, BranchStatus.TEMPORARILY_CLOSED);
        givenBranch(activeMerchant, BranchStatus.OPEN);
        givenStaff(open, STAFF_ID);
        givenStaff(closed, STAFF_ID);
        givenStaff(temporarilyClosed, STAFF_ID);
        setCreatedAt(closed.getId(), Instant.parse("2026-01-03T10:00:00Z"));
        setCreatedAt(open.getId(), Instant.parse("2026-01-01T10:00:00Z"));
        setCreatedAt(temporarilyClosed.getId(), Instant.parse("2026-01-02T10:00:00Z"));

        // Act & Assert
        mockMvc.perform(get(API_BRANCHES + "/mine")
                        .with(authenticatedAs(STAFF_ID, ROLE_STAFF)))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$", hasSize(3)))
                .andExpect(jsonPath("$[0].id").value(open.getId().toString()))
                .andExpect(jsonPath("$[0].status").value(BranchStatus.OPEN.name()))
                .andExpect(jsonPath("$[1].id").value(temporarilyClosed.getId().toString()))
                .andExpect(jsonPath("$[1].status").value(BranchStatus.TEMPORARILY_CLOSED.name()))
                .andExpect(jsonPath("$[2].id").value(closed.getId().toString()))
                .andExpect(jsonPath("$[2].status").value(BranchStatus.CLOSED.name()))
                .andExpect(jsonPath("$[2].openNow").value(false));
        assertThat(outboxEvents()).isEmpty();
    }

    @Test
    void getMyBranches_whenStaffHasNoAssignments_shouldReturnEmptyList() throws Exception {
        // Act & Assert
        mockMvc.perform(get(API_BRANCHES + "/mine")
                        .with(authenticatedAs(STAFF_ID, ROLE_STAFF)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(0)));
    }

    // getBranchById

    @Test
    void getBranchById_whenBranchIsVisible_shouldReturnMappedBranch() throws Exception {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.ACTIVE, OWNER_ID);
        Branch branch = givenBranch(
                merchant, BranchStatus.OPEN, BRANCH_ADDRESS, "Asia/Tashkent", true, List.of());

        // Act & Assert
        mockMvc.perform(get(API_BRANCHES + "/" + branch.getId())
                        .with(authenticatedAs(OTHER_USER_ID, ROLE_CUSTOMER)))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.id").value(branch.getId().toString()))
                .andExpect(jsonPath("$.merchantId").value(merchant.getId().toString()))
                .andExpect(jsonPath("$.address").value(BRANCH_ADDRESS))
                .andExpect(jsonPath("$.open24x7").value(true))
                .andExpect(jsonPath("$.openNow").value(true))
                .andExpect(jsonPath("$.status").value(BranchStatus.OPEN.name()));
    }

    @Test
    void getBranchById_whenBranchIsClosedAndMerchantIsActive_shouldReturnClosedBranchToCustomer()
            throws Exception {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.ACTIVE, OWNER_ID);
        Branch branch = givenBranch(merchant, BranchStatus.CLOSED);

        // Act & Assert
        mockMvc.perform(get(API_BRANCHES + "/" + branch.getId())
                        .with(authenticatedAs(OTHER_USER_ID, ROLE_CUSTOMER)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value(BranchStatus.CLOSED.name()))
                .andExpect(jsonPath("$.openNow").value(false));
    }

    @Test
    void getBranchById_whenOpenBranchHasNoSchedule_shouldReturnNullOpenNow() throws Exception {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.ACTIVE, OWNER_ID);
        Branch branch = givenBranch(
                merchant, BranchStatus.OPEN, BRANCH_ADDRESS, "Asia/Tashkent", false, List.of());

        // Act & Assert
        mockMvc.perform(get(API_BRANCHES + "/" + branch.getId())
                        .with(authenticatedAs(OTHER_USER_ID, ROLE_CUSTOMER)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.openNow").value(nullValue()));
    }

    @Test
    void getBranchById_whenMerchantHiddenForCustomer_shouldReturnNotFound() throws Exception {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.SUSPENDED, OWNER_ID);
        Branch branch = givenBranch(merchant, BranchStatus.OPEN);

        // Act & Assert
        mockMvc.perform(get(API_BRANCHES + "/" + branch.getId())
                        .with(authenticatedAs(OTHER_USER_ID, ROLE_CUSTOMER)))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.detail").value("Branch not found " + branch.getId()));
    }

    @Test
    void getBranchById_whenMerchantHiddenForOwner_shouldReturnBranch() throws Exception {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.SUSPENDED, OWNER_ID);
        Branch branch = givenBranch(merchant, BranchStatus.OPEN);

        // Act & Assert
        mockMvc.perform(get(API_BRANCHES + "/" + branch.getId())
                        .with(authenticatedAs(OWNER_ID, ROLE_OWNER)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(branch.getId().toString()));
    }

    @Test
    void getBranchById_whenMerchantHiddenForAdmin_shouldReturnBranch() throws Exception {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.SUSPENDED, OWNER_ID);
        Branch branch = givenBranch(merchant, BranchStatus.OPEN);

        // Act & Assert
        mockMvc.perform(get(API_BRANCHES + "/" + branch.getId())
                        .with(authenticatedAs(OTHER_USER_ID, ROLE_ADMIN)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(branch.getId().toString()));
    }

    @Test
    void getBranchById_whenBranchNotFound_shouldReturnNotFound() throws Exception {
        // Arrange
        UUID branchId = UUID.randomUUID();

        // Act & Assert
        mockMvc.perform(get(API_BRANCHES + "/" + branchId)
                        .with(authenticatedAs(OTHER_USER_ID, ROLE_CUSTOMER)))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.detail").value("Branch not found " + branchId));
    }

    @Test
    void getBranchById_whenBranchIdIsInvalid_shouldReturnBadRequest() throws Exception {
        // Act & Assert
        mockMvc.perform(get(API_BRANCHES + "/not-a-uuid")
                        .with(authenticatedAs(OTHER_USER_ID, ROLE_CUSTOMER)))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));
    }

    // updateBranch

    @Test
    void updateBranch_whenRequestIsValid_shouldReturnUpdatedBranchAndPublishEvent() throws Exception {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.ACTIVE, OWNER_ID);
        Branch branch = givenBranch(merchant, BranchStatus.OPEN);

        // Act & Assert
        mockMvc.perform(put(API_BRANCHES + "/" + branch.getId())
                        .with(authenticatedAs(OWNER_ID, ROLE_OWNER))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(UPDATE_BODY))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.id").value(branch.getId().toString()))
                .andExpect(jsonPath("$.merchantId").value(merchant.getId().toString()))
                .andExpect(jsonPath("$.address").value(UPDATED_ADDRESS))
                .andExpect(jsonPath("$.latitude").value(UPDATED_LATITUDE))
                .andExpect(jsonPath("$.longitude").value(UPDATED_LONGITUDE))
                .andExpect(jsonPath("$.status").value(BranchStatus.OPEN.name()))
                .andExpect(jsonPath("$.openingHours", hasSize(2)))
                .andExpect(jsonPath("$.openingHours[0].opensAt").value("08:00:00"))
                .andExpect(jsonPath("$.openingHours[1].opensAt").value("18:00:00"));

        Branch stored = branchState(branch.getId());
        assertThat(stored.getAddress()).isEqualTo(UPDATED_ADDRESS);
        assertThat(stored.getLatitude()).isEqualTo(UPDATED_LATITUDE);
        assertThat(stored.getLongitude()).isEqualTo(UPDATED_LONGITUDE);
        assertThat(stored.getVersion()).isEqualTo(branch.getVersion() + 1);
        assertBranchEvent(singleBranchEvent(), branch.getId(), merchant.getId(), BranchStatus.OPEN);
    }

    @Test
    void updateBranch_whenBranchIsTemporarilyClosed_shouldUpdateBranch() throws Exception {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.ACTIVE, OWNER_ID);
        Branch branch = givenBranch(merchant, BranchStatus.TEMPORARILY_CLOSED);

        // Act & Assert
        mockMvc.perform(put(API_BRANCHES + "/" + branch.getId())
                        .with(authenticatedAs(OWNER_ID, ROLE_OWNER))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(UPDATE_BODY))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value(BranchStatus.TEMPORARILY_CLOSED.name()))
                .andExpect(jsonPath("$.address").value(UPDATED_ADDRESS));
    }

    @Test
    void updateBranch_whenSwitchingToOpen24x7_shouldClearSchedule() throws Exception {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.ACTIVE, OWNER_ID);
        Branch branch = givenBranch(
                merchant, BranchStatus.OPEN, BRANCH_ADDRESS, "Asia/Tashkent", false,
                List.of(new OpeningHours(
                        DayOfWeek.MONDAY, LocalTime.of(8, 0), LocalTime.of(10, 0))));

        // Act & Assert
        mockMvc.perform(put(API_BRANCHES + "/" + branch.getId())
                        .with(authenticatedAs(OWNER_ID, ROLE_OWNER))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(UPDATE_OPEN_24X7_BODY))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.open24x7").value(true))
                .andExpect(jsonPath("$.openNow").value(true))
                .andExpect(jsonPath("$.openingHours", hasSize(0)));
        assertThat(branchState(branch.getId()).getOpeningHours()).isEmpty();
    }

    @Test
    void updateBranch_whenRequiredFieldsAreMissing_shouldReturnBadRequest() throws Exception {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.ACTIVE, OWNER_ID);
        Branch branch = givenBranch(merchant, BranchStatus.OPEN);

        // Act & Assert
        mockMvc.perform(put(API_BRANCHES + "/" + branch.getId())
                        .with(authenticatedAs(OWNER_ID, ROLE_OWNER))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"open24x7\":false}"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.detail").value("Validation failed"))
                .andExpect(jsonPath("$.errors.address").exists())
                .andExpect(jsonPath("$.errors.latitude").exists())
                .andExpect(jsonPath("$.errors.longitude").exists())
                .andExpect(jsonPath("$.errors.timezone").exists());
        assertBranchUnchanged(branch.getId(), BRANCH_ADDRESS);
        assertThat(outboxEvents()).isEmpty();
    }

    @ParameterizedTest
    @MethodSource("invalidUpdateRequests")
    void updateBranch_whenRequestHasInvalidField_shouldReturnBadRequest(
            String body, String invalidField) throws Exception {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.ACTIVE, OWNER_ID);
        Branch branch = givenBranch(merchant, BranchStatus.OPEN);

        // Act & Assert
        mockMvc.perform(put(API_BRANCHES + "/" + branch.getId())
                        .with(authenticatedAs(OWNER_ID, ROLE_OWNER))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.detail").value("Validation failed"))
                .andExpect(jsonPath("$.errors." + invalidField).exists());
        assertBranchUnchanged(branch.getId(), BRANCH_ADDRESS);
        assertThat(outboxEvents()).isEmpty();
    }

    @Test
    void updateBranch_whenRequestBodyIsMalformed_shouldReturnBadRequest() throws Exception {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.ACTIVE, OWNER_ID);
        Branch branch = givenBranch(merchant, BranchStatus.OPEN);

        // Act & Assert
        mockMvc.perform(put(API_BRANCHES + "/" + branch.getId())
                        .with(authenticatedAs(OWNER_ID, ROLE_OWNER))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));
        assertBranchUnchanged(branch.getId(), BRANCH_ADDRESS);
    }

    @Test
    void updateBranch_whenBranchNotFound_shouldReturnNotFound() throws Exception {
        // Arrange
        UUID branchId = UUID.randomUUID();

        // Act & Assert
        mockMvc.perform(put(API_BRANCHES + "/" + branchId)
                        .with(authenticatedAs(OWNER_ID, ROLE_OWNER))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(UPDATE_BODY))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.detail").value("Branch not found " + branchId));
    }

    @Test
    void updateBranch_whenCallerIsNotOwner_shouldReturnForbidden() throws Exception {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.ACTIVE, OWNER_ID);
        Branch branch = givenBranch(merchant, BranchStatus.OPEN);

        // Act & Assert
        mockMvc.perform(put(API_BRANCHES + "/" + branch.getId())
                        .with(authenticatedAs(OTHER_OWNER_ID, ROLE_OWNER))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(UPDATE_BODY))
                .andExpect(status().isForbidden())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.detail").value("Access to branch denied " + branch.getId()));
        assertBranchUnchanged(branch.getId(), BRANCH_ADDRESS);
        assertThat(outboxEvents()).isEmpty();
    }

    @ParameterizedTest
    @EnumSource(value = MerchantStatus.class, names = {
            "PENDING_VERIFICATION", "SUSPENDED", "REJECTED", "CLOSED"})
    void updateBranch_whenMerchantIsNotActive_shouldReturnConflict(MerchantStatus status) throws Exception {
        // Arrange
        Merchant merchant = givenMerchant(status, OWNER_ID);
        Branch branch = givenBranch(merchant, BranchStatus.OPEN);

        // Act & Assert
        mockMvc.perform(put(API_BRANCHES + "/" + branch.getId())
                        .with(authenticatedAs(OWNER_ID, ROLE_OWNER))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(UPDATE_BODY))
                .andExpect(status().isConflict())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.detail").value(
                        "Merchant is not active in status %s: %s".formatted(status, merchant.getId())));
        assertBranchUnchanged(branch.getId(), BRANCH_ADDRESS);
    }

    @Test
    void updateBranch_whenBranchIsClosed_shouldReturnConflict() throws Exception {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.ACTIVE, OWNER_ID);
        Branch branch = givenBranch(merchant, BranchStatus.CLOSED);

        // Act & Assert
        mockMvc.perform(put(API_BRANCHES + "/" + branch.getId())
                        .with(authenticatedAs(OWNER_ID, ROLE_OWNER))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(UPDATE_BODY))
                .andExpect(status().isConflict())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.detail").value(
                        "Branch cannot be edited in status CLOSED: " + branch.getId()));
        assertBranchUnchanged(branch.getId(), BRANCH_ADDRESS);
    }

    @Test
    void updateBranch_whenBranchIdIsInvalid_shouldReturnBadRequest() throws Exception {
        // Act & Assert
        mockMvc.perform(put(API_BRANCHES + "/not-a-uuid")
                        .with(authenticatedAs(OWNER_ID, ROLE_OWNER))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(UPDATE_BODY))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));
    }

    // updateBranchStatus

    @Test
    void updateBranchStatus_whenOwnerClosesTemporarily_shouldUpdateAndPublishEvent() throws Exception {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.ACTIVE, OWNER_ID);
        Branch branch = givenBranch(merchant, BranchStatus.OPEN);

        // Act & Assert
        mockMvc.perform(patch(API_BRANCHES + "/" + branch.getId() + "/status")
                        .with(authenticatedAs(OWNER_ID, ROLE_OWNER))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(statusBody(BranchStatus.TEMPORARILY_CLOSED)))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.status").value(BranchStatus.TEMPORARILY_CLOSED.name()))
                .andExpect(jsonPath("$.openNow").value(false));
        assertThat(branchState(branch.getId()).getStatus()).isEqualTo(BranchStatus.TEMPORARILY_CLOSED);
        assertBranchEvent(
                singleBranchEvent(), branch.getId(), merchant.getId(), BranchStatus.TEMPORARILY_CLOSED);
    }

    @Test
    void updateBranchStatus_whenAssignedStaffReopens_shouldUpdateBranch() throws Exception {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.ACTIVE, OWNER_ID);
        Branch branch = givenBranch(merchant, BranchStatus.TEMPORARILY_CLOSED);
        givenStaff(branch, STAFF_ID);

        // Act & Assert
        mockMvc.perform(patch(API_BRANCHES + "/" + branch.getId() + "/status")
                        .with(authenticatedAs(STAFF_ID, ROLE_STAFF))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(statusBody(BranchStatus.OPEN)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value(BranchStatus.OPEN.name()));
        assertThat(branchState(branch.getId()).getStatus()).isEqualTo(BranchStatus.OPEN);
    }

    @Test
    void updateBranchStatus_whenTargetEqualsCurrentStatus_shouldReturnNoOpWithoutEvent() throws Exception {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.ACTIVE, OWNER_ID);
        Branch branch = givenBranch(merchant, BranchStatus.TEMPORARILY_CLOSED);

        // Act & Assert
        mockMvc.perform(patch(API_BRANCHES + "/" + branch.getId() + "/status")
                        .with(authenticatedAs(OWNER_ID, ROLE_OWNER))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(statusBody(BranchStatus.TEMPORARILY_CLOSED)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value(BranchStatus.TEMPORARILY_CLOSED.name()));
        assertThat(outboxEvents()).isEmpty();
    }

    @Test
    void updateBranchStatus_whenMerchantSuspendedAndClosingTemporarily_shouldSucceed() throws Exception {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.SUSPENDED, OWNER_ID);
        Branch branch = givenBranch(merchant, BranchStatus.OPEN);

        // Act & Assert
        mockMvc.perform(patch(API_BRANCHES + "/" + branch.getId() + "/status")
                        .with(authenticatedAs(OWNER_ID, ROLE_OWNER))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(statusBody(BranchStatus.TEMPORARILY_CLOSED)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value(BranchStatus.TEMPORARILY_CLOSED.name()));
    }

    @Test
    void updateBranchStatus_whenTargetIsClosed_shouldReturnBadRequest() throws Exception {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.ACTIVE, OWNER_ID);
        Branch branch = givenBranch(merchant, BranchStatus.OPEN);

        // Act & Assert
        mockMvc.perform(patch(API_BRANCHES + "/" + branch.getId() + "/status")
                        .with(authenticatedAs(OWNER_ID, ROLE_OWNER))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(statusBody(BranchStatus.CLOSED)))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.detail").value(
                        "Branch status CLOSED cannot be set by status update, use the close operation: "
                                + branch.getId()));
        assertThat(branchState(branch.getId()).getStatus()).isEqualTo(BranchStatus.OPEN);
        assertThat(outboxEvents()).isEmpty();
    }

    @Test
    void updateBranchStatus_whenTransitionIsInvalid_shouldReturnConflict() throws Exception {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.ACTIVE, OWNER_ID);
        Branch branch = givenBranch(merchant, BranchStatus.CLOSED);

        // Act & Assert
        mockMvc.perform(patch(API_BRANCHES + "/" + branch.getId() + "/status")
                        .with(authenticatedAs(OWNER_ID, ROLE_OWNER))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(statusBody(BranchStatus.OPEN)))
                .andExpect(status().isConflict())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.detail").value(
                        "Cannot change branch status from CLOSED to OPEN: " + branch.getId()));
        assertThat(outboxEvents()).isEmpty();
    }

    @Test
    void updateBranchStatus_whenReopeningSuspendedMerchant_shouldReturnConflict() throws Exception {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.SUSPENDED, OWNER_ID);
        Branch branch = givenBranch(merchant, BranchStatus.TEMPORARILY_CLOSED);

        // Act & Assert
        mockMvc.perform(patch(API_BRANCHES + "/" + branch.getId() + "/status")
                        .with(authenticatedAs(OWNER_ID, ROLE_OWNER))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(statusBody(BranchStatus.OPEN)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value(
                        "Merchant is not active in status SUSPENDED: " + merchant.getId()));
        assertThat(branchState(branch.getId()).getStatus()).isEqualTo(BranchStatus.TEMPORARILY_CLOSED);
    }

    @Test
    void updateBranchStatus_whenStaffNotAssignedToBranch_shouldReturnForbidden() throws Exception {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.ACTIVE, OWNER_ID);
        Branch branch = givenBranch(merchant, BranchStatus.OPEN);

        // Act & Assert
        mockMvc.perform(patch(API_BRANCHES + "/" + branch.getId() + "/status")
                        .with(authenticatedAs(STAFF_ID, ROLE_STAFF))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(statusBody(BranchStatus.TEMPORARILY_CLOSED)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.detail").value("Access to branch denied " + branch.getId()));
    }

    @Test
    void updateBranchStatus_whenBranchNotFound_shouldReturnNotFound() throws Exception {
        // Arrange
        UUID branchId = UUID.randomUUID();

        // Act & Assert
        mockMvc.perform(patch(API_BRANCHES + "/" + branchId + "/status")
                        .with(authenticatedAs(OWNER_ID, ROLE_OWNER))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(statusBody(BranchStatus.TEMPORARILY_CLOSED)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.detail").value("Branch not found " + branchId));
    }

    @ParameterizedTest
    @ValueSource(strings = {"{}", "{\"status\":null}"})
    void updateBranchStatus_whenStatusIsMissing_shouldReturnBadRequest(String body) throws Exception {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.ACTIVE, OWNER_ID);
        Branch branch = givenBranch(merchant, BranchStatus.OPEN);

        // Act & Assert
        mockMvc.perform(patch(API_BRANCHES + "/" + branch.getId() + "/status")
                        .with(authenticatedAs(OWNER_ID, ROLE_OWNER))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.detail").value("Validation failed"))
                .andExpect(jsonPath("$.errors.status").exists());
        assertThat(branchState(branch.getId()).getStatus()).isEqualTo(BranchStatus.OPEN);
        assertThat(outboxEvents()).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"{\"status\":\"UNKNOWN\"}", "{"})
    void updateBranchStatus_whenRequestBodyIsNotReadable_shouldReturnBadRequest(String body) throws Exception {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.ACTIVE, OWNER_ID);
        Branch branch = givenBranch(merchant, BranchStatus.OPEN);

        // Act & Assert
        mockMvc.perform(patch(API_BRANCHES + "/" + branch.getId() + "/status")
                        .with(authenticatedAs(OWNER_ID, ROLE_OWNER))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));
    }

    @Test
    void updateBranchStatus_whenBranchIdIsInvalid_shouldReturnBadRequest() throws Exception {
        // Act & Assert
        mockMvc.perform(patch(API_BRANCHES + "/not-a-uuid/status")
                        .with(authenticatedAs(OWNER_ID, ROLE_OWNER))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(statusBody(BranchStatus.OPEN)))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));
    }

    // closeBranch

    @ParameterizedTest
    @EnumSource(value = BranchStatus.class, names = {"OPEN", "TEMPORARILY_CLOSED"})
    void closeBranch_whenBranchIsNotClosed_shouldCloseAndPublishEvent(BranchStatus source) throws Exception {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.ACTIVE, OWNER_ID);
        Branch branch = givenBranch(merchant, source);

        // Act & Assert
        mockMvc.perform(post(API_BRANCHES + "/" + branch.getId() + "/close")
                        .with(authenticatedAs(OWNER_ID, ROLE_OWNER)))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.status").value(BranchStatus.CLOSED.name()))
                .andExpect(jsonPath("$.openNow").value(false));
        assertThat(branchState(branch.getId()).getStatus()).isEqualTo(BranchStatus.CLOSED);
        assertBranchEvent(singleBranchEvent(), branch.getId(), merchant.getId(), BranchStatus.CLOSED);
    }

    @Test
    void closeBranch_whenBranchAlreadyClosed_shouldReturnNoOpWithoutEvent() throws Exception {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.ACTIVE, OWNER_ID);
        Branch branch = givenBranch(merchant, BranchStatus.CLOSED);

        // Act & Assert
        mockMvc.perform(post(API_BRANCHES + "/" + branch.getId() + "/close")
                        .with(authenticatedAs(OWNER_ID, ROLE_OWNER)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value(BranchStatus.CLOSED.name()));
        assertThat(outboxEvents()).isEmpty();
    }

    @Test
    void closeBranch_whenMerchantSuspended_shouldStillCloseBranch() throws Exception {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.SUSPENDED, OWNER_ID);
        Branch branch = givenBranch(merchant, BranchStatus.OPEN);

        // Act & Assert
        mockMvc.perform(post(API_BRANCHES + "/" + branch.getId() + "/close")
                        .with(authenticatedAs(OWNER_ID, ROLE_OWNER)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value(BranchStatus.CLOSED.name()));
    }

    @Test
    void closeBranch_whenBranchNotFound_shouldReturnNotFound() throws Exception {
        // Arrange
        UUID branchId = UUID.randomUUID();

        // Act & Assert
        mockMvc.perform(post(API_BRANCHES + "/" + branchId + "/close")
                        .with(authenticatedAs(OWNER_ID, ROLE_OWNER)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.detail").value("Branch not found " + branchId));
    }

    @Test
    void closeBranch_whenCallerIsNotOwner_shouldReturnForbidden() throws Exception {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.ACTIVE, OWNER_ID);
        Branch branch = givenBranch(merchant, BranchStatus.OPEN);

        // Act & Assert
        mockMvc.perform(post(API_BRANCHES + "/" + branch.getId() + "/close")
                        .with(authenticatedAs(OTHER_OWNER_ID, ROLE_OWNER)))
                .andExpect(status().isForbidden())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.detail").value("Access to branch denied " + branch.getId()));
        assertThat(branchState(branch.getId()).getStatus()).isEqualTo(BranchStatus.OPEN);
        assertThat(outboxEvents()).isEmpty();
    }

    @Test
    void closeBranch_whenBranchIdIsInvalid_shouldReturnBadRequest() throws Exception {
        // Act & Assert
        mockMvc.perform(post(API_BRANCHES + "/not-a-uuid/close")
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
                .jwt(builder -> {
                    builder.subject(OTHER_USER_ID.toString());
                    if (role == null) {
                        builder.claim("realm_access", Map.of("roles", List.of()));
                    } else {
                        builder.claim("realm_access", Map.of("roles", List.of(role)));
                    }
                })
                .authorities(new KeycloakJwtConverter());
    }

    private static Stream<Arguments> protectedRequests() {
        return Stream.of(
                Arguments.of("GET", API_MERCHANTS + "/{merchantId}/branches", null),
                Arguments.of("POST", API_MERCHANTS + "/{merchantId}/branches", CREATE_BODY),
                Arguments.of("GET", API_BRANCHES + "/mine", null),
                Arguments.of("GET", API_BRANCHES + "/{branchId}", null),
                Arguments.of("PUT", API_BRANCHES + "/{branchId}", UPDATE_BODY),
                Arguments.of("PATCH", API_BRANCHES + "/{branchId}/status",
                        statusBody(BranchStatus.TEMPORARILY_CLOSED)),
                Arguments.of("POST", API_BRANCHES + "/{branchId}/close", null));
    }

    private static Stream<Arguments> ownerOnlyForbiddenRequests() {
        List<RequestSpec> requests = List.of(
                new RequestSpec("POST", API_MERCHANTS + "/{merchantId}/branches", CREATE_BODY),
                new RequestSpec("PUT", API_BRANCHES + "/{branchId}", UPDATE_BODY),
                new RequestSpec("POST", API_BRANCHES + "/{branchId}/close", null));
        List<String> forbiddenRoles = Arrays.asList(
                ROLE_CUSTOMER, ROLE_STAFF, ROLE_ADMIN, ROLE_UNKNOWN, null);
        return requests.stream()
                .flatMap(spec -> forbiddenRoles.stream()
                        .map(role -> Arguments.of(spec.method(), spec.path(), spec.body(), role)));
    }

    private static Stream<Arguments> statusUpdateForbiddenRoles() {
        return Stream.of(
                Arguments.of(ROLE_CUSTOMER),
                Arguments.of(ROLE_ADMIN),
                Arguments.of(ROLE_UNKNOWN),
                Arguments.of((String) null));
    }

    private static Stream<Arguments> readEndpointsWhenViewerHasForbiddenRole() {
        return Stream.of(
                Arguments.of(API_MERCHANTS + "/{merchantId}/branches", ROLE_UNKNOWN),
                Arguments.of(API_MERCHANTS + "/{merchantId}/branches", null),
                Arguments.of(API_BRANCHES + "/{branchId}", ROLE_UNKNOWN),
                Arguments.of(API_BRANCHES + "/{branchId}", null));
    }

    private static Stream<Arguments> readEndpointsWhenViewerHasAllowedRole() {
        return Stream.of(
                Arguments.of(API_MERCHANTS + "/{merchantId}/branches", ROLE_CUSTOMER),
                Arguments.of(API_MERCHANTS + "/{merchantId}/branches", ROLE_STAFF),
                Arguments.of(API_MERCHANTS + "/{merchantId}/branches", ROLE_OWNER),
                Arguments.of(API_MERCHANTS + "/{merchantId}/branches", ROLE_ADMIN),
                Arguments.of(API_BRANCHES + "/{branchId}", ROLE_CUSTOMER),
                Arguments.of(API_BRANCHES + "/{branchId}", ROLE_STAFF),
                Arguments.of(API_BRANCHES + "/{branchId}", ROLE_OWNER),
                Arguments.of(API_BRANCHES + "/{branchId}", ROLE_ADMIN));
    }

    private static Stream<Arguments> invalidCreateRequests() {
        return Stream.of(
                Arguments.of("""
                        {
                          "address": " ",
                          "latitude": 41.311,
                          "longitude": 69.24,
                          "open24x7": true
                        }
                        """, "address"),
                Arguments.of("""
                        {
                          "address": "Amir Temur 1",
                          "latitude": 91.0,
                          "longitude": 69.24,
                          "open24x7": true
                        }
                        """, "latitude"),
                Arguments.of("""
                        {
                          "address": "Amir Temur 1",
                          "latitude": 41.311,
                          "longitude": -181.0,
                          "open24x7": true
                        }
                        """, "longitude"),
                Arguments.of("""
                        {
                          "address": "Amir Temur 1",
                          "latitude": 41.311,
                          "longitude": 69.24,
                          "timezone": "+05:00",
                          "open24x7": true
                        }
                        """, "timezone"),
                Arguments.of("""
                        {
                          "address": "Amir Temur 1",
                          "latitude": 41.311,
                          "longitude": 69.24,
                          "open24x7": true,
                          "openingHours": [
                            {"dayOfWeek": "MONDAY", "opensAt": "08:00:00", "closesAt": "10:00:00"}
                          ]
                        }
                        """, "scheduleConsistent"),
                Arguments.of("""
                        {
                          "address": "Amir Temur 1",
                          "latitude": 41.311,
                          "longitude": 69.24,
                          "open24x7": false,
                          "openingHours": [
                            {"dayOfWeek": "MONDAY", "opensAt": "08:00:00", "closesAt": "12:00:00"},
                            {"dayOfWeek": "MONDAY", "opensAt": "11:00:00", "closesAt": "13:00:00"}
                          ]
                        }
                        """, "openingHours"),
                Arguments.of("""
                        {
                          "address": "Amir Temur 1",
                          "latitude": 41.311,
                          "longitude": 69.24,
                          "open24x7": false,
                          "openingHours": [
                            {"dayOfWeek": "MONDAY", "opensAt": "08:00:00", "closesAt": "09:00:00"},
                            {"dayOfWeek": "MONDAY", "opensAt": "09:00:00", "closesAt": "10:00:00"},
                            {"dayOfWeek": "MONDAY", "opensAt": "10:00:00", "closesAt": "11:00:00"},
                            {"dayOfWeek": "MONDAY", "opensAt": "11:00:00", "closesAt": "12:00:00"}
                          ]
                        }
                        """, "openingHours"));
    }

    private static Stream<Arguments> invalidUpdateRequests() {
        return Stream.of(
                Arguments.of("""
                        {
                          "address": " ",
                          "latitude": 41.311,
                          "longitude": 69.24,
                          "timezone": "Asia/Tashkent",
                          "open24x7": true
                        }
                        """, "address"),
                Arguments.of("""
                        {
                          "address": "Updated address",
                          "latitude": 91.0,
                          "longitude": 69.24,
                          "timezone": "Asia/Tashkent",
                          "open24x7": true
                        }
                        """, "latitude"),
                Arguments.of("""
                        {
                          "address": "Updated address",
                          "latitude": 41.311,
                          "longitude": 69.24,
                          "timezone": "UNKNOWN",
                          "open24x7": true
                        }
                        """, "timezone"),
                Arguments.of("""
                        {
                          "address": "Updated address",
                          "latitude": 41.311,
                          "longitude": 69.24,
                          "timezone": "Asia/Tashkent",
                          "open24x7": true,
                          "openingHours": [
                            {"dayOfWeek": "MONDAY", "opensAt": "08:00:00", "closesAt": "10:00:00"}
                          ]
                        }
                        """, "scheduleConsistent"),
                Arguments.of("""
                        {
                          "address": "Updated address",
                          "latitude": 41.311,
                          "longitude": 69.24,
                          "timezone": "Asia/Tashkent",
                          "open24x7": false,
                          "openingHours": [
                            {"dayOfWeek": "MONDAY", "opensAt": "08:00:00", "closesAt": "12:00:00"},
                            {"dayOfWeek": "MONDAY", "opensAt": "11:00:00", "closesAt": "13:00:00"}
                          ]
                        }
                        """, "openingHours"));
    }

    private static String resolvePath(String pathTemplate, UUID merchantId, UUID branchId) {
        return pathTemplate
                .replace("{merchantId}", merchantId.toString())
                .replace("{branchId}", branchId.toString());
    }

    private static MockHttpServletRequestBuilder buildRequest(String method, String path, String body) {
        MockHttpServletRequestBuilder requestBuilder = request(HttpMethod.valueOf(method), path);
        if (body != null) {
            requestBuilder.contentType(MediaType.APPLICATION_JSON).content(body);
        }
        return requestBuilder;
    }

    private static String statusBody(BranchStatus status) {
        return """
                {"status":"%s"}
                """.formatted(status.name());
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
        return givenBranch(
                merchant, status, BRANCH_ADDRESS, Branch.DEFAULT_TIMEZONE, false, List.of());
    }

    private Branch givenBranch(
            Merchant merchant,
            BranchStatus status,
            String address,
            String timezone,
            boolean open24x7,
            List<OpeningHours> openingHours) {
        return Objects.requireNonNull(transactionTemplate.execute(tx -> {
            Branch branch = new Branch();
            branch.setMerchant(merchantRepository.findById(merchant.getId()).orElseThrow());
            branch.setAddress(address);
            branch.setLatitude(LATITUDE);
            branch.setLongitude(LONGITUDE);
            branch.setTimezone(timezone);
            branch.setOpen24x7(open24x7);
            branch.setOpeningHours(openingHours);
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

    private void setCreatedAt(UUID branchId, Instant createdAt) {
        jdbcTemplate.update(
                "update branch set created_at = ? where id = ?",
                Timestamp.from(createdAt),
                branchId);
    }

    private Branch branchState(UUID branchId) {
        return Objects.requireNonNull(transactionTemplate.execute(tx ->
                branchRepository.findById(branchId).orElseThrow()));
    }

    private void assertBranchUnchanged(UUID branchId, String expectedAddress) {
        Branch stored = branchState(branchId);
        assertThat(stored.getAddress()).isEqualTo(expectedAddress);
    }

    private void assertNoBranchesOrEvents(UUID merchantId) {
        List<Branch> branches = Objects.requireNonNull(transactionTemplate.execute(tx ->
                branchRepository.findAllByMerchantIdAndStatusIn(
                        merchantId,
                        List.of(BranchStatus.OPEN, BranchStatus.TEMPORARILY_CLOSED, BranchStatus.CLOSED))));
        assertThat(branches).isEmpty();
        assertThat(outboxEvents()).isEmpty();
    }

    private List<OutboxEvent> outboxEvents() {
        return Objects.requireNonNull(transactionTemplate.execute(tx -> outboxEventRepository.findAll()));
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
        Branch stored = branchState(branchId);
        assertThat(event.getAggregateType()).isEqualTo("merchant");
        assertThat(event.getAggregateId()).isEqualTo(merchantId);
        assertThat(event.getPayload().get("branchId").asString()).isEqualTo(branchId.toString());
        assertThat(event.getPayload().get("merchantId").asString()).isEqualTo(merchantId.toString());
        assertThat(event.getPayload().get("status").asString()).isEqualTo(status.name());
        assertThat(event.getPayload().get("address").asString()).isEqualTo(stored.getAddress());
        assertThat(event.getPayload().get("timezone").asString()).isEqualTo(stored.getTimezone());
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
