package com.fudly.merchant.integration.shared.outbox;

import com.fudly.common.merchant.BranchStatus;
import com.fudly.common.merchant.BranchUpsertedEvent;
import com.fudly.common.merchant.MerchantEventType;
import com.fudly.common.merchant.MerchantStatus;
import com.fudly.common.merchant.MerchantUpsertedEvent;
import com.fudly.common.merchant.OpeningHoursPayload;
import com.fudly.merchant.integration.IntegrationTestBase;
import com.fudly.merchant.shared.outbox.OutboxEvent;
import com.fudly.merchant.shared.outbox.OutboxEventPublisher;
import com.fudly.merchant.shared.outbox.OutboxEventRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;

import java.time.DayOfWeek;
import java.time.LocalTime;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class OutboxEventPublisherIT extends IntegrationTestBase {
    private static final String MERCHANT_STREAM = "merchant";

    @Autowired
    private OutboxEventPublisher outboxEventPublisher;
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
    void publish_whenMerchantUpsertedEvent_shouldPersistMerchantOutboxRow() {
        // Arrange
        UUID merchantId = UUID.randomUUID();
        MerchantUpsertedEvent event = new MerchantUpsertedEvent(
                merchantId, "Fudly Coffee", MerchantStatus.ACTIVE);

        // Act
        outboxEventPublisher.publish(event);

        // Assert
        List<OutboxEvent> events = outboxEvents();
        assertThat(events).hasSize(1);
        OutboxEvent stored = events.getFirst();
        assertThat(stored.getId()).isNotNull();
        assertThat(stored.getAggregateType()).isEqualTo(MERCHANT_STREAM);
        assertThat(stored.getAggregateId()).isEqualTo(merchantId);
        assertThat(stored.getEventType()).isEqualTo(MerchantEventType.MERCHANT_UPSERTED.value());
        assertThat(stored.getCreatedAt()).isNotNull();

        JsonNode payload = stored.getPayload();
        assertThat(payload.get("merchantId").asString()).isEqualTo(merchantId.toString());
        assertThat(payload.get("name").asString()).isEqualTo("Fudly Coffee");
        assertThat(payload.get("status").asString()).isEqualTo(MerchantStatus.ACTIVE.name());
    }

    @Test
    void publish_whenBranchUpsertedEvent_shouldPersistBranchOutboxRow() {
        // Arrange
        UUID branchId = UUID.randomUUID();
        UUID merchantId = UUID.randomUUID();
        BranchUpsertedEvent event = new BranchUpsertedEvent(
                branchId,
                merchantId,
                "Amir Temur 1",
                41.311,
                69.24,
                "Asia/Tashkent",
                false,
                List.of(new OpeningHoursPayload(DayOfWeek.MONDAY, LocalTime.of(8, 0), LocalTime.of(18, 0))),
                BranchStatus.OPEN);

        // Act
        outboxEventPublisher.publish(event);

        // Assert
        List<OutboxEvent> events = outboxEvents();
        assertThat(events).hasSize(1);
        OutboxEvent stored = events.getFirst();
        assertThat(stored.getId()).isNotNull();
        assertThat(stored.getAggregateType()).isEqualTo(MERCHANT_STREAM);
        assertThat(stored.getAggregateId()).isEqualTo(merchantId);
        assertThat(stored.getEventType()).isEqualTo(MerchantEventType.BRANCH_UPSERTED.value());
        assertThat(stored.getCreatedAt()).isNotNull();

        JsonNode payload = stored.getPayload();
        assertThat(payload.get("branchId").asString()).isEqualTo(branchId.toString());
        assertThat(payload.get("merchantId").asString()).isEqualTo(merchantId.toString());
        assertThat(payload.get("address").asString()).isEqualTo("Amir Temur 1");
        assertThat(payload.get("latitude").asDouble()).isEqualTo(41.311);
        assertThat(payload.get("longitude").asDouble()).isEqualTo(69.24);
        assertThat(payload.get("timezone").asString()).isEqualTo("Asia/Tashkent");
        assertThat(payload.get("open24x7").asBoolean()).isFalse();
        assertThat(payload.get("status").asString()).isEqualTo(BranchStatus.OPEN.name());
        assertThat(payload.get("openingHours").size()).isEqualTo(1);
        JsonNode interval = payload.get("openingHours").get(0);
        assertThat(interval.get("dayOfWeek").asString()).isEqualTo("MONDAY");
        assertThat(interval.get("opensAt").asString()).isEqualTo("08:00:00");
        assertThat(interval.get("closesAt").asString()).isEqualTo("18:00:00");
    }

    @Test
    void publish_whenCalledInsideRolledBackTransaction_shouldNotPersistRow() {
        // Arrange
        MerchantUpsertedEvent event = new MerchantUpsertedEvent(
                UUID.randomUUID(), "Rolled Back", MerchantStatus.ACTIVE);

        // Act & Assert
        assertThatThrownBy(() -> transactionTemplate.executeWithoutResult(tx -> {
            outboxEventPublisher.publish(event);
            throw new IllegalStateException("rollback");
        })).isInstanceOf(IllegalStateException.class);
        assertThat(outboxEvents()).isEmpty();
    }

    @Test
    void publish_whenBothEventTypesPublished_shouldPersistRowsWithDifferentTypes() {
        // Arrange
        UUID merchantId = UUID.randomUUID();
        MerchantUpsertedEvent merchantEvent = new MerchantUpsertedEvent(
                merchantId, "Fudly Coffee", MerchantStatus.ACTIVE);
        BranchUpsertedEvent branchEvent = new BranchUpsertedEvent(
                UUID.randomUUID(),
                merchantId,
                "Amir Temur 1",
                41.311,
                69.24,
                "Asia/Tashkent",
                true,
                List.of(),
                BranchStatus.OPEN);

        // Act
        outboxEventPublisher.publish(merchantEvent);
        outboxEventPublisher.publish(branchEvent);

        // Assert
        List<OutboxEvent> events = outboxEvents();
        assertThat(events).hasSize(2);
        assertThat(events).extracting(OutboxEvent::getEventType)
                .containsExactlyInAnyOrder(
                        MerchantEventType.MERCHANT_UPSERTED.value(),
                        MerchantEventType.BRANCH_UPSERTED.value());
        assertThat(events).allSatisfy(event -> {
            assertThat(event.getAggregateType()).isEqualTo(MERCHANT_STREAM);
            assertThat(event.getAggregateId()).isEqualTo(merchantId);
        });
    }

    private List<OutboxEvent> outboxEvents() {
        return Objects.requireNonNull(transactionTemplate.execute(tx -> outboxEventRepository.findAll()));
    }

    private void cleanDatabase() {
        transactionTemplate.executeWithoutResult(tx -> outboxEventRepository.deleteAll());
    }
}
