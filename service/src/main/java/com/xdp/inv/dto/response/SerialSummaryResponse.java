package com.xdp.inv.dto.response;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.xdp.scm_inv.sdk.dto.XDPBaseDTO;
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
public class SerialSummaryResponse extends XDPBaseDTO {

    @Schema(description = "ID master serial", example = "677134909626881")
    Long id;

    @Schema(description = "Mã serial chuẩn dùng làm định danh trong công ty", example = "SN-2026-0001")
    String serialCode;

    @Schema(description = "Mã serial gốc do nhà cung cấp gửi", example = "SUP-IMEI-0001")
    String supplierSerialCode;

    @Schema(description = "Nguồn tạo mã serial", allowableValues = {"system", "supplier"}, example = "system")
    String sourceType;

    @Schema(description = "ID vật tư/hàng hóa", example = "101")
    Long itemId;

    @Schema(description = "Mã vật tư/hàng hóa", example = "PHONE-001")
    String itemCode;

    @Schema(description = "Tên vật tư/hàng hóa", example = "Điện thoại A")
    String itemName;

    @Schema(description = "ID lô hiện tại; null khi vật tư không quản lý lô", example = "201")
    Long lotId;

    @Schema(description = "Mã lô hiện tại", example = "LOT-2026-001")
    String lotCode;

    @Schema(description = "ID site hiện tại", example = "301")
    Long siteId;

    @Schema(description = "Mã site hiện tại", example = "HN")
    String siteCode;

    @Schema(description = "Tên site hiện tại", example = "Chi nhánh Hà Nội")
    String siteName;

    @Schema(description = "ID kho hiện tại", example = "401")
    Long warehouseId;

    @Schema(description = "Mã kho hiện tại", example = "WH-HN-01")
    String warehouseCode;

    @Schema(description = "Tên kho hiện tại", example = "Kho Hà Nội")
    String warehouseName;

    @Schema(description = "ID vị trí kho hiện tại", example = "501")
    Long locationId;

    @Schema(description = "Mã vị trí kho hiện tại", example = "A-01-01")
    String locationCode;

    @Schema(description = "Tên vị trí kho hiện tại", example = "Kệ A - Tầng 01")
    String locationName;

    @Schema(description = "Trạng thái master serial", allowableValues = {"DRAFT", "ACTIVE", "CANCELLED"}, example = "ACTIVE")
    String state;

    @Schema(description = "Trạng thái nghiệp vụ tổng hợp", allowableValues = {"PRE_REGISTERED", "PENDING_RECEIPT", "IN_STOCK", "RESERVED", "OUT_OF_STOCK", "CANCELLED", "INCONSISTENT"})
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
