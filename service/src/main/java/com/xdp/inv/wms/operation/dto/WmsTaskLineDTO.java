package com.xdp.inv.wms.operation.dto;

import com.xdp.scm_inv.sdk.dto.XDPBaseDTO;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;

import java.math.BigDecimal;

@Getter
@Setter
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "Chi tiết một dòng tác vụ vận hành kho WMS")
@FieldDefaults(level = AccessLevel.PRIVATE)
public class WmsTaskLineDTO extends XDPBaseDTO {

    @Schema(description = "ID dòng tác vụ", example = "1002300100")
    Long id;

    @Schema(description = "ID site/chi nhánh thực hiện", example = "10001")
    Long siteId;

    @Schema(description = "Mã site/chi nhánh thực hiện", example = "SITE-HCM")
    String siteCode;

    @Schema(description = "ID kho thực hiện", example = "20001")
    Long warehouseId;

    @Schema(description = "Mã kho thực hiện", example = "WH-HCM")
    String warehouseCode;

    @Schema(description = "ID site đích của tác vụ điều chuyển", example = "10002")
    Long toSiteId;

    @Schema(description = "Mã site đích của tác vụ điều chuyển", example = "SITE-HN")
    String toSiteCode;

    @Schema(description = "ID kho đích của tác vụ điều chuyển", example = "20002")
    Long toWarehouseId;

    @Schema(description = "Mã kho đích của tác vụ điều chuyển", example = "WH-HN")
    String toWarehouseCode;

    @Schema(description = "ID task header", example = "1002300099")
    Long taskId;

    @Schema(description = "ID hàng hóa/vật tư", example = "30001")
    Long itemId;

    @Schema(description = "Mã hàng hóa/vật tư", example = "ITEM-PLASTIC-PP")
    String itemCode;

    @Schema(description = "Tên hàng hóa/vật tư", example = "Hạt nhựa PP nguyên sinh")
    String itemName;

    @Schema(description = "ID lô; PICKING bắt buộc xác định lô, ưu tiên truyền lotCode", example = "40001")
    Long lotId;

    @Schema(description = "Nguồn lấy Picking: ITEM_LOCATION hoặc OFFICIAL_STOCK. Dòng REQ-GI mới không gửi trường này sẽ được tự chọn nguồn đủ tồn theo lô/vị trí; cập nhật dòng cũ giữ nguồn đã lưu.",
            allowableValues = {"ITEM_LOCATION", "OFFICIAL_STOCK"})
    String stockSource;

    @Schema(description = "Mã lô; PICKING bắt buộc có lotCode hoặc lotId, không phụ thuộc item.lotManaged", example = "LOT2026-PP-01")
    String lotCode;

    @Schema(description = "Mã quét lô vật lý tại vị trí; không thay thế lô tồn chính thức", example = "PL-LOT_001-A")
    String locationLotCode;

    @Schema(description = "ID lô đích của tác vụ điều chuyển", example = "40002")
    Long toLotId;

    @Schema(description = "Mã lô đích của tác vụ điều chuyển", example = "LOT2026-PP-02")
    String toLotCode;

    @Schema(description = "ID vị trí nguồn; PICKING bắt buộc truyền ID hoặc mã vị trí cho mọi nguồn tồn", example = "50001")
    Long fromLocationId;

    @Schema(description = "Mã vị trí nguồn cần lấy/di chuyển hàng", example = "LOC-RECEIVING")
    String fromLocationCode;

    @Schema(description = "Tên vị trí nguồn cần lấy/di chuyển hàng", example = "Kệ nhận hàng")
    String fromLocationName;

    @Schema(description = "ID vị trí đích", example = "50002")
    Long toLocationId;

    @Schema(description = "Mã vị trí đích cần cất/chuyển hàng. Chuỗi rỗng được hiểu là chưa chọn mã; có thể resolve bằng toLocationId. Picking CONFIRM_ONLY không bắt buộc vị trí đích.", example = "LOC-ZONE-A-RACK-01")
    String toLocationCode;

    @Schema(description = "Tên vị trí đích cần cất/chuyển hàng", example = "Kệ A - tầng 01")
    String toLocationName;

    @Schema(description = "ID header REQ-GI nguồn của dòng lấy hàng", example = "40001")
    Long requestHeaderId;

    @Schema(description = "ID allocation REQ-GI mà dòng lấy hàng đang sử dụng", example = "60001")
    Long requestAllocationId;

    @Schema(description = "ID ItemWarehouse tồn chính thức sẽ bị trừ khi xuất", example = "70001")
    Long inventoryStockId;

    @Schema(description = "ID vị trí tồn chính thức; có thể khác vị trí lấy vật lý", example = "50000")
    Long inventoryLocationId;

    @Schema(description = "Mã vị trí tồn chính thức; có thể null ở tồn cấp kho", example = "LOC-RECEIVING")
    String inventoryLocationCode;

    @Schema(description = "Tên vị trí tồn chính thức; có thể null ở tồn cấp kho", example = "Vị trí nhận hàng")
    String inventoryLocationName;

    @Schema(description = "Số lượng kế hoạch phải thực hiện", example = "100.00")
    BigDecimal quantity;

    @Schema(description = "Số lượng đã thực hiện", example = "80.00")
    BigDecimal executedQuantity;

    @Schema(description = "Số lượng Picking đã được GI ghi sổ", example = "40.00")
    BigDecimal issuedQuantity;

    @Schema(description = "Số lượng đã lấy nhưng chưa xuất, FE có thể dùng để tạo GI", example = "20.00")
    BigDecimal availableToIssue;

    @Schema(description = "Đơn vị tính", example = "KG")
    String unit;

    @Schema(
            description = "Loại nguồn tham chiếu. Picking do endpoint generate-picking/request tự gán REQ-GI",
            example = "REQ-GI"
    )
    String refType;

    @Schema(description = "Mã header nguồn GR/GI", example = "GI-2026-0001")
    String refHeaderCode;

    @Schema(description = "ID dòng nghiệp vụ gốc trước GR/GI nếu có", example = "1002300098")
    Long refLineId;

    @Schema(description = "ID giao dịch GR/GI trực tiếp tạo dòng task", example = "1002300099")
    Long refId;

    @Schema(
            description = "Trạng thái dòng task",
            allowableValues = {"NEW", "IN_PROGRESS", "COMPLETED", "CANCELLED"},
            example = "NEW"
    )
    String state;

    @Schema(description = "Mô tả hoặc hướng dẫn riêng cho dòng tác vụ")
    String description;
}
