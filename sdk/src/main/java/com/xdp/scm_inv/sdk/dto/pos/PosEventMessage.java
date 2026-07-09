package com.xdp.scm_inv.sdk.dto.pos;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.*;
import lombok.experimental.FieldDefaults;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Object dùng chung để gửi/nhận qua Kafka cho luồng POS.
 *
 * Producer (scm-inv-service) gửi lên topic erp.pos.do.event.
 * Consumer (scm-inv, invoice, accounting, bom) đều subscribe cùng topic
 * nhưng dùng consumer group riêng biệt → mỗi service nhận đủ message.
 *
 * Payload dùng List<DoHeaderDTO> (batch) — hỗ trợ cả approve batch và retry single.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
@FieldDefaults(level = AccessLevel.PRIVATE)
public class PosEventMessage {

    // ===================== Metadata =====================

    /** Loại sự kiện: CREATE | CANCEL | SYNC_INVOICE */
    String event;

    /** Nguồn phát sinh event, mặc định "POS" */
    @Builder.Default
    String source = "POS";

    /** UUID để trace log xuyên service */
    @Builder.Default
    String traceId = UUID.randomUUID().toString();

    /** Thời điểm phát sinh event */
    @Builder.Default
    Instant eventTime = Instant.now();

    /** Company ID */
    Long companyId;

    /** User ID */
    String userId;

    // ===================== Payload =====================

    /**
     * Danh sách DoHeaderDTO (batch) — bao gồm đầy đủ:
     *   - header info (billId, customerId, deliDate, ...)
     *   - details: List<DoDetailsDTO>  (chi tiết hàng hóa)
     *   - payment: List<DoPaymentDTO>  (thông tin thanh toán)
     *   - status fields: warehouseStatus, invoiceStatus, paymentStatus, bomStatus
     *
     * Approve batch: nhiều item.
     * Retry single: 1 item (wrap vào list).
     * Cancel: 1 item.
     */
    List<DoHeaderDTO> payloads;

    // ===================== Factory methods =====================

    public static PosEventMessage ofCreate(Long companyId, String userId, List<DoHeaderDTO> payloads) {
        return PosEventMessage.builder()
                .event(PosEventConstants.EVENT_CREATE)
                .companyId(companyId)
                .userId(userId)
                .payloads(payloads)
                .build();
    }

    public static PosEventMessage ofCancel(Long companyId, String userId, DoHeaderDTO payload) {
        return PosEventMessage.builder()
                .event(PosEventConstants.EVENT_CANCEL)
                .companyId(companyId)
                .userId(userId)
                .payloads(List.of(payload))
                .build();
    }

    public static PosEventMessage ofRetry(Long companyId, String userId, DoHeaderDTO payload) {
        return PosEventMessage.builder()
                .event(PosEventConstants.EVENT_CREATE)
                .companyId(companyId)
                .userId(userId)
                .payloads(List.of(payload))
                .build();
    }

    public static PosEventMessage ofSyncInvoice(Long companyId, String userId, DoHeaderDTO payload) {
        return PosEventMessage.builder()
                .event(PosEventConstants.SYNC_INVOICE)
                .companyId(companyId)
                .userId(userId)
                .payloads(List.of(payload))
                .build();
    }
}
