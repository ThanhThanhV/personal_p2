package com.xdp.inv.service.pos;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.xdp.scm_inv.sdk.dto.pos.PosEventMessage;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Service;

/**
 * Producer service gửi POS events lên Kafka.
 *
 * Kiến trúc: 1 topic duy nhất "erp.pos.do.event"
 * Mỗi consumer service (scm-inv, invoice, accounting, bom) dùng consumer group riêng
 * → đảm bảo TẤT CẢ service đều nhận được message, kể cả khi restart.
 */
@Slf4j
@RequiredArgsConstructor
@Service
public class DoProducerService {

    private final KafkaTemplate<String, byte[]> kafkaTemplate;
    private final ObjectMapper objectMapper;

    @Value("${nspace.sync-handler.topic-sync.pos.do:erp.pos.do.event}")
    private String topic;

    public void send(PosEventMessage message) throws JsonProcessingException {
        com.xdp.kafka.dto.EventRequest<PosEventMessage> eventRequest = new com.xdp.kafka.dto.EventRequest<>();
        eventRequest.setCompanyId(message.getCompanyId());
        eventRequest.setEvent("PosDoEvent");
        eventRequest.setPayload(message);

        byte[] payload = objectMapper.writeValueAsBytes(eventRequest);
        String key = (message.getPayloads() != null && !message.getPayloads().isEmpty())
                ? message.getPayloads().get(0).getBillId()
                : null;

        log.info("---> DoProducerService.send() ---> topic={}, event={}, traceId={}, billId={}",
                topic,
                eventRequest.getEvent(),
                message.getTraceId(),
                key
        );

        // 4 con service dùng topic này (inv-service, invoice-service, accounting-service, co-service)
        if (key != null) {
            kafkaTemplate.send(topic, key, payload);
        } else {
            kafkaTemplate.send(topic, payload);
        }
    }
}
