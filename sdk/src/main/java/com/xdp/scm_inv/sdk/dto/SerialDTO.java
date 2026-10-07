package com.xdp.scm_inv.sdk.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;

@Setter
@Getter
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
@JsonIgnoreProperties(ignoreUnknown = true)
@Schema(name = "SerialDTO", description = "Một mã serial cần import cho vật tư")
public class SerialDTO {

    @Schema(
            description = "ID đối chiếu do UI cấp cho dòng import. Backend giữ nguyên giá trị này làm key trong errors.rows; nếu để trống sẽ dùng id hoặc số thứ tự dòng bắt đầu từ 1",
            example = "1001")
    Long checkId;

    @Schema(description = "ID dòng dữ liệu nếu caller cần đối chiếu; có thể để trống khi tạo mới", example = "1")
    Long id;

    @Schema(description = "Mã vật tư/hàng hóa trên phiếu GR", example = "PHONE-001", requiredMode = Schema.RequiredMode.REQUIRED)
    String itemCode;

    @Schema(
            description = "Mã serial nội bộ do hệ thống sinh; được dùng để chọn/quét ở luồng xuất. Với API import supplier mới không truyền trường này; API vẫn nhận như alias cũ của supplierSerialCode để tương thích UI",
            example = "SERIAL-000001")
    String serialCode;

    @Schema(
            description = "Mã serial vật lý do nhà cung cấp hoặc người dùng nhập. Đây là trường đầu vào bắt buộc của import supplier cùng itemCode; chỉ gồm chữ không dấu, số, dấu chấm, gạch dưới hoặc gạch ngang",
            example = "SUP-IMEI-0001")
    String supplierSerialCode;

    @Schema(description = "ID đối chiếu của dòng giao dịch; dùng khi cùng vật tư xuất hiện trên nhiều dòng", example = "101")
    Long transactionCheckId;

    @Schema(description = "Mã lô cần gắn serial; dùng khi một vật tư được nhập vào nhiều lô", example = "LOT-2026-001")
    String lotCode;


}
