package com.xdp.inv.dto.response;

import com.xdp.scm_inv.sdk.dto.InventoryMovementDTO;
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
public class SerialTransactionResponse extends InventoryMovementDTO {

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

    @Schema(description = "ID nhóm đổi, tách hoặc gộp serial")
    Long transformationId;

    @Schema(description = "Loại biến đổi", allowableValues = {"REPLACE", "SPLIT", "MERGE"})
    String transformationType;

    @Schema(description = "Vai trò trong quan hệ biến đổi", allowableValues = {"SOURCE", "TARGET"})
    String relationType;

    @Schema(description = "ID serial liên quan ở đầu còn lại")
    Long relatedSerialId;

    @Schema(description = "Mã nội bộ của serial liên quan")
    String relatedSerialCode;

    @Schema(description = "Mã nhà cung cấp của serial liên quan")
    String relatedSupplierSerialCode;

    @Schema(description = "Mã tham chiếu nghiệp vụ của lần biến đổi")
    String transformationReferenceCode;

    @Schema(description = "Lý do đổi, tách hoặc gộp")
    String transformationReason;

    /** Dữ liệu nghiệp vụ từ query; mã/tên danh mục được bổ sung theo batch từ MD. */
    public SerialTransactionResponse(
            Long id, String serialCode, String invHeaderCode, String transaction, Instant transDate, Long itemId,
            Long lotId, String lotCode, Long siteId, Long warehouseId, Long locationId, Long toSiteId,
            Long toWarehouseId, Long toLocationId, Long toLotId, String toLotCode, Long headerId, String transType,
            String refCode, String refType, String historyState, Integer headerStatus, Long transformationId,
            String transformationType, String relationType, Long relatedSerialId, String relatedSerialCode,
            String relatedSupplierSerialCode, String transformationReferenceCode, String transformationReason) {
        this.id = id;
        this.serialCode = serialCode;
        this.invHeaderCode = invHeaderCode;
        this.transaction = transaction;
        this.transDate = transDate;
        this.itemId = itemId;
        this.lotId = lotId;
        this.lotCode = lotCode;
        this.siteId = siteId;
        this.warehouseId = warehouseId;
        this.locationId = locationId;
        this.toSiteId = toSiteId;
        this.toWarehouseId = toWarehouseId;
        this.toLocationId = toLocationId;
        this.toLotId = toLotId;
        this.toLotCode = toLotCode;
        this.headerId = headerId;
        this.transType = transType;
        this.refCode = refCode;
        this.refType = refType;
        this.historyState = historyState;
        this.headerStatus = headerStatus;
        this.transformationId = transformationId;
        this.transformationType = transformationType;
        this.relationType = relationType;
        this.relatedSerialId = relatedSerialId;
        this.relatedSerialCode = relatedSerialCode;
        this.relatedSupplierSerialCode = relatedSupplierSerialCode;
        this.transformationReferenceCode = transformationReferenceCode;
        this.transformationReason = transformationReason;
    }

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
            Integer headerStatus,
            Long transformationId,
            String transformationType,
            String relationType,
            Long relatedSerialId,
            String relatedSerialCode,
            String relatedSupplierSerialCode,
            String transformationReferenceCode,
            String transformationReason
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
        this.transformationId = transformationId;
        this.transformationType = transformationType;
        this.relationType = relationType;
        this.relatedSerialId = relatedSerialId;
        this.relatedSerialCode = relatedSerialCode;
        this.relatedSupplierSerialCode = relatedSupplierSerialCode;
        this.transformationReferenceCode = transformationReferenceCode;
        this.transformationReason = transformationReason;
    }
}
