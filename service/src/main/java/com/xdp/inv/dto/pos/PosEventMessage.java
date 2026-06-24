package com.xdp.inv.dto.pos;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.*;
import lombok.experimental.FieldDefaults;

import java.time.Instant;
import java.util.UUID;

/**
 * Object dùng chung để gửi/nhận qua Kafka cho luồng POS.
 *
 * Producer (scm-inv-service) gửi lên topic erp.pos.do.event.
 * Consumer (scm-inv, invoice, accounting, bom) đều subscribe cùng topic
 * nhưng dùng consumer group riêng biệt → mỗi service nhận đủ message.
 *
 * Payload dùng DoHeaderDTO (đã bao gồm cả details + payment)
 * → có thể share sang các service khác (invoice, accounting, bom).
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
@FieldDefaults(level = AccessLevel.PRIVATE)
public class PosEventMessage {

    // ===================== Metadata =====================

    /** Loại sự kiện: CREATE | CANCEL */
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
     * DTO phiếu DO từ POS — bao gồm đầy đủ:
     *   - header info (billId, customerId, deliDate, ...)
     *   - details: List<DoDetailsDTO>  (chi tiết hàng hóa)
     *   - payment: List<DoPaymentDTO>  (thông tin thanh toán)
     *
     * Dùng DTO thay vì Model để có thể share sang các service khác
     * (invoice-service, accounting-service, bom-service).
     */
    DoHeaderDTO payload;

    // ===================== Retry flags =====================

    /** Các cờ xác định luồng nào cần xử lý (mặc định true cho tất cả) */
    @Builder.Default
    boolean warehouse = true;

    @Builder.Default
    boolean invoice = true;

    @Builder.Default
    boolean payment = true;

    @Builder.Default
    boolean bom = true;

    // ===================== Factory methods =====================

    public static PosEventMessage ofCreate(Long companyId, String userId, DoHeaderDTO payload) {
        return PosEventMessage.builder()
                .event(PosEventConstants.EVENT_CREATE)
                .companyId(companyId)
                .userId(userId)
                .payload(payload)
                .build();
    }

    public static PosEventMessage ofRetry(Long companyId, String userId, DoHeaderDTO payload, boolean warehouse, boolean invoice, boolean payment, boolean bom) {
        return PosEventMessage.builder()
                .event(PosEventConstants.EVENT_CREATE)
                .companyId(companyId)
                .userId(userId)
                .payload(payload)
                .warehouse(warehouse)
                .invoice(invoice)
                .payment(payment)
                .bom(bom)
                .build();
    }

    public static PosEventMessage ofCancel(Long companyId, String userId, DoHeaderDTO payload) {
        return PosEventMessage.builder()
                .event(PosEventConstants.EVENT_CANCEL)
                .companyId(companyId)
                .userId(userId)
                .payload(payload)
                .build();
    }
}
