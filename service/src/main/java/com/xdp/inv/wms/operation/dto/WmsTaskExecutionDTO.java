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
@Schema(description = "Dữ liệu xác nhận thực hiện một dòng tác vụ kho WMS")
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

    @Schema(
            description = "ID dòng tác vụ WMS cần thực hiện",
            example = "1002300100",
            requiredMode = Schema.RequiredMode.REQUIRED
    )
    Long taskLineId;

    @Schema(
            description = "Mã vị trí nguồn thực tế nhân viên quét khi thao tác",
            example = "LOC-ZONE-A-RACK-01-BIN-03",
            requiredMode = Schema.RequiredMode.REQUIRED
    )
    String actualLocationCode;

    @Schema(
            description = "Mã lô thực tế được quét khi Picking hoặc TRANSFER; TRANSFER theo item.lotManaged",
            example = "LOT-2026-0001",
            requiredMode = Schema.RequiredMode.REQUIRED
    )
    String actualLotCode;

    @Schema(
            description = "Mã vị trí đích; TRANSFER dùng vị trí nhận, Picking dùng staging hoặc để trống khi CONFIRM_ONLY",
            example = "STAGING-OUT-01"
    )
    String toLocationCode;

    @Schema(
            description = "Số lượng thực tế được lấy hoặc điều chuyển trong lần quét; có thể nhỏ hơn lượng còn lại",
            example = "100.00",
            requiredMode = Schema.RequiredMode.REQUIRED
    )
    BigDecimal actualQuantity;

    @Schema(
            description = "Ghi chú của nhân viên kho khi có chênh lệch",
            example = "Lấy một phần, số lượng còn lại sẽ xử lý ở lượt sau"
    )
    String comments;

    @Schema(
            description = "Khóa chống ghi nhận trùng một lần quét PDA",
            example = "PDA-01-20260724-000001",
            requiredMode = Schema.RequiredMode.REQUIRED
    )
    String idempotencyKey;

    @Schema(
            description = """
                    Danh sách mã SERIAL thực tế được picking. Mỗi mã nhận dạng một đơn vị sản phẩm,
                    không được rỗng, trùng trong request hoặc đã được dùng ở execution PICKED/ISSUED khác.
                    Backend lưu từng mã với codeType=SERIAL để audit và chống hai PDA quét trùng.
                    """,
            example = "[\"SERIAL-001\", \"SERIAL-002\"]"
    )
    List<String> serialNumbers;

    @Schema(
            description = """
                    Danh sách mã HANDLING_UNIT thực tế được picking, ví dụ pallet, thùng, kiện hoặc tote.
                    Không được rỗng, trùng trong request hoặc đã được dùng ở execution PICKED/ISSUED khác.
                    Backend lưu từng mã với codeType=HANDLING_UNIT.
                    """,
            example = "[\"HU-0001\"]"
    )
    List<String> handlingUnitCodes;
}
