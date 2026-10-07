package com.xdp.inv.dto.response;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.xdp.scm_inv.sdk.dto.InventoryDimensionDTO;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.AccessLevel;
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
@Schema(name = "SerialSummaryResponse", description = "Thông tin tổng hợp của một serial và vị trí tồn hiện tại")
public class SerialSummaryResponse extends InventoryDimensionDTO {

    @Schema(description = "ID master serial", example = "677134909626881")
    Long id;

    @Schema(description = "Mã serial chuẩn dùng làm định danh trong công ty", example = "SN-2026-0001")
    String serialCode;

    @Schema(description = "Mã serial gốc do nhà cung cấp gửi", example = "SUP-IMEI-0001")
    String supplierSerialCode;

    @Schema(description = "Nguồn tạo mã serial", allowableValues = {"system", "supplier"}, example = "system")
    String sourceType;

    @Schema(description = "Trạng thái master serial", allowableValues = {"DRAFT", "ACTIVE", "REPLACED", "CANCELLED"}, example = "ACTIVE")
    String state;

    @Schema(description = "Trạng thái nghiệp vụ tổng hợp", allowableValues = {"PRE_REGISTERED", "PENDING_RECEIPT", "IN_STOCK", "RESERVED", "OUT_OF_STOCK", "REPLACED", "CANCELLED", "INCONSISTENT"})
    String lifecycleStatus;

    @Schema(description = "Serial hiện có trong kho")
    Boolean inStock;

    @Schema(description = "Serial đang được phiếu nháp giữ")
    Boolean reserved;

    /**
     * Chi dung noi bo de tong hop lifecycle, khong thay doi contract JSON cu.
     */
    @JsonIgnore
    @Schema(hidden = true)
    Long sourceTransactionId;

}
