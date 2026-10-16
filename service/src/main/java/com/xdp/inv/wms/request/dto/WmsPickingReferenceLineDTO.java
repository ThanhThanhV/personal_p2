package com.xdp.inv.wms.request.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Builder;
import lombok.Data;

import java.math.BigDecimal;
import java.util.List;

@Data
@Builder
@Schema(description = "Dòng tham chiếu Picking đã được backend bung theo vị trí vật lý và lô")
public class WmsPickingReferenceLineDTO {

    @Schema(description = "Khóa duy nhất của dòng gợi ý: requestLineId:fromLocationId:lotId:stockSource", example = "70001:50001:40001:ITEM_LOCATION")
    String rowKey;

    @Schema(description = "ID phiếu yêu cầu xuất kho REQ-GI nguồn", example = "60001")
    Long requestHeaderId;

    @Schema(description = "Mã phiếu yêu cầu xuất kho REQ-GI nguồn", example = "REQ-GI-00001")
    String requestHeaderCode;

    @Schema(description = "ID dòng REQ-GI nguồn; nhiều dòng vị trí có thể cùng tham chiếu ID này", example = "70001")
    Long requestLineId;

    @Schema(description = "Loại tham chiếu dùng khi lưu WMS task", example = "REQ-GI", allowableValues = {"REQ-GI"})
    String refType;

    @Schema(description = "Alias của requestLineId để FE có thể gửi trực tiếp sang WmsTaskLineDTO.refId", example = "70001")
    Long refId;

    @Schema(description = "Các allocation REQ-GI đang hiệu lực; BE tự chọn allocation phù hợp khi lưu", example = "[80001]")
    List<Long> requestAllocationIds;

    @Schema(description = "ID hàng hóa cần lấy", example = "10001")
    Long itemId;

    @Schema(description = "Mã hàng hóa cần lấy", example = "ZIMJI")
    String itemCode;

    @Schema(description = "Tên hàng hóa cần lấy", example = "ZimJi")
    String itemName;

    @Schema(description = "ID site nguồn", example = "20001")
    Long siteId;

    @Schema(description = "Mã site nguồn", example = "SITE-HCM")
    String siteCode;

    @Schema(description = "ID kho nguồn", example = "30001")
    Long warehouseId;

    @Schema(description = "Mã kho nguồn", example = "WH-HCM")
    String warehouseCode;

    @Schema(description = "Đơn vị tính", example = "EA")
    String unit;

    @Schema(description = "ID vị trí vật lý cần lấy hàng", example = "50001")
    Long fromLocationId;

    @Schema(description = "Mã vị trí vật lý cần lấy hàng", example = "A-01")
    String fromLocationCode;

    @Schema(description = "Tên vị trí vật lý cần lấy hàng", example = "Kệ A - ô 01")
    String fromLocationName;

    @Schema(description = "Loại vị trí vật lý nguồn", example = "STORAGE")
    String locationType;

    @Schema(description = "ID lô đang nằm tại vị trí nguồn", example = "40001")
    Long lotId;

    String stockSource;

    @Schema(description = "Mã lô cần lấy", example = "LOT_001")
    String lotCode;

    @Schema(description = "Mã lô vật lý tại vị trí dùng cho Web/Mobile quét", example = "PL-LOT_001-A")
    String locationLotCode;

    @Schema(description = "ID vị trí đích của Picking; có thể null khi CONFIRM_ONLY hoặc chưa chọn staging", example = "50099", nullable = true)
    Long toLocationId;

    @Schema(description = "Mã vị trí đích/staging của Picking", example = "STAGING-OUT", nullable = true)
    String toLocationCode;

    @Schema(description = "Tên vị trí đích/staging của Picking", example = "Khu chờ xuất", nullable = true)
    String toLocationName;

    @Schema(description = "Vị trí của bucket tồn chính thức; null khi tồn được quản lý cấp kho")
    Long inventoryLocationId;

    @Schema(description = "Mã vị trí của bucket tồn chính thức; không phải vị trí lấy vật lý", example = "STOCK-BIN-01", nullable = true)
    String inventoryLocationCode;

    @Schema(description = "Tên vị trí của bucket tồn chính thức", example = "Ô tồn chính thức", nullable = true)
    String inventoryLocationName;

    @Schema(description = "Số lượng vật lý còn có thể lập Picking tại vị trí/lô này", example = "30.000")
    BigDecimal physicalAvailable;

    @Schema(description = "Số lượng BE đề xuất lấy tại vị trí/lô này", example = "30.000")
    BigDecimal suggestedQuantity;

    @Schema(description = "Tổng số lượng yêu cầu trên dòng REQ-GI", example = "100.0")
    Double requestedQuantity;

    @Schema(description = "Số lượng đã được đưa vào các Picking còn hiệu lực", example = "0.0")
    Double plannedQuantity;

    @Schema(description = "Số lượng đã lấy thực tế", example = "0.0")
    Double pickedQuantity;

    @Schema(description = "Số lượng dòng REQ-GI còn được phép lập Picking", example = "100.0")
    Double remainingToPlan;
}
