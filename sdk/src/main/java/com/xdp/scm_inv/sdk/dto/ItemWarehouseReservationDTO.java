package com.xdp.scm_inv.sdk.dto;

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
    String sourceType;

    // ID cua header (SO header, GI header...)
    Long sourceHeaderId;

    // DI cua line (SO line, GI line...)
    Long sourceTransId;

    // So luong giu cho
    Double quantity;

    // HOLD / CONFIRMED / RELEASED
    String state;

    public ItemWarehouseReservationDTO(Long id, Long itemWarehouseId, Long siteId, Long warehouseId,
                                       Long locationId, String locationType,
                                       Long itemId, String sourceType, Long sourceHeaderId, Long sourceTransId,
                                       Double quantity, String state,
                                       Long companyId, Date createDate, String createBy, Date modifiedDate,
                                       String updateBy, Long version, Integer status) {
        this.id = id;
        this.itemWarehouseId = itemWarehouseId;
        this.siteId = siteId;
        this.warehouseId = warehouseId;
        this.locationId = locationId;
        this.locationType = locationType;
        this.itemId = itemId;
        this.sourceType = sourceType;
        this.sourceHeaderId = sourceHeaderId;
        this.sourceTransId = sourceTransId;
        this.quantity = quantity;
        this.state = state;
        // Thong tin Audit
        setAuditFields(companyId, createDate, createBy, modifiedDate, updateBy, version, status);
    }

    public ItemWarehouseReservationDTO(Long id, Long itemWarehouseId,
                                       Long siteId, String siteCode, String siteName,
                                       Long warehouseId, String warehouseCode, String warehouseName,
                                       Long locationId, String locationCode, String locationType, String locationName,
                                       Long itemId, String itemCode, String itemName,
                                       String sourceType, Long sourceHeaderId, Long sourceTransId,
                                       Double quantity, String state,
                                       Long companyId, Date createDate, String createBy, Date modifiedDate,
                                       String updateBy, Long version, Integer status) {
        this.id = id;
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
        this.sourceType = sourceType;
        this.sourceHeaderId = sourceHeaderId;
        this.sourceTransId = sourceTransId;
        this.quantity = quantity;
        this.state = state;
        // Thong tin Audit
        setAuditFields(companyId, createDate, createBy, modifiedDate, updateBy, version, status);
    }

}
