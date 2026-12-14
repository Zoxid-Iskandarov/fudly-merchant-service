package com.fudly.merchant.shared.outbox;

import com.fudly.common.merchant.BranchUpsertedEvent;
import com.fudly.common.merchant.MerchantEventType;
import com.fudly.common.merchant.MerchantUpsertedEvent;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.util.UUID;

@Component
@RequiredArgsConstructor
public class OutboxEventPublisher {
    private static final String MERCHANT_STREAM = "merchant";

    private final OutboxEventRepository outboxEventRepository;
    private final ObjectMapper objectMapper;

    public void publish(MerchantUpsertedEvent event) {
        save(MerchantEventType.MERCHANT_UPSERTED, event, event.merchantId());
    }

    public void publish(BranchUpsertedEvent event) {
        save(MerchantEventType.BRANCH_UPSERTED, event, event.merchantId());
    }

    private void save(MerchantEventType type, Object event, UUID merchantId) {
        OutboxEvent outboxEvent = new OutboxEvent();
        outboxEvent.setAggregateType(MERCHANT_STREAM);
        outboxEvent.setAggregateId(merchantId);
        outboxEvent.setEventType(type.value());
        outboxEvent.setPayload(objectMapper.convertValue(event, JsonNode.class));

        outboxEventRepository.save(outboxEvent);
    }
}
