package com.xdp.inv.wms.operation.dto;

import com.xdp.inv.wms.operation.dto.projection.PutAwaySourceLineProjection;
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
@Schema(description = "Transaction line của GI đã release, kèm số lượng kế hoạch/thực lấy/còn lại để màn hình Picking chọn tham chiếu")
public class WmsPickingSourceLineDTO {

    @Schema(description = "ID InvTransaction của dòng GI; truyền vào WmsTaskLineDTO.refId khi tạo/cập nhật Picking", example = "1002390101")
    private Long id;

    @Schema(description = "ID header của phiếu GI sở hữu transaction", example = "1002390020")
    private Long headerId;

    @Schema(description = "Mã phiếu GI sở hữu transaction", example = "GI-2027-00001")
    private String headerCode;

    @Schema(description = "ID hàng hóa", example = "30001")
    private Long itemId;

    @Schema(description = "Mã hàng hóa", example = "ITEM-001")
    private String itemCode;

    @Schema(description = "Tên hàng hóa", example = "Sản phẩm A")
    private String itemName;

    @Schema(description = "ID site/chi nhánh xuất hàng", example = "10001")
    private Long siteId;

    @Schema(description = "Mã site/chi nhánh xuất hàng", example = "SITE-HCM")
    private String siteCode;

    @Schema(description = "ID kho xuất hàng", example = "20001")
    private Long warehouseId;

    @Schema(description = "Mã kho xuất hàng", example = "WH-HCM")
    private String warehouseCode;

    @Schema(description = "ID lô bị ràng buộc trên dòng GI; null nếu backend được phép chọn lô theo tồn vật lý/FEFO")
    private Long lotId;

    @Schema(description = "Mã lô bị ràng buộc trên dòng GI", example = "LOT-2027-0001", nullable = true)
    private String lotCode;

    @Schema(description = "Số lượng phải xuất của transaction GI", example = "20.000")
    private BigDecimal issueQuantity;

    @Schema(description = "Số lượng transaction đã được phân vào các Picking task còn hiệu lực", example = "12.000")
    private BigDecimal plannedQuantity;

    @Schema(description = "Số lượng đã thực tế lấy của transaction, cộng từ execution ledger trạng thái PICKED/ISSUED", example = "8.000")
    private BigDecimal pickedQuantity;

    @Schema(description = "Số lượng còn được chọn vào Picking mới; bằng max(issueQuantity - plannedQuantity, 0)", example = "8.000")
    private BigDecimal remainingToPlan;

    @Schema(description = "Số lượng transaction còn chưa được lấy thực tế; bằng max(issueQuantity - pickedQuantity, 0)", example = "12.000")
    private BigDecimal remainingToPick;

    @Schema(description = "Đơn vị tính của transaction GI", example = "EA")
    private String unit;

    public static WmsPickingSourceLineDTO from(
            PutAwaySourceLineProjection source,
            BigDecimal planned,
            BigDecimal picked
    ) {
        BigDecimal issue = safe(source.getQuantity());
        BigDecimal plannedQuantity = safe(planned);
        BigDecimal pickedQuantity = safe(picked);
        return WmsPickingSourceLineDTO.builder()
                .id(source.getId())
                .headerId(source.getHeaderId())
                .headerCode(source.getHeaderCode())
                .itemId(source.getItemId())
                .itemCode(source.getItemCode())
                .itemName(source.getItemName())
                .siteId(source.getSiteId())
                .siteCode(source.getSiteCode())
                .warehouseId(source.getWarehouseId())
                .warehouseCode(source.getWarehouseCode())
                .lotId(source.getLotId())
                .lotCode(source.getLotCode())
                .issueQuantity(issue)
                .plannedQuantity(plannedQuantity)
                .pickedQuantity(pickedQuantity)
                .remainingToPlan(issue.subtract(plannedQuantity).max(BigDecimal.ZERO))
                .remainingToPick(issue.subtract(pickedQuantity).max(BigDecimal.ZERO))
                .unit(source.getUnit())
                .build();
    }

    private static BigDecimal safe(BigDecimal value) {
        return value != null ? value : BigDecimal.ZERO;
    }
}
