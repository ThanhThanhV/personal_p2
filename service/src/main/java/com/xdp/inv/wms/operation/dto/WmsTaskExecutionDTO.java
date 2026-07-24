package com.xdp.inv.wms.operation.dto;

import com.xdp.inv.wms.operation.model.WmsTaskLine;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.*;
import lombok.experimental.FieldDefaults;

import java.math.BigDecimal;
import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "WMS Warehouse Task Line Execution Confirmation Request")
@FieldDefaults(level = AccessLevel.PRIVATE)
public class WmsTaskExecutionDTO {

    /**
     * Tạo dữ liệu thực thi theo đúng số lượng kế hoạch của một dòng task.
     * Dùng khi bắt đầu task và cần chạy bước kiểm tra trước xử lý.
     */
    public static WmsTaskExecutionDTO planned(WmsTaskLine line) {
        return WmsTaskExecutionDTO.builder()
                .taskLineId(line.getId())
                .actualQuantity(line.getQuantity())
                .build();
    }

    @Schema(description = "WMS Task Line Line ID", example = "1002300100", required = true)
    Long taskLineId;

    @Schema(description = "Actual location scanned/used by operator", example = "LOC-ZONE-A-RACK-01-BIN-03", required = true)
    String actualLocationCode;

    @Schema(description = "Mã lô thực tế được lấy khi picking", example = "LOT-2026-0001")
    String actualLotCode;

    @Schema(description = "Mã vị trí staging/outbound đích, để trống khi chạy CONFIRM_ONLY", example = "STAGING-OUT-01")
    String toLocationCode;

    @Schema(description = "Actual quantity physically moved", example = "100.00", required = true)
    BigDecimal actualQuantity;

    @Schema(description = "Operator comments/reasons if discrepancy occurs", example = "Placed in adjacent bin due to space limit")
    String comments;

    @Schema(description = "Khóa chống ghi nhận trùng một lần quét PDA", example = "PDA-01-20260724-000001")
    String idempotencyKey;

    @Schema(description = "Danh sách serial thực tế được picking", example = "[\"SERIAL-001\", \"SERIAL-002\"]")
    List<String> serialNumbers;

    @Schema(description = "Danh sách handling unit thực tế được picking", example = "[\"HU-0001\"]")
    List<String> handlingUnitCodes;
}
