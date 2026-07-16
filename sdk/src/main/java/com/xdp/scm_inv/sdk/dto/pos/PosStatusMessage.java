package com.xdp.scm_inv.sdk.dto.pos;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.*;
import lombok.experimental.FieldDefaults;

/**
 * DTO dùng để truyền kết quả xử lý từ các service (invoice, accounting, bom)
 * về scm-inv-service qua Kafka topic erp.pos.status.update.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
@FieldDefaults(level = AccessLevel.PRIVATE)
public class PosStatusMessage {

    Long companyId;
    String billId;

    /** Luồng tích hợp bị ảnh hưởng: WAREHOUSE | INVOICE | PAYMENT | BOM */
    DoField field;

    /** Trạng thái: SUCCESS | ERROR | CANCELLED */
    String status;

    /** Thông báo lỗi (nếu có) */
    String errorMessage;
}
