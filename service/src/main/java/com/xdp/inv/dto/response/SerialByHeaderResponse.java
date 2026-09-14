package com.xdp.inv.dto.response;

import com.xdp.scm_inv.sdk.dto.InventoryMovementDTO;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;


@Data
@SuperBuilder
@EqualsAndHashCode(callSuper = true)
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
@Schema(name = "SerialByHeaderResponse", description = "Serial gắn với một chứng từ hoặc dòng giao dịch kho")
public class SerialByHeaderResponse extends InventoryMovementDTO {

    @Schema(description = "ID master serial", example = "677134909626881")
    Long id;

    @Schema(description = "Mã serial", example = "SN-2026-0001")
    String serialCode;

    @Schema(description = "Mã serial gốc do nhà cung cấp gửi", example = "SUP-IMEI-0001")
    String supplierSerialCode;

    @Schema(description = "Nguồn tạo mã serial", allowableValues = {"system", "supplier"}, example = "supplier")
    String sourceType;

    @Schema(description = "ID đầu phiếu kho", example = "7001")
    Long headerId;

    @Schema(description = "Mã chứng từ kho", example = "TRF-2026-00001")
    String headerCode;

    @Schema(description = "Nhóm giao dịch kho", allowableValues = {"GR", "GI", "TRANSFER", "ADJ-IN", "ADJ-OUT"}, example = "TRANSFER")
    String transaction;

    @Schema(description = "Loại nghiệp vụ chi tiết", example = "GI-RET")
    String transType;

    @Schema(description = "Trạng thái lịch sử serial", allowableValues = {"DRAFT", "ACTIVE", "CANCELLED"}, example = "DRAFT")
    String historyState;

}
