package com.xdp.scm_inv.sdk.dto;

import jakarta.persistence.Column;
import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;

import java.util.Date;

@Setter
@Getter
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
// Hang hoa trong kho giu cho
public class ItemWarehouseReservationDTO extends XDPBaseDTO {

    Long refId;

    Long itemWarehouseId;

    Long siteId;
    String siteCode;
    String siteName;

    Long warehouseId;
    String warehouseCode;
    String warehouseName;

    Long locationId;
    String locationCode;
    String locationType;
    String locationName;

    Long itemId;
    String itemCode;
    String itemName;

    // SO / GI / TRANSFER ...
    String type;

    // ID cua header (SO header, GI header...)
    Long headerId;

    // DI cua line (SO line, GI line...)
    Long transactionId;

    // So luong giu ban dau
    @Builder.Default
    Double reservedQuantity = 0d;

    // So luong da su dung
    @Builder.Default
    Double executedQuantity = 0d;

    // So luong con lai
    Double remainingQuantity;

    // HOLD / CONFIRMED / RELEASED / CANCELLED
    String state;

    public ItemWarehouseReservationDTO(Long id, Long refId, Long itemWarehouseId, Long siteId, Long warehouseId,
                                       Long locationId, String locationType, Long itemId,
                                       String type, Long headerId, Long transactionId,
                                       Double reservedQuantity, Double executedQuantity,
                                       Double remainingQuantity, String state,
                                       Long companyId, Date createDate, String createBy, Date modifiedDate,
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

    public ItemWarehouseReservationDTO(Long id, Long refId, Long itemWarehouseId,
                                       Long siteId, String siteCode, String siteName,
                                       Long warehouseId, String warehouseCode, String warehouseName,
                                       Long locationId, String locationCode, String locationType, String locationName,
                                       Long itemId, String itemCode, String itemName,
                                       String type, Long headerId, Long transactionId,
                                       Double reservedQuantity, Double executedQuantity,
                                       Double remainingQuantity, String state,
                                       Long companyId, Date createDate, String createBy, Date modifiedDate,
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
