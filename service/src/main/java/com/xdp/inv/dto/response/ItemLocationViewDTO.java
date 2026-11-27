package com.xdp.inv.dto.response;

import com.xdp.inv.dto.projection.ItemLocationViewProjection;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.experimental.FieldDefaults;

import java.math.BigDecimal;
import java.time.Instant;

@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
@Schema(description = "Báo cáo tồn kho hiện tại tại một vị trí, vật tư và lô cụ thể. Mã/tên được bổ sung theo batch từ MD.")
public class ItemLocationViewDTO {

    @Schema(description = "ID dòng tồn vị trí")
    Long id;

    @Schema(description = "ID site")
    Long siteId;

    @Schema(description = "Mã site")
    String siteCode;

    @Schema(description = "Tên site")
    String siteName;

    @Schema(description = "ID kho")
    Long warehouseId;

    @Schema(description = "Mã kho")
    String warehouseCode;

    @Schema(description = "Tên kho")
    String warehouseName;

    @Schema(description = "Loại kho")
    String warehouseType;

    @Schema(description = "ID vị trí thực tế đang chứa hàng")
    Long locationId;

    @Schema(description = "Mã vị trí")
    String locationCode;

    @Schema(description = "Tên vị trí")
    String locationName;

    @Schema(description = "Loại vị trí được lưu tại thời điểm hiện tại")
    String locationType;

    @Schema(description = "Đường dẫn mã đầy đủ của vị trí")
    String locationPathCode;

    @Schema(description = "Đường dẫn tên đầy đủ của vị trí")
    String locationPathName;

    @Schema(description = "Chính sách vị trí: import, export hoặc import_export")
    String locationPolicy;

    @Schema(description = "ID vật tư")
    Long itemId;

    @Schema(description = "Mã vật tư")
    String itemCode;

    @Schema(description = "SKU vật tư")
    String itemSku;

    @Schema(description = "Tên vật tư")
    String itemName;

    @Schema(description = "ID lô; null nếu vật tư không quản lý lô")
    Long lotId;

    @Schema(description = "Mã lô")
    String lotCode;

    @Schema(description = "Ngày nhận lô")
    Instant lotReceiverDate;

    @Schema(description = "Ngày hết hạn lô")
    Instant lotExpiredDate;

    @Schema(description = "Đơn vị tính tồn")
    String unit;

    @Schema(description = "Tồn vật lý tại vị trí")
    BigDecimal onHand;

    @Schema(description = "Tổng số lượng đang được giữ tại vị trí")
    BigDecimal allocated;

    @Schema(description = "Số lượng khả dụng tại vị trí = onHand - allocated")
    BigDecimal available;

    @Schema(description = "Số lượng giữ cho đơn bán hàng")
    BigDecimal allocatedSo;

    @Schema(description = "Số lượng giữ cho phiếu xuất kho GI")
    BigDecimal allocatedGi;

    @Schema(description = "Trạng thái entity")
    Integer status;

    @Schema(description = "Thời điểm tạo dòng tồn")
    Instant createDate;

    @Schema(description = "Thời điểm cập nhật tồn gần nhất")
    Instant modifiedDate;

    /** Dữ liệu nghiệp vụ từ query; mã/tên danh mục được bổ sung theo batch từ MD. */
    public ItemLocationViewDTO(
            Long id, Long siteId, Long warehouseId, Long locationId, String locationType, Long itemId, Long lotId,
            String lotCode, Instant lotReceiverDate, Instant lotExpiredDate, String unit, BigDecimal onHand,
            BigDecimal allocated, BigDecimal available, BigDecimal allocatedSo, BigDecimal allocatedGi,
            Integer status, Instant createDate, Instant modifiedDate) {
        this.id = id;
        this.siteId = siteId;
        this.warehouseId = warehouseId;
        this.locationId = locationId;
        this.locationType = locationType;
        this.itemId = itemId;
        this.lotId = lotId;
        this.lotCode = lotCode;
        this.lotReceiverDate = lotReceiverDate;
        this.lotExpiredDate = lotExpiredDate;
        this.unit = unit;
        this.onHand = onHand;
        this.allocated = allocated;
        this.available = available;
        this.allocatedSo = allocatedSo;
        this.allocatedGi = allocatedGi;
        this.status = status;
        this.createDate = createDate;
        this.modifiedDate = modifiedDate;
    }

    public static ItemLocationViewDTO from(ItemLocationViewProjection row) {
        return ItemLocationViewDTO.builder()
                .id(row.getId())

                .siteId(row.getSiteId())
                .siteCode(row.getSiteCode())
                .siteName(row.getSiteName())

                .warehouseId(row.getWarehouseId())
                .warehouseCode(row.getWarehouseCode())
                .warehouseName(row.getWarehouseName())
                .warehouseType(row.getWarehouseType())

                .locationId(row.getLocationId())
                .locationCode(row.getLocationCode())
                .locationName(row.getLocationName())
                .locationType(row.getLocationType())
                .locationPathCode(row.getLocationPathCode())
                .locationPathName(row.getLocationPathName())
                .locationPolicy(row.getLocationPolicy())

                .itemId(row.getItemId())
                .itemCode(row.getItemCode())
                .itemSku(row.getItemSku())
                .itemName(row.getItemName())

                .lotId(row.getLotId())
                .lotCode(row.getLotCode())
                .lotReceiverDate(row.getLotReceiverDate())
                .lotExpiredDate(row.getLotExpiredDate())

                .unit(row.getUnit())
                .onHand(row.getOnHand())
                .allocated(row.getAllocated())
                .available(row.getAvailable())
                .allocatedSo(row.getAllocatedSo())
                .allocatedGi(row.getAllocatedGi())

                .status(row.getStatus())
                .createDate(row.getCreateDate())
                .modifiedDate(row.getModifiedDate())
                .build();
    }
}
