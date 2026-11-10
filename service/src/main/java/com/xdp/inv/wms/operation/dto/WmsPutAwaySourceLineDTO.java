package com.xdp.inv.wms.operation.dto;

import com.xdp.inv.wms.operation.dto.projection.PutAwaySourceLineProjection;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;

@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "Giao dịch nhập kho còn số lượng có thể dùng để tạo tác vụ cất hàng")
public class WmsPutAwaySourceLineDTO implements PutAwaySourceLineProjection {

    @Schema(description = "ID giao dịch nhập kho; dùng làm refId của dòng tác vụ cất hàng")
    private Long id;

    @Schema(description = "ID phiếu nhập kho")
    private Long headerId;

    @Schema(description = "Mã phiếu nhập kho", example = "GR-2026-00001")
    private String headerCode;

    @Schema(description = "ID hàng hóa")
    private Long itemId;

    @Schema(description = "Mã hàng hóa", example = "ITEM-001")
    private String itemCode;

    @Schema(description = "Tên hàng hóa", example = "Nguyên vật liệu A")
    private String itemName;

    @Schema(description = "ID chi nhánh")
    private Long siteId;

    @Schema(description = "Mã chi nhánh", example = "SITE-HN")
    private String siteCode;

    @Schema(description = "ID kho")
    private Long warehouseId;

    @Schema(description = "Mã kho", example = "WH-RAW")
    private String warehouseCode;

    @Schema(description = "ID vị trí nhận hàng hiện tại")
    private Long locationId;

    @Schema(description = "Mã vị trí nhận hàng hiện tại", example = "RECEIVING-01")
    private String locationCode;

    @Schema(description = "ID lô")
    private Long lotId;

    @Schema(description = "Mã lô", example = "LOT-20260724-01")
    private String lotCode;

    @Schema(description = "Loại tham chiếu cố định của nguồn cất hàng", example = "GR")
    private String refType;

    @Schema(description = "Số lượng trên giao dịch nhập kho", example = "100.000")
    private BigDecimal receivedQuantity;

    @Schema(description = "Số lượng đã được lấy vào tác vụ cất hàng còn hiệu lực", example = "40.000")
    private BigDecimal allocatedQuantity;

    @Schema(description = "Số lượng còn có thể tạo tác vụ cất hàng", example = "60.000")
    private BigDecimal availableQuantity;

    @Schema(description = "Đơn vị tính", example = "KG")
    private String unit;

    /** Dữ liệu nghiệp vụ từ query; mã/tên danh mục được bổ sung theo batch từ MD. */
    public WmsPutAwaySourceLineDTO(
            Long id, Long headerId, String headerCode, Long itemId, Long siteId, Long warehouseId, Long locationId,
            Long lotId, String lotCode, BigDecimal quantity, String unit) {
        this.id = id;
        this.headerId = headerId;
        this.headerCode = headerCode;
        this.itemId = itemId;
        this.siteId = siteId;
        this.warehouseId = warehouseId;
        this.locationId = locationId;
        this.lotId = lotId;
        this.lotCode = lotCode;
        this.receivedQuantity = quantity;
        this.unit = unit;
    }


    public WmsPutAwaySourceLineDTO(
            Long id, Long headerId, String headerCode, Long itemId, String itemCode, String itemName,
            Long siteId, String siteCode, Long warehouseId, String warehouseCode, Long locationId,
            String locationCode, Long lotId, String lotCode, BigDecimal quantity, String unit) {
        this.id = id;
        this.headerId = headerId;
        this.headerCode = headerCode;
        this.itemId = itemId;
        this.itemCode = itemCode;
        this.itemName = itemName;
        this.siteId = siteId;
        this.siteCode = siteCode;
        this.warehouseId = warehouseId;
        this.warehouseCode = warehouseCode;
        this.locationId = locationId;
        this.locationCode = locationCode;
        this.lotId = lotId;
        this.lotCode = lotCode;
        this.receivedQuantity = quantity;
        this.unit = unit;
    }

    @JsonIgnore
    @Override
    public BigDecimal getQuantity() {
        return receivedQuantity;
    }

    /** Tạo dữ liệu giao dịch GR còn khả dụng để màn hình cất hàng tham chiếu. */
    public static WmsPutAwaySourceLineDTO from(
            PutAwaySourceLineProjection line,
            BigDecimal allocatedQuantity
    ) {
        BigDecimal receivedQuantity = line.getQuantity() != null
                ? line.getQuantity()
                : BigDecimal.ZERO;
        BigDecimal allocated = allocatedQuantity != null
                ? allocatedQuantity
                : BigDecimal.ZERO;

        return WmsPutAwaySourceLineDTO.builder()
                .id(line.getId())
                .headerId(line.getHeaderId())
                .headerCode(line.getHeaderCode())
                .itemId(line.getItemId())
                .itemCode(line.getItemCode())
                .itemName(line.getItemName())
                .siteId(line.getSiteId())
                .siteCode(line.getSiteCode())
                .warehouseId(line.getWarehouseId())
                .warehouseCode(line.getWarehouseCode())
                .locationId(line.getLocationId())
                .locationCode(line.getLocationCode())
                .lotId(line.getLotId())
                .lotCode(line.getLotCode())
                .refType(ApplicationConstants.WmsRefType.GR.getCode())
                .receivedQuantity(receivedQuantity)
                .allocatedQuantity(allocated)
                .availableQuantity(receivedQuantity.subtract(allocated).max(BigDecimal.ZERO))
                .unit(line.getUnit())
                .build();
    }
}
