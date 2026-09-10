package com.xdp.inv.dto.response;

import com.xdp.scm_inv.sdk.dto.XDPBaseDTO;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AccessLevel;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;

import java.time.Instant;

@Data
@SuperBuilder
@EqualsAndHashCode(callSuper = true)
@NoArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
@Schema(name = "SerialTransactionResponse", description = "Một lần serial tham gia giao dịch kho trong lịch sử vòng đời")
public class SerialTransactionResponse extends XDPBaseDTO {

    @Schema(description = "ID master serial", example = "677134909626881")
    Long id;

    @Schema(description = "Mã serial", example = "SN-2026-0001")
    String serialCode;

    @Schema(description = "Mã chứng từ kho", example = "GI-2026-00001")
    String invHeaderCode;

    @Schema(description = "Loại giao dịch kho", allowableValues = {"GR", "GI", "TRANSFER"}, example = "GI")
    String transaction;

    @Schema(description = "Thời điểm giao dịch", example = "2026-09-09T03:30:00Z")
    Instant transDate;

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

    @Schema(description = "ID site đích; chỉ có với TRANSFER", example = "302")
    Long toSiteId;

    @Schema(description = "Mã site đích; chỉ có với TRANSFER", example = "HCM")
    String toSiteCode;

    @Schema(description = "Tên site đích; chỉ có với TRANSFER", example = "Chi nhánh Hồ Chí Minh")
    String toSiteName;

    @Schema(description = "ID kho đích; chỉ có với TRANSFER", example = "402")
    Long toWarehouseId;

    @Schema(description = "Mã kho đích; chỉ có với TRANSFER", example = "WH-B")
    String toWarehouseCode;

    @Schema(description = "Tên kho đích; chỉ có với TRANSFER", example = "Kho Hồ Chí Minh")
    String toWarehouseName;

    @Schema(description = "ID vị trí đích; chỉ có với TRANSFER", example = "502")
    Long toLocationId;

    @Schema(description = "Mã vị trí đích; chỉ có với TRANSFER", example = "B-02-01")
    String toLocationCode;

    @Schema(description = "Tên vị trí đích; chỉ có với TRANSFER", example = "Kệ B - Tầng 02")
    String toLocationName;

    @Schema(description = "ID lô đích; chỉ có với TRANSFER", example = "202")
    Long toLotId;

    @Schema(description = "Mã lô đích; chỉ có với TRANSFER", example = "LOT-B")
    String toLotCode;

    @Schema(description = "ID đầu phiếu kho", example = "7001")
    Long headerId;

    @Schema(description = "Loại nghiệp vụ chi tiết", example = "GI-RET")
    String transType;

    @Schema(description = "Mã chứng từ tham chiếu", example = "PO-001")
    String refCode;

    @Schema(description = "Loại chứng từ tham chiếu", example = "PO")
    String refType;

    @Schema(description = "Trạng thái lịch sử serial", allowableValues = {"DRAFT", "ACTIVE", "CANCELLED"})
    String historyState;

    @Schema(description = "Trạng thái đầu phiếu kho", example = "1")
    Integer headerStatus;

    /**
     * Constructor danh rieng cho JPQL projection cua lich su serial.
     * Them field response moi se khong lam thay doi ngam thu tu tham so cua query cu.
     */
    public SerialTransactionResponse(
            Long id,
            String serialCode,
            String invHeaderCode,
            String transaction,
            Instant transDate,
            Long itemId,
            String itemCode,
            String itemName,
            Long lotId,
            String lotCode,
            Long siteId,
            String siteCode,
            String siteName,
            Long warehouseId,
            String warehouseCode,
            String warehouseName,
            Long locationId,
            String locationCode,
            String locationName,
            Long toSiteId,
            String toSiteCode,
            String toSiteName,
            Long toWarehouseId,
            String toWarehouseCode,
            String toWarehouseName,
            Long toLocationId,
            String toLocationCode,
            String toLocationName,
            Long toLotId,
            String toLotCode,
            Long headerId,
            String transType,
            String refCode,
            String refType,
            String historyState,
            Integer headerStatus
    ) {
        this.id = id;
        this.serialCode = serialCode;
        this.invHeaderCode = invHeaderCode;
        this.transaction = transaction;
        this.transDate = transDate;
        this.itemId = itemId;
        this.itemCode = itemCode;
        this.itemName = itemName;
        this.lotId = lotId;
        this.lotCode = lotCode;
        this.siteId = siteId;
        this.siteCode = siteCode;
        this.siteName = siteName;
        this.warehouseId = warehouseId;
        this.warehouseCode = warehouseCode;
        this.warehouseName = warehouseName;
        this.locationId = locationId;
        this.locationCode = locationCode;
        this.locationName = locationName;
        this.toSiteId = toSiteId;
        this.toSiteCode = toSiteCode;
        this.toSiteName = toSiteName;
        this.toWarehouseId = toWarehouseId;
        this.toWarehouseCode = toWarehouseCode;
        this.toWarehouseName = toWarehouseName;
        this.toLocationId = toLocationId;
        this.toLocationCode = toLocationCode;
        this.toLocationName = toLocationName;
        this.toLotId = toLotId;
        this.toLotCode = toLotCode;
        this.headerId = headerId;
        this.transType = transType;
        this.refCode = refCode;
        this.refType = refType;
        this.historyState = historyState;
        this.headerStatus = headerStatus;
    }
}
