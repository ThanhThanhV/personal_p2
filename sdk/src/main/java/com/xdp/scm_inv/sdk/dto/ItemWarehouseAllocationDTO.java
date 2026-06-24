package com.xdp.scm_inv.sdk.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;

import java.time.Instant;

@Setter
@Getter
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
// Hang hoa trong kho giu cho
public class ItemWarehouseAllocationDTO extends XDPBaseDTO {

    @Schema(description = "ID tham chiếu")
    Long refId;

    @Schema(description = "ID vật tư/hàng hóa kho")
    Long itemWarehouseId;

    @Deprecated
    @Schema(description = "ID nhà máy / chi nhánh")
    Long siteId;
    @Schema(description = "Nhà máy mã")
    String siteCode;
    @Schema(description = "Nhà máy tên")
    String siteName;

    @Deprecated
    @Schema(description = "ID kho hàng")
    Long warehouseId;
    @Schema(description = "Kho mã")
    String warehouseCode;
    @Schema(description = "Kho tên")
    String warehouseName;

    @Deprecated
    @Schema(description = "ID vị trí kho (Zone/Rack/Row)")
    Long locationId;
    @Schema(description = "Location mã")
    String locationCode;
    @Schema(description = "Loại vị trí kho")
    String locationType;
    @Schema(description = "Location tên")
    String locationName;

    @Deprecated
    @Schema(description = "ID vật tư / hàng hóa")
    Long itemId;
    @Schema(description = "Mã vật tư / hàng hóa")
    String itemCode;
    @Schema(description = "Tên vật tư / hàng hóa")
    String itemName;

    // SO / GI / TRANSFER ...
    @Schema(description = "Phân loại (IN/OUT/TRANSFER...)")
    String type;

    // ID cua header (SO header, GI header...)
    @Schema(description = "ID đầu phiếu")
    Long headerId;

    // DI cua line (SO line, GI line...)
    @Schema(description = "ID transaction")
    Long transactionId;

    // So luong giu ban dau
    @Builder.Default
    @Schema(description = "Reserved số lượng")
    Double reservedQuantity = 0d;

    // So luong da su dung
    @Builder.Default
    @Schema(description = "Executed số lượng")
    Double executedQuantity = 0d;

    // So luong con lai
    @Schema(description = "Remaining số lượng")
    Double remainingQuantity;

    // HOLD / CONFIRMED / RELEASED / CANCELLED
    @Schema(description = "Trạng thái xử lý")
    String state;

    public ItemWarehouseAllocationDTO(Long id, Long refId, Long itemWarehouseId, Long siteId, Long warehouseId,
                                      Long locationId, String locationType, Long itemId,
                                      String type, Long headerId, Long transactionId,
                                      Double reservedQuantity, Double executedQuantity,
                                      Double remainingQuantity, String state,
                                      Long companyId, Instant createDate, String createBy, Instant modifiedDate,
                                      String updateBy, Long version, Integer status) {
        this.id = id;
        this.refId = refId;
        this.itemWarehouseId = itemWarehouseId;
        this.siteId = siteId;
        this.warehouseId = warehouseId;
        this.locationId = locationId;
        this.locationType = locationType;
        this.itemId = itemId;
        this.type = type;
        this.headerId = headerId;
        this.transactionId = transactionId;
        this.reservedQuantity = reservedQuantity;
        this.executedQuantity = executedQuantity;
        this.remainingQuantity = remainingQuantity;
        this.state = state;
        // Info Audit
        setAuditFields(companyId, createDate, createBy, modifiedDate, updateBy, version, status);
    }

    public ItemWarehouseAllocationDTO(Long id, Long refId, Long itemWarehouseId,
                                      Long siteId, String siteCode, String siteName,
                                      Long warehouseId, String warehouseCode, String warehouseName,
                                      Long locationId, String locationCode, String locationType, String locationName,
                                      Long itemId, String itemCode, String itemName,
                                      String type, Long headerId, Long transactionId,
                                      Double reservedQuantity, Double executedQuantity,
                                      Double remainingQuantity, String state,
                                      Long companyId, Instant createDate, String createBy, Instant modifiedDate,
                                      String updateBy, Long version, Integer status) {
        this.id = id;
        this.refId = refId;
        this.itemWarehouseId = itemWarehouseId;
        this.siteId = siteId;
        this.siteCode = siteCode;
        this.siteName = siteName;
        this.warehouseId = warehouseId;
        this.warehouseCode = warehouseCode;
        this.warehouseName = warehouseName;
        this.locationId = locationId;
        this.locationCode = locationCode;
        this.locationType = locationType;
        this.locationName = locationName;
        this.itemId = itemId;
        this.itemCode = itemCode;
        this.itemName = itemName;
        this.type = type;
        this.headerId = headerId;
        this.transactionId = transactionId;
        this.reservedQuantity = reservedQuantity;
        this.executedQuantity = executedQuantity;
        this.remainingQuantity = remainingQuantity;
        this.state = state;
        // Info Audit
        setAuditFields(companyId, createDate, createBy, modifiedDate, updateBy, version, status);
    }

}
