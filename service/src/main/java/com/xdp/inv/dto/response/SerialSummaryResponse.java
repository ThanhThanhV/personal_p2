package com.xdp.inv.dto.response;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.xdp.scm_inv.sdk.dto.XDPBaseDTO;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;
import lombok.experimental.SuperBuilder;

@Data
@SuperBuilder
@EqualsAndHashCode(callSuper = true)
@NoArgsConstructor
@AllArgsConstructor
@Schema(name = "SerialSummaryResponse", description = "Thông tin tổng hợp của một serial và vị trí tồn hiện tại")
public class SerialSummaryResponse extends XDPBaseDTO {

    @Schema(description = "ID master serial", example = "677134909626881")
    private Long id;

    @Schema(description = "Mã serial chuẩn dùng làm định danh trong công ty", example = "SN-2026-0001")
    private String serialCode;

    @Schema(description = "Mã serial gốc do nhà cung cấp gửi", example = "SUP-IMEI-0001")
    private String supplierSerialCode;

    @Schema(description = "ID vật tư/hàng hóa", example = "101")
    private Long itemId;

    @Schema(description = "Mã vật tư/hàng hóa", example = "PHONE-001")
    private String itemCode;

    @Schema(description = "ID lô hiện tại; null khi vật tư không quản lý lô", example = "201")
    private Long lotId;

    @Schema(description = "Mã lô hiện tại", example = "LOT-2026-001")
    private String lotCode;

    @Schema(description = "ID site hiện tại", example = "301")
    private Long siteId;

    @Schema(description = "Mã site hiện tại", example = "HN")
    private String siteCode;

    @Schema(description = "ID kho hiện tại", example = "401")
    private Long warehouseId;

    @Schema(description = "Mã kho hiện tại", example = "WH-HN-01")
    private String warehouseCode;

    @Schema(description = "Trạng thái master serial", allowableValues = {"DRAFT", "ACTIVE", "CANCELLED"}, example = "ACTIVE")
    private String state;

    @Schema(description = "Trạng thái nghiệp vụ tổng hợp", allowableValues = {"PRE_REGISTERED", "PENDING_RECEIPT", "IN_STOCK", "RESERVED", "OUT_OF_STOCK", "CANCELLED", "INCONSISTENT"})
    private String lifecycleStatus;

    @Schema(description = "Serial hiện có trong kho")
    private Boolean inStock;

    @Schema(description = "Serial đang được phiếu nháp giữ")
    private Boolean reserved;

    /** Chi dung noi bo de tong hop lifecycle, khong thay doi contract JSON cu. */
    @JsonIgnore
    @Schema(hidden = true)
    private Long sourceTransactionId;

}
