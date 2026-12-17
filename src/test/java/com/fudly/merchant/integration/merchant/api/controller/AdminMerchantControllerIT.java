package com.fudly.merchant.integration.merchant.api.controller;

import com.fudly.merchant.branch.domain.model.Branch;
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
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class AdminMerchantControllerIT extends IntegrationTestBase {
    private static final String API_ADMIN_MERCHANTS = "/api/v1/admin/merchants";
    private static final String ROLE_CUSTOMER = "CUSTOMER";
    private static final String ROLE_STAFF = "MERCHANT_STAFF";
    private static final String ROLE_OWNER = "MERCHANT_OWNER";
    private static final String ROLE_ADMIN = "ADMIN";
    private static final String ROLE_UNKNOWN = "UNKNOWN_ROLE";
    private static final UUID OWNER_ID = UUID.randomUUID();
    private static final UUID OTHER_USER_ID = UUID.randomUUID();
    private static final String MERCHANT_NAME = "Test Merchant";
    private static final String MERCHANT_DESCRIPTION = "Merchant description";
    private static final String MERCHANT_PHONE = "+998900000000";
    private static final String MERCHANT_EMAIL = "merchant@fudly.test";
    private static final String BRANCH_ADDRESS = "Amir Temur 1";
    private static final String ACTIVE_STATUS_BODY = """
            {"status":"ACTIVE"}
            """;

    @Autowired
    private MockMvc mockMvc;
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
    @MethodSource("forbiddenRequests")
    void adminEndpoints_whenViewerIsNotAdmin_shouldReturnForbidden(
            String method,
            String pathTemplate,
            String body,
            String role) throws Exception {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.ACTIVE, OWNER_ID);
        RequestPostProcessor token = role == null
                ? authenticatedAs(OTHER_USER_ID)
                : authenticatedAs(OTHER_USER_ID, role);
        MockHttpServletRequestBuilder requestBuilder = buildRequest(
                method, resolvePath(pathTemplate, merchant.getId()), body)
                .with(token);

        // Act & Assert
        mockMvc.perform(requestBuilder)
                .andExpect(status().isForbidden())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(403))
                .andExpect(jsonPath("$.title").value("Forbidden"))
                .andExpect(jsonPath("$.detail").value("Access denied"));
    }

    // getMerchants

    @Test
    void getMerchants_whenNoQueryParameters_shouldReturnFirstPageWithDefaultPageable() throws Exception {
        // Arrange
        Merchant pending = givenMerchant(MerchantStatus.PENDING_VERIFICATION, OWNER_ID, "Pending");
        Merchant active = givenMerchant(MerchantStatus.ACTIVE, OWNER_ID, "Active");
        Merchant suspended = givenMerchant(MerchantStatus.SUSPENDED, OWNER_ID, "Suspended");
        Merchant rejected = givenMerchant(MerchantStatus.REJECTED, OWNER_ID, "Rejected");
        Merchant closed = givenMerchant(MerchantStatus.CLOSED, OWNER_ID, "Closed");
        setCreatedAt(pending.getId(), Instant.parse("2026-01-01T10:00:00Z"));
        setCreatedAt(active.getId(), Instant.parse("2026-01-02T10:00:00Z"));
        setCreatedAt(suspended.getId(), Instant.parse("2026-01-03T10:00:00Z"));
        setCreatedAt(rejected.getId(), Instant.parse("2026-01-04T10:00:00Z"));
        setCreatedAt(closed.getId(), Instant.parse("2026-01-05T10:00:00Z"));

        // Act & Assert
        mockMvc.perform(get(API_ADMIN_MERCHANTS)
                        .with(authenticatedAs(OTHER_USER_ID, ROLE_ADMIN)))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.content", hasSize(5)))
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(20))
                .andExpect(jsonPath("$.totalElements").value(5))
                .andExpect(jsonPath("$.totalPages").value(1))
                .andExpect(jsonPath("$.content[0].id").value(closed.getId().toString()))
                .andExpect(jsonPath("$.content[0].name").value("Closed"))
                .andExpect(jsonPath("$.content[0].description").value(MERCHANT_DESCRIPTION))
                .andExpect(jsonPath("$.content[0].phone").value(MERCHANT_PHONE))
                .andExpect(jsonPath("$.content[0].email").value(MERCHANT_EMAIL))
                .andExpect(jsonPath("$.content[0].status").value(MerchantStatus.CLOSED.name()))
                .andExpect(jsonPath("$.content[4].id").value(pending.getId().toString()))
                .andExpect(jsonPath("$.content[4].status").value(MerchantStatus.PENDING_VERIFICATION.name()));
    }

    @Test
    void getMerchants_whenPageAndSizeProvided_shouldReturnRequestedPage() throws Exception {
        // Arrange
        Merchant oldest = givenMerchant(MerchantStatus.ACTIVE, OWNER_ID, "Oldest");
        Merchant middle = givenMerchant(MerchantStatus.SUSPENDED, OWNER_ID, "Middle");
        Merchant newest = givenMerchant(MerchantStatus.CLOSED, OWNER_ID, "Newest");
        setCreatedAt(oldest.getId(), Instant.parse("2026-01-01T10:00:00Z"));
        setCreatedAt(middle.getId(), Instant.parse("2026-01-02T10:00:00Z"));
        setCreatedAt(newest.getId(), Instant.parse("2026-01-03T10:00:00Z"));

        // Act & Assert
        mockMvc.perform(get(API_ADMIN_MERCHANTS)
                        .param("page", "1")
                        .param("size", "2")
                        .with(authenticatedAs(OTHER_USER_ID, ROLE_ADMIN)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", hasSize(1)))
                .andExpect(jsonPath("$.page").value(1))
                .andExpect(jsonPath("$.size").value(2))
                .andExpect(jsonPath("$.totalElements").value(3))
                .andExpect(jsonPath("$.totalPages").value(2))
                .andExpect(jsonPath("$.content[0].id").value(oldest.getId().toString()));
    }

    @Test
    void getMerchants_whenSortAscProvided_shouldReturnMerchantsInAscendingOrder() throws Exception {
        // Arrange
        Merchant oldest = givenMerchant(MerchantStatus.ACTIVE, OWNER_ID, "Oldest");
        Merchant middle = givenMerchant(MerchantStatus.SUSPENDED, OWNER_ID, "Middle");
        Merchant newest = givenMerchant(MerchantStatus.CLOSED, OWNER_ID, "Newest");
        setCreatedAt(oldest.getId(), Instant.parse("2026-01-01T10:00:00Z"));
        setCreatedAt(middle.getId(), Instant.parse("2026-01-02T10:00:00Z"));
        setCreatedAt(newest.getId(), Instant.parse("2026-01-03T10:00:00Z"));

        // Act & Assert
        mockMvc.perform(get(API_ADMIN_MERCHANTS)
                        .param("sort", "createdAt,asc")
                        .with(authenticatedAs(OTHER_USER_ID, ROLE_ADMIN)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", hasSize(3)))
                .andExpect(jsonPath("$.content[0].id").value(oldest.getId().toString()))
                .andExpect(jsonPath("$.content[1].id").value(middle.getId().toString()))
                .andExpect(jsonPath("$.content[2].id").value(newest.getId().toString()));
    }

    @Test
    void getMerchants_whenStatusFilterProvided_shouldReturnOnlyMatchingMerchants() throws Exception {
        // Arrange
        Merchant firstActive = givenMerchant(MerchantStatus.ACTIVE, OWNER_ID, "First active");
        givenMerchant(MerchantStatus.SUSPENDED, OWNER_ID, "Suspended");
        Merchant secondActive = givenMerchant(MerchantStatus.ACTIVE, OWNER_ID, "Second active");
        givenMerchant(MerchantStatus.REJECTED, OWNER_ID, "Rejected");
        givenMerchant(MerchantStatus.CLOSED, OWNER_ID, "Closed");
        setCreatedAt(firstActive.getId(), Instant.parse("2026-01-01T10:00:00Z"));
        setCreatedAt(secondActive.getId(), Instant.parse("2026-01-02T10:00:00Z"));

        // Act & Assert
        mockMvc.perform(get(API_ADMIN_MERCHANTS)
                        .param("status", MerchantStatus.ACTIVE.name())
                        .with(authenticatedAs(OTHER_USER_ID, ROLE_ADMIN)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", hasSize(2)))
                .andExpect(jsonPath("$.totalElements").value(2))
                .andExpect(jsonPath("$.totalPages").value(1))
                .andExpect(jsonPath("$.content[0].id").value(secondActive.getId().toString()))
                .andExpect(jsonPath("$.content[1].id").value(firstActive.getId().toString()))
                .andExpect(jsonPath("$.content[0].status").value(MerchantStatus.ACTIVE.name()))
                .andExpect(jsonPath("$.content[1].status").value(MerchantStatus.ACTIVE.name()));
    }

    @Test
    void getMerchants_whenStatusFilterIsInvalid_shouldReturnBadRequest() throws Exception {
        // Act & Assert
        mockMvc.perform(get(API_ADMIN_MERCHANTS)
                        .param("status", "UNKNOWN")
                        .with(authenticatedAs(OTHER_USER_ID, ROLE_ADMIN)))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.detail").value("Validation failed"))
                .andExpect(jsonPath("$.errors.status").exists());
    }

    // updateMerchantStatus

    @ParameterizedTest
    @MethodSource("allowedTransitions")
    void updateMerchantStatus_whenTransitionIsAllowed_shouldReturnUpdatedMerchant(
            MerchantStatus source,
            MerchantStatus target) throws Exception {
        // Arrange
        Merchant merchant = givenMerchant(source, OWNER_ID);

        // Act & Assert
        mockMvc.perform(patch(API_ADMIN_MERCHANTS + "/" + merchant.getId() + "/status")
                        .with(authenticatedAs(OTHER_USER_ID, ROLE_ADMIN))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(statusBody(target)))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.id").value(merchant.getId().toString()))
                .andExpect(jsonPath("$.status").value(target.name()));

        assertThat(merchantState(merchant.getId()).getStatus()).isEqualTo(target);
    }

    @Test
    void updateMerchantStatus_whenClosingMerchant_shouldCloseNotTerminalBranches() throws Exception {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.ACTIVE, OWNER_ID);
        Branch openBranch = givenBranch(merchant, BranchStatus.OPEN);
        Branch temporarilyClosedBranch = givenBranch(merchant, BranchStatus.TEMPORARILY_CLOSED);
        Branch closedBranch = givenBranch(merchant, BranchStatus.CLOSED);

        // Act & Assert
        mockMvc.perform(patch(API_ADMIN_MERCHANTS + "/" + merchant.getId() + "/status")
                        .with(authenticatedAs(OTHER_USER_ID, ROLE_ADMIN))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(statusBody(MerchantStatus.CLOSED)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value(MerchantStatus.CLOSED.name()));

        assertThat(merchantState(merchant.getId()).getStatus()).isEqualTo(MerchantStatus.CLOSED);
        assertThat(branchStatus(openBranch.getId())).isEqualTo(BranchStatus.CLOSED);
        assertThat(branchStatus(temporarilyClosedBranch.getId())).isEqualTo(BranchStatus.CLOSED);
        assertThat(branchStatus(closedBranch.getId())).isEqualTo(BranchStatus.CLOSED);
    }

    @Test
    void updateMerchantStatus_whenStatusIsUnchanged_shouldReturnResponseWithoutEventsOrCascade() throws Exception {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.ACTIVE, OWNER_ID);
        Branch branch = givenBranch(merchant, BranchStatus.OPEN);

        // Act & Assert
        mockMvc.perform(patch(API_ADMIN_MERCHANTS + "/" + merchant.getId() + "/status")
                        .with(authenticatedAs(OTHER_USER_ID, ROLE_ADMIN))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(statusBody(MerchantStatus.ACTIVE)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(merchant.getId().toString()))
                .andExpect(jsonPath("$.status").value(MerchantStatus.ACTIVE.name()));

        assertThat(merchantState(merchant.getId()).getStatus()).isEqualTo(MerchantStatus.ACTIVE);
        assertThat(branchStatus(branch.getId())).isEqualTo(BranchStatus.OPEN);
        assertThat(outboxEvents()).isEmpty();
    }

    @ParameterizedTest
    @MethodSource("invalidTransitions")
    void updateMerchantStatus_whenTransitionIsInvalid_shouldReturnConflict(
            MerchantStatus source,
            MerchantStatus target) throws Exception {
        // Arrange
        Merchant merchant = givenMerchant(source, OWNER_ID);

        // Act & Assert
        mockMvc.perform(patch(API_ADMIN_MERCHANTS + "/" + merchant.getId() + "/status")
                        .with(authenticatedAs(OTHER_USER_ID, ROLE_ADMIN))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(statusBody(target)))
                .andExpect(status().isConflict())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(409))
                .andExpect(jsonPath("$.title").value("Conflict"))
                .andExpect(jsonPath("$.detail").value(
                        "Cannot change merchant status from %s to %s: %s".formatted(
                                source, target, merchant.getId())));

        assertThat(merchantState(merchant.getId()).getStatus()).isEqualTo(source);
    }

    @Test
    void updateMerchantStatus_whenMerchantDoesNotExist_shouldReturnNotFound() throws Exception {
        // Arrange
        UUID merchantId = UUID.randomUUID();

        // Act & Assert
        mockMvc.perform(patch(API_ADMIN_MERCHANTS + "/" + merchantId + "/status")
                        .with(authenticatedAs(OTHER_USER_ID, ROLE_ADMIN))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(statusBody(MerchantStatus.ACTIVE)))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.detail").value("Merchant not found " + merchantId));
    }

    @ParameterizedTest
    @ValueSource(strings = {"{}", "{\"status\":null}"})
    void updateMerchantStatus_whenStatusIsMissing_shouldReturnBadRequest(String body) throws Exception {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.ACTIVE, OWNER_ID);

        // Act & Assert
        mockMvc.perform(patch(API_ADMIN_MERCHANTS + "/" + merchant.getId() + "/status")
                        .with(authenticatedAs(OTHER_USER_ID, ROLE_ADMIN))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.detail").value("Validation failed"))
                .andExpect(jsonPath("$.errors.status").exists());

        assertThat(merchantState(merchant.getId()).getStatus()).isEqualTo(MerchantStatus.ACTIVE);
    }

    @ParameterizedTest
    @ValueSource(strings = {"{\"status\":\"UNKNOWN\"}", "{"})
    void updateMerchantStatus_whenRequestBodyIsNotReadable_shouldReturnBadRequest(String body) throws Exception {
        // Arrange
        Merchant merchant = givenMerchant(MerchantStatus.ACTIVE, OWNER_ID);

        // Act & Assert
        mockMvc.perform(patch(API_ADMIN_MERCHANTS + "/" + merchant.getId() + "/status")
                        .with(authenticatedAs(OTHER_USER_ID, ROLE_ADMIN))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(400));
    }

    @Test
    void updateMerchantStatus_whenMerchantIdIsNotUuid_shouldReturnBadRequest() throws Exception {
        // Act & Assert
        mockMvc.perform(patch(API_ADMIN_MERCHANTS + "/not-a-uuid/status")
                        .with(authenticatedAs(OTHER_USER_ID, ROLE_ADMIN))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(ACTIVE_STATUS_BODY))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(400));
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
                Arguments.of("GET", API_ADMIN_MERCHANTS, null),
                Arguments.of("PATCH", API_ADMIN_MERCHANTS + "/%s/status", ACTIVE_STATUS_BODY));
    }

    private static Stream<Arguments> forbiddenRequests() {
        List<RequestSpec> requests = List.of(
                new RequestSpec("GET", API_ADMIN_MERCHANTS, null),
                new RequestSpec("PATCH", API_ADMIN_MERCHANTS + "/%s/status", ACTIVE_STATUS_BODY));
        List<String> forbiddenRoles = Arrays.asList(
                ROLE_CUSTOMER, ROLE_STAFF, ROLE_OWNER, ROLE_UNKNOWN, null);

        return requests.stream()
                .flatMap(spec -> forbiddenRoles.stream()
                        .map(role -> Arguments.of(spec.method(), spec.path(), spec.body(), role)));
    }

    private static Stream<Arguments> allowedTransitions() {
        return Stream.of(
                Arguments.of(MerchantStatus.PENDING_VERIFICATION, MerchantStatus.ACTIVE),
                Arguments.of(MerchantStatus.ACTIVE, MerchantStatus.SUSPENDED),
                Arguments.of(MerchantStatus.SUSPENDED, MerchantStatus.ACTIVE),
                Arguments.of(MerchantStatus.PENDING_VERIFICATION, MerchantStatus.REJECTED),
                Arguments.of(MerchantStatus.PENDING_VERIFICATION, MerchantStatus.CLOSED));
    }

    private static Stream<Arguments> invalidTransitions() {
        return Stream.of(
                Arguments.of(MerchantStatus.ACTIVE, MerchantStatus.REJECTED),
                Arguments.of(MerchantStatus.REJECTED, MerchantStatus.ACTIVE),
                Arguments.of(MerchantStatus.CLOSED, MerchantStatus.ACTIVE),
                Arguments.of(MerchantStatus.PENDING_VERIFICATION, MerchantStatus.SUSPENDED));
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

    private static String statusBody(MerchantStatus status) {
        return """
                {"status":"%s"}
                """.formatted(status.name());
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
