package com.xdp.inv.wms.request.dto;

import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.md.sdk.dto.WarehouseDTO;
import com.xdp.md.sdk.dto.WarehouseLocationDTO;
import com.xdp.inv.model.LotMaster;
import com.xdp.inv.wms.request.model.WmsRequestLine;
import com.xdp.inv.wms.request.dto.projection.WmsRequestLineRefProjection;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.*;
import lombok.experimental.FieldDefaults;

import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "Thông tin dòng yêu cầu WMS dùng cho màn hình chọn nguồn nhập/xuất kho")
@FieldDefaults(level = AccessLevel.PRIVATE)
public class WmsRequestLineRefDTO implements WmsMasterDataLineDTO {

    /** Tạo DTO từ projection nghiệp vụ; mã/tên được bổ sung theo batch MD trước khi trả API. */
    public static WmsRequestLineRefDTO fromProjection(
            WmsRequestLineRefProjection source,
            double availableQuantity
    ) {
        return WmsRequestLineRefDTO.builder()
                .id(source.getId())
                .prdOrdId(source.getPrdOrdId())
                .prdOrdCode(source.getPrdOrdCode())
                .itemId(source.getItemId())
                .itemCode(source.getItemCode())
                .itemName(source.getItemName())
                .reqQuantity(valueOrZero(source.getReqQuantity()))
                .executedQuantity(valueOrZero(source.getExecutedQuantity()))
                .cancelledQuantity(valueOrZero(source.getCancelledQuantity()))
                .availableQuantity(availableQuantity)
                .unit(source.getUnit())
                .unitPrice(nullableValue(source.getUnitPrice()))
                .amount(nullableValue(source.getAmount()))
                .siteId(source.getSiteId())
                .siteCode(source.getSiteCode())
                .warehouseId(source.getWarehouseId())
                .warehouseCode(source.getWarehouseCode())
                .locationId(source.getLocationId())
                .locationCode(source.getLocationCode())
                .locationName(source.getLocationName())
                .inventoryLevel(resolveInventoryLevel(source.getLocationId()))
                .inventoryLocationRequired(source.getLocationId() != null)
                .inventoryLocationId(source.getLocationId())
                .inventoryLocationCode(source.getLocationCode())
                .inventoryLocationName(source.getLocationName())
                .fromLocationId(source.getLocationId())
                .fromLocationCode(source.getLocationCode())
                .fromLocationName(source.getLocationName())
                .lotId(source.getLotId())
                .lotCode(source.getLotCode())
                .toSiteId(source.getToSiteId())
                .toSiteCode(source.getToSiteCode())
                .toWarehouseId(source.getToWarehouseId())
                .toWarehouseCode(source.getToWarehouseCode())
                .toLocationId(source.getToLocationId())
                .toLocationCode(source.getToLocationCode())
                .toLocationName(source.getToLocationName())
                .build();
    }

    /** Tạo dòng tham chiếu nguồn; target chỉ truyền khi yêu cầu là điều chuyển. */
    public static WmsRequestLineRefDTO from(
            WmsRequestLine source,
            WmsRequestLine target,
            ItemDTO item,
            WarehouseDTO sourceWarehouse,
            WarehouseLocationDTO sourceLocation,
            LotMaster sourceLot,
            WarehouseDTO targetWarehouse,
            WarehouseLocationDTO targetLocation,
            LotMaster targetLot,
            double availableQuantity
    ) {
        return WmsRequestLineRefDTO.builder()
                .id(source.getId())
                .targetLineId(target != null ? target.getId() : null)
                .itemCode(item != null ? item.getCode() : null)
                .itemName(item != null ? item.getName() : null)
                .reqQuantity(valueOrZero(source.getReqQuantity()))
                .executedQuantity(valueOrZero(source.getExecutedQuantity()))
                .cancelledQuantity(valueOrZero(source.getCancelledQuantity()))
                .availableQuantity(availableQuantity)
                .unit(source.getUnit())
                .unitPrice(nullableValue(source.getUnitPrice()))
                .amount(nullableValue(source.getAmount()))
                .warehouseCode(sourceWarehouse != null ? sourceWarehouse.getCode() : null)
                .locationCode(sourceLocation != null ? sourceLocation.getCode() : null)
                .locationName(sourceLocation != null ? sourceLocation.getName() : null)
                .fromLocationId(source.getLocationId())
                .fromLocationCode(sourceLocation != null ? sourceLocation.getCode() : null)
                .fromLocationName(sourceLocation != null ? sourceLocation.getName() : null)
                .lotCode(sourceLot != null ? sourceLot.getCode() : null)
                .toWarehouseCode(targetWarehouse != null ? targetWarehouse.getCode() : null)
                .toLocationCode(targetLocation != null ? targetLocation.getCode() : null)
                .toLocationName(targetLocation != null ? targetLocation.getName() : null)
                .toLotCode(targetLot != null ? targetLot.getCode() : null)
                .build();
    }

    /** Tạo dòng tham chiếu nguồn REQ-GR/REQ-GI với đầy đủ cặp ID/code cho FE. */
    public static WmsRequestLineRefDTO fromSource(
            WmsRequestLine source,
            ItemDTO item,
            String sourceSiteCode,
            WarehouseDTO sourceWarehouse,
            WarehouseLocationDTO sourceLocation,
            LotMaster sourceLot,
            double availableQuantity
    ) {
        WmsRequestLineRefDTO dto = from(
                source,
                null,
                item,
                sourceWarehouse,
                sourceLocation,
                sourceLot,
                null,
                null,
                null,
                availableQuantity
        );
        dto.setItemId(source.getItemId());
        dto.setSiteId(source.getSiteId());
        dto.setSiteCode(sourceSiteCode);
        dto.setWarehouseId(source.getWarehouseId());
        dto.setLocationId(source.getLocationId());
        dto.setFromLocationId(source.getLocationId());
        dto.setInventoryLevel(resolveInventoryLevel(source.getLocationId()));
        dto.setInventoryLocationRequired(source.getLocationId() != null);
        dto.setInventoryLocationId(source.getLocationId());
        dto.setInventoryLocationCode(sourceLocation != null ? sourceLocation.getCode() : null);
        dto.setInventoryLocationName(sourceLocation != null ? sourceLocation.getName() : null);
        dto.setLotId(source.getLotId());
        dto.setPrdOrdId(source.getPrdOrdId());
        dto.setPrdOrdCode(source.getPrdOrdCode());
        return dto;
    }

    /** Tạo một dòng tham chiếu REQ-TRANSFER chứa đủ cặp nguồn và đích trên cùng bản ghi. */
    public static WmsRequestLineRefDTO fromTransfer(
            WmsRequestLine line,
            ItemDTO item,
            String sourceSiteCode,
            WarehouseDTO sourceWarehouse,
            WarehouseLocationDTO sourceLocation,
            LotMaster sourceLot,
            String targetSiteCode,
            WarehouseDTO targetWarehouse,
            WarehouseLocationDTO targetLocation,
            double availableQuantity
    ) {
        return WmsRequestLineRefDTO.builder()
                .id(line.getId())
                .itemId(line.getItemId())
                .itemCode(item != null ? item.getCode() : null)
                .itemName(item != null ? item.getName() : null)
                .reqQuantity(valueOrZero(line.getReqQuantity()))
                .executedQuantity(valueOrZero(line.getExecutedQuantity()))
                .cancelledQuantity(valueOrZero(line.getCancelledQuantity()))
                .availableQuantity(availableQuantity)
                .unit(line.getUnit())
                .unitPrice(nullableValue(line.getUnitPrice()))
                .amount(nullableValue(line.getAmount()))
                .siteId(line.getSiteId())
                .siteCode(sourceSiteCode)
                .warehouseId(line.getWarehouseId())
                .warehouseCode(sourceWarehouse != null ? sourceWarehouse.getCode() : null)
                .locationId(line.getLocationId())
                .locationCode(sourceLocation != null ? sourceLocation.getCode() : null)
                .locationName(sourceLocation != null ? sourceLocation.getName() : null)
                .inventoryLevel(resolveInventoryLevel(line.getLocationId()))
                .inventoryLocationRequired(line.getLocationId() != null)
                .inventoryLocationId(line.getLocationId())
                .inventoryLocationCode(sourceLocation != null ? sourceLocation.getCode() : null)
                .inventoryLocationName(sourceLocation != null ? sourceLocation.getName() : null)
                .fromLocationId(line.getLocationId())
                .fromLocationCode(sourceLocation != null ? sourceLocation.getCode() : null)
                .fromLocationName(sourceLocation != null ? sourceLocation.getName() : null)
                .lotId(line.getLotId())
                .lotCode(sourceLot != null ? sourceLot.getCode() : null)
                .lotManaged(item != null && Boolean.TRUE.equals(item.getLotManaged()))
                .lotSelectionRequired(item != null && Boolean.TRUE.equals(item.getLotManaged()))
                .toSiteId(line.getToSiteId())
                .toSiteCode(targetSiteCode)
                .toWarehouseId(line.getToWarehouseId())
                .toWarehouseCode(targetWarehouse != null ? targetWarehouse.getCode() : null)
                .toLocationId(line.getToLocationId())
                .toLocationCode(targetLocation != null ? targetLocation.getCode() : null)
                .toLocationName(targetLocation != null ? targetLocation.getName() : null)
                .build();
    }

    private static double valueOrZero(java.math.BigDecimal value) {
        return value != null ? value.doubleValue() : 0D;
    }

    private static String resolveInventoryLevel(Long locationId) {
        return locationId == null ? "WAREHOUSE" : "LOCATION";
    }

    private static Double nullableValue(java.math.BigDecimal value) {
        return value != null ? value.doubleValue() : null;
    }

    @Schema(description = "Source planning line ID", example = "10023000492")
    Long id;

    @Schema(description = "ID lệnh sản xuất gắn với dòng yêu cầu/giao dịch kho", example = "677118891727616")
    Long prdOrdId;

    @Schema(description = "Mã lệnh sản xuất snapshot", example = "PRO-2026-08-000060")
    String prdOrdCode;

    @Schema(description = "Item quản lý lot; trả về ở dòng REQ-TRANSFER để Web/Mobile chọn cách quét", example = "true")
    Boolean lotManaged;

    @Schema(description = "TRANSFER V2 phải chọn lot nguồn đích danh; bằng true khi item quản lý lot", example = "true")
    Boolean lotSelectionRequired;

    @Schema(description = "ID Picking task nguồn đã thực hiện", example = "80001")
    Long pickingTaskId;

    @Schema(description = "ID dòng Picking task nguồn", example = "80002")
    Long pickingTaskLineId;

    @Schema(description = "ID lần thực hiện Picking; dùng để phân biệt nhiều vị trí/lô", example = "80003")
    Long pickingExecutionId;

    @Schema(description = "Mã chứng từ tham chiếu (ví dụ DO code)")
    String refHeaderCode;

    @Schema(description = "Loại chứng từ tham chiếu (ví dụ DO)")
    String refType;

    @Schema(description = "ID dòng chứng từ tham chiếu (ví dụ DO transaction ID)")
    Long refId;

    @Schema(description = "Nguồn tham chiếu gốc (ví dụ DO)")
    String sourceRefType;

    @Schema(description = "ID dòng nguồn tham chiếu gốc")
    Long sourceRefId;

    @Schema(description = "Mã chứng từ nguồn tham chiếu gốc")
    String sourceRefHeaderCode;

    @Schema(description = "ID allocation REQ-GI gắn với dòng Picking", example = "90001")
    Long requestAllocationId;

    @Schema(description = "Mã lô vật lý theo vị trí được ghi nhận khi cất hàng", example = "PL-LOT001-ROW2")
    String locationLotCode;

    @Schema(description = "Target planning line ID (only populated for Transfer - REQ-TRANSFER)", example = "10023000493")
    Long targetLineId;

    @Schema(description = "ID hàng hóa/vật tư", example = "30001")
    Long itemId;

    @Schema(description = "Material/Item code", example = "ITEM-PLASTIC-PP")
    String itemCode;

    @Schema(description = "Material/Item name", example = "Hạt nhựa PP nguyên sinh")
    String itemName;

    @Schema(description = "Total planning required quantity", example = "100.0")
    Double reqQuantity;

    @Schema(description = "Executed (already received/issued) quantity", example = "40.0")
    Double executedQuantity;

    @Schema(description = "Quantity closed without receipt/issue", example = "2.0")
    Double cancelledQuantity;

    @Schema(description = "Quantity still available to pull into the inventory document", example = "60.0")
    Double availableQuantity;

    @Schema(description = "Số lượng của dòng đã được các phiếu GI claim", example = "60.0")
    Double claimedQuantity;

    @Schema(description = "Số lượng đã Picking thực tế của dòng yêu cầu", example = "70.0")
    Double pickedQuantity;

    @Schema(description = "Số lượng đã được kéo vào các Picking task còn hiệu lực", example = "70.0")
    Double plannedQuantity;

    @Schema(description = "Số lượng của dòng đã thực xuất thành công", example = "40.0")
    Double issuedQuantity;

    @Schema(description = "Số lượng đã lấy, chưa bị GI claim và còn reservation", example = "10.0")
    Double remainingToClaim;

    @Schema(description = "Số lượng còn được phép kéo vào Picking mới", example = "30.0")
    Double remainingToPlan;

    @Schema(description = "Danh sách ID allocation REQ-GI còn hiệu lực của dòng", example = "[1001001, 1001002]")
    List<Long> allocationIds;

    @Schema(description = "Các vị trí vật lý gợi ý cho Picking; chỉ trả tại API available-picking")
    List<WmsPickingLocationOptionDTO> locationOptions;

    @Schema(description = "Unit of measure", example = "KG")
    String unit;

    @Schema(description = "Đơn giá theo đơn vị của dòng yêu cầu; GR dùng để kế thừa giá khi chọn REQ-GR", example = "25000.50")
    Double unitPrice;

    @Schema(description = "Thành tiền của toàn bộ số lượng yêu cầu trên dòng", example = "2500050.00")
    Double amount;

    @Schema(description = "ID site nguồn", example = "10001")
    Long siteId;

    @Schema(description = "Mã site nguồn", example = "SITE-HCM")
    String siteCode;

    @Schema(description = "ID kho nguồn", example = "20001")
    Long warehouseId;

    @Schema(description = "Source warehouse code (or issuing warehouse)", example = "WH-RAW-MATERIAL")
    String warehouseCode;

    @Schema(description = "ID vị trí nguồn", example = "50001")
    Long locationId;

    @Schema(description = "Source warehouse location/bin code", example = "LOC-ZONE-A-RACK-01")
    String locationCode;

    @Schema(description = "Tên vị trí tham chiếu trên dòng yêu cầu", example = "Kệ A - ô 01")
    String locationName;

    @Schema(
            description = "Cấp tồn chính thức mà GI phải ghi nhận; không phải vị trí vật lý Picking",
            allowableValues = {"WAREHOUSE", "LOCATION"},
            example = "WAREHOUSE"
    )
    String inventoryLevel;

    @Schema(description = "FE chỉ gán location cho giao dịch GI khi giá trị này bằng true", example = "false")
    Boolean inventoryLocationRequired;

    @Schema(description = "ID vị trí của bucket tồn chính thức; null khi inventoryLevel=WAREHOUSE", example = "50001")
    Long inventoryLocationId;

    @Schema(description = "Mã vị trí của bucket tồn chính thức", example = "LOC-ZONE-A-RACK-01")
    String inventoryLocationCode;

    @Schema(description = "Tên vị trí của bucket tồn chính thức", example = "Kệ A - ô 01")
    String inventoryLocationName;

    @Schema(description = "ID vị trí nguồn trên dòng yêu cầu; locationOptions có thể gợi ý vị trí vật lý khác", example = "50001")
    Long fromLocationId;

    @Schema(description = "Mã vị trí nguồn trên dòng yêu cầu", example = "LOC-ZONE-A-RACK-01")
    String fromLocationCode;

    @Schema(description = "Tên vị trí nguồn trên dòng yêu cầu", example = "Kệ A - ô 01")
    String fromLocationName;

    @Schema(description = "ID lot nguồn", example = "40001")
    Long lotId;

    @Schema(description = "Source lot code", example = "LOT2026-PP-01")
    String lotCode;

    @Schema(description = "ID site đích của yêu cầu điều chuyển", example = "10002")
    Long toSiteId;

    @Schema(description = "Mã site đích của yêu cầu điều chuyển", example = "SITE-HN")
    String toSiteCode;

    @Schema(description = "ID kho đích của yêu cầu điều chuyển", example = "20002")
    Long toWarehouseId;

    @Schema(description = "Target warehouse code (only populated for Transfer - REQ-TRANSFER)", example = "WH-FINISHED-GOODS")
    String toWarehouseCode;

    @Schema(description = "ID vị trí đích riêng của dòng yêu cầu; với Picking có thể là staging/outbound", example = "50002")
    Long toLocationId;

    @Schema(description = "Mã vị trí đích riêng của dòng yêu cầu", example = "STAGING-OUT-01")
    String toLocationCode;

    @Schema(description = "Tên vị trí đích riêng của dòng yêu cầu", example = "Khu chờ xuất 01")
    String toLocationName;

    @Schema(description = "Target lot code (only populated for Transfer - REQ-TRANSFER)", example = "LOT2026-PP-01")
    String toLotCode;
}
