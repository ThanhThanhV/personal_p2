package com.xdp.inv.dto.response;

import com.xdp.scm_inv.sdk.dto.XDPBaseDTO;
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
public class SerialByHeaderResponse extends XDPBaseDTO {

    @Schema(description = "ID master serial", example = "677134909626881")
    Long id;

    @Schema(description = "Mã serial", example = "SN-2026-0001")
    String serialCode;

    @Schema(description = "Mã serial gốc do nhà cung cấp gửi", example = "SUP-IMEI-0001")
    String supplierSerialCode;

    @Schema(description = "Nguồn tạo mã serial", allowableValues = {"system", "supplier"}, example = "supplier")
    String sourceType;

    @Schema(description = "ID vật tư/hàng hóa", example = "101")
    Long itemId;

    @Schema(description = "Mã vật tư/hàng hóa", example = "PHONE-001")
    String itemCode;

    @Schema(description = "Tên vật tư/hàng hóa", example = "Điện thoại A")
    String itemName;

    @Schema(description = "ID lô nguồn hoặc lô phát sinh giao dịch", example = "201")
    Long lotId;

    @Schema(description = "Mã lô nguồn hoặc lô phát sinh giao dịch", example = "LOT-A")
    String lotCode;

    @Schema(description = "ID site nguồn hoặc site phát sinh giao dịch", example = "301")
    Long siteId;

    @Schema(description = "Mã site nguồn hoặc site phát sinh giao dịch", example = "HN")
    String siteCode;

    @Schema(description = "Tên site nguồn hoặc site phát sinh giao dịch", example = "Chi nhánh Hà Nội")
    String siteName;

    @Schema(description = "ID kho nguồn hoặc kho phát sinh giao dịch", example = "401")
    Long warehouseId;

    @Schema(description = "Mã kho nguồn hoặc kho phát sinh giao dịch", example = "WH-A")
    String warehouseCode;

    @Schema(description = "Tên kho nguồn hoặc kho phát sinh giao dịch", example = "Kho Hà Nội")
    String warehouseName;

    @Schema(description = "ID vị trí nguồn hoặc vị trí phát sinh giao dịch", example = "501")
    Long locationId;

    @Schema(description = "Mã vị trí nguồn hoặc vị trí phát sinh giao dịch", example = "A-01-01")
    String locationCode;

    @Schema(description = "Tên vị trí nguồn hoặc vị trí phát sinh giao dịch", example = "Kệ A - Tầng 01")
    String locationName;

    // Cac truong dich chi co gia tri voi giao dich TRANSFER.

    @Schema(description = "ID site đích của điều chuyển; chỉ có với TRANSFER", example = "302")
    Long toSiteId;

    @Schema(description = "Mã site đích của điều chuyển; chỉ có với TRANSFER", example = "HCM")
    String toSiteCode;

    @Schema(description = "Tên site đích của điều chuyển; chỉ có với TRANSFER", example = "Chi nhánh Hồ Chí Minh")
    String toSiteName;

    @Schema(description = "ID kho đích của điều chuyển; chỉ có với TRANSFER", example = "402")
    Long toWarehouseId;

    @Schema(description = "Mã kho đích của điều chuyển; chỉ có với TRANSFER", example = "WH-B")
    String toWarehouseCode;

    @Schema(description = "Tên kho đích của điều chuyển; chỉ có với TRANSFER", example = "Kho Hồ Chí Minh")
    String toWarehouseName;

    @Schema(description = "ID vị trí đích của điều chuyển; chỉ có với TRANSFER", example = "502")
    Long toLocationId;

    @Schema(description = "Mã vị trí đích của điều chuyển; chỉ có với TRANSFER", example = "B-02-01")
    String toLocationCode;

    @Schema(description = "Tên vị trí đích của điều chuyển; chỉ có với TRANSFER", example = "Kệ B - Tầng 02")
    String toLocationName;

    @Schema(description = "ID lô đích của điều chuyển; chỉ có với TRANSFER", example = "202")
    Long toLotId;

    @Schema(description = "Mã lô đích của điều chuyển; chỉ có với TRANSFER", example = "LOT-B")
    String toLotCode;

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
