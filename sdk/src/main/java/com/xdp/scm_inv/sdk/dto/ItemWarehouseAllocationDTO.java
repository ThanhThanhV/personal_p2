package com.xdp.scm_inv.sdk.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;

import java.math.BigDecimal;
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

    @Schema(description = "ID nhà máy / chi nhánh nhận")
    Long siteId;

    @Schema(description = "Nhà máy mã")
    String siteCode;

    @Schema(description = "Nhà máy tên")
    String siteName;

    @Schema(description = "ID kho hàng nhận")
    Long warehouseId;

    @Schema(description = "Kho mã")
    String warehouseCode;

    @Schema(description = "Kho tên")
    String warehouseName;

    @Schema(description = "ID vị trí kho nhận; null khi nhận trực tiếp tại kho")
    Long locationId;

    @Schema(description = "Location mã")
    String locationCode;

    @Schema(description = "Loại vị trí kho")
    String locationType;

    @Schema(description = "Location tên")
    String locationName;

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
    BigDecimal reservedQuantity = BigDecimal.ZERO;

    // So luong da su dung
    @Builder.Default
    @Schema(description = "Executed số lượng")
    BigDecimal executedQuantity = BigDecimal.ZERO;

    // So luong con lai
    @Schema(description = "Remaining số lượng")
    BigDecimal remainingQuantity;

    // HOLD / CONFIRMED / RELEASED / CANCELLED
    @Schema(description = "Trạng thái xử lý")
    String state;

    /** Dữ liệu nghiệp vụ từ query; mã/tên danh mục được bổ sung theo batch từ MD. */
    public ItemWarehouseAllocationDTO(
            Long id, Long refId, Long itemWarehouseId, Long siteId, Long warehouseId, Long locationId, Long itemId,
            String locationType, String type, Long headerId, Long transactionId, BigDecimal reservedQuantity,
            BigDecimal executedQuantity, BigDecimal remainingQuantity, String state, Long companyId,
            Instant createDate, String createBy, Instant modifiedDate, String updateBy, Long version,
            Integer status) {
        this.id = id;
        this.refId = refId;
        this.itemWarehouseId = itemWarehouseId;
        this.siteId = siteId;
        this.warehouseId = warehouseId;
        this.locationId = locationId;
        this.itemId = itemId;
        this.locationType = locationType;
        this.type = type;
        this.headerId = headerId;
        this.transactionId = transactionId;
        this.reservedQuantity = reservedQuantity;
        this.executedQuantity = executedQuantity;
        this.remainingQuantity = remainingQuantity;
        this.state = state;
        setAuditFields(companyId, createDate, createBy, modifiedDate, updateBy, version, status);
    }

    public ItemWarehouseAllocationDTO(Long id, Long refId, Long itemWarehouseId,
                                      Long siteId, Long warehouseId, Long locationId, Long itemId,
                                      String siteCode, String warehouseCode,
                                      String locationCode, String locationType, String itemCode,
                                      String type, Long headerId, Long transactionId,
                                      BigDecimal reservedQuantity, BigDecimal executedQuantity,
                                      BigDecimal remainingQuantity, String state,
                                      Long companyId, Instant createDate, String createBy, Instant modifiedDate,
                                      String updateBy, Long version, Integer status) {
        this.id = id;
        this.refId = refId;
        this.itemWarehouseId = itemWarehouseId;
        this.siteId = siteId;
        this.warehouseId = warehouseId;
        this.locationId = locationId;
        this.itemId = itemId;
        this.siteCode = siteCode;
        this.warehouseCode = warehouseCode;
        this.locationCode = locationCode;
        this.locationType = locationType;
        this.itemCode = itemCode;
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
                                      Long siteId, Long warehouseId, Long locationId, Long itemId,
                                      String siteCode, String siteName,
                                      String warehouseCode, String warehouseName,
                                      String locationCode, String locationType, String locationName,
                                      String itemCode, String itemName,
                                      String type, Long headerId, Long transactionId,
                                      BigDecimal reservedQuantity, BigDecimal executedQuantity,
                                      BigDecimal remainingQuantity, String state,
                                      Long companyId, Instant createDate, String createBy, Instant modifiedDate,
                                      String updateBy, Long version, Integer status) {
        this.id = id;
        this.refId = refId;
        this.itemWarehouseId = itemWarehouseId;
        this.siteId = siteId;
        this.warehouseId = warehouseId;
        this.locationId = locationId;
        this.itemId = itemId;
        this.siteCode = siteCode;
        this.siteName = siteName;
        this.warehouseCode = warehouseCode;
        this.warehouseName = warehouseName;
        this.locationCode = locationCode;
        this.locationType = locationType;
        this.locationName = locationName;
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
