package com.xdp.inv.wms.request.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.xdp.inv.model.LotMaster;
import com.xdp.inv.wms.request.model.WmsRequestLine;
import com.xdp.scm_inv.sdk.dto.ItemDTO;
import com.xdp.scm_inv.sdk.dto.WarehouseDTO;
import com.xdp.scm_inv.sdk.dto.WarehouseLocationDTO;
import com.xdp.scm_inv.sdk.dto.XDPBaseDTO;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;

import java.math.BigDecimal;
import java.util.List;

@Setter
@Getter
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
@JsonIgnoreProperties(ignoreUnknown = true)
@Schema(description = "Chi tiết Yêu cầu Nhập/Xuất kho (Planning Request Line)")
public class WmsRequestLineDTO extends XDPBaseDTO {

    /** Tạo DTO dùng cho batch-save từ dòng yêu cầu đã được enrich mã master data. */
    public static WmsRequestLineDTO forBatchSave(
            WmsRequestLine line,
            Long headerId,
            ItemDTO item,
            WarehouseDTO warehouse,
            WarehouseLocationDTO location,
            LotMaster lot
    ) {
        return WmsRequestLineDTO.builder()
                .id(line.getId())
                .headerId(headerId)
                .companyId(line.getCompanyId())
                .requestCode(line.getRequestCode())
                .itemCode(item != null ? item.getCode() : null)
                .reqQuantity(toDouble(line.getReqQuantity()))
                .executedQuantity(toDouble(line.getExecutedQuantity()))
                .usedQuantity(toDouble(safe(line.getExecutedQuantity())))
                .cancelledQuantity(toDouble(line.getCancelledQuantity()))
                .remainingQuantity(toDouble(remainingQuantity(line)))
                .unit(line.getUnit())
                .warehouseCode(warehouse != null ? warehouse.getCode() : null)
                .locationCode(location != null ? location.getCode() : null)
                .lotCode(lot != null ? lot.getCode() : null)
                .prdOrdId(line.getPrdOrdId())
                .prdOrdCode(line.getPrdOrdCode())
                .status(line.getStatus())
                .createBy(line.getCreateBy())
                .updateBy(line.getUpdateBy())
                .createDate(line.getCreateDate())
                .modifiedDate(line.getModifiedDate())
                .version(line.getVersion())
                .isNew(true)
                .build();
    }

    /** Tạo DTO chi tiết đầy đủ để trả về màn hình yêu cầu kho. */
    public static WmsRequestLineDTO detailed(
            WmsRequestLine line,
            int lineNo,
            ItemDTO item,
            String siteCode,
            WarehouseDTO warehouse,
            WarehouseLocationDTO location,
            String toSiteCode,
            WarehouseDTO toWarehouse,
            WarehouseLocationDTO toLocation,
            LotMaster lot
    ) {
        return WmsRequestLineDTO.builder()
                .id(line.getId())
                .companyId(line.getCompanyId())
                .headerId(line.getHeaderId())
                .requestCode(line.getRequestCode())
                .headerCode(line.getRequestCode())
                .lineNo(lineNo)
                .itemId(line.getItemId())
                .itemCode(item != null ? item.getCode() : null)
                .itemType(line.getItemType())
                .reqQuantity(toDouble(line.getReqQuantity()))
                .executedQuantity(toDouble(line.getExecutedQuantity()))
                .usedQuantity(toDouble(safe(line.getExecutedQuantity())))
                .cancelledQuantity(toDouble(line.getCancelledQuantity()))
                .remainingQuantity(toDouble(remainingQuantity(line)))
                .unit(line.getUnit())
                .secondaryUnit(line.getSecondaryUnit())
                .secondaryQuantity(toDouble(line.getSecondaryQuantity()))
                .unitPrice(toDouble(line.getUnitPrice()))
                .amount(toDouble(line.getAmount()))
                .siteId(line.getSiteId())
                .siteCode(siteCode)
                .toSiteId(line.getToSiteId())
                .toSiteCode(toSiteCode)
                .warehouseId(line.getWarehouseId())
                .warehouseCode(warehouse != null ? warehouse.getCode() : null)
                .locationId(line.getLocationId())
                .locationCode(location != null ? location.getCode() : null)
                .toWarehouseId(line.getToWarehouseId())
                .toWarehouseCode(toWarehouse != null ? toWarehouse.getCode() : null)
                .toLocationId(line.getToLocationId())
                .toLocationCode(toLocation != null ? toLocation.getCode() : null)
                .lotId(line.getLotId())
                .lotCode(lot != null ? lot.getCode() : null)
                .refHeaderCode(line.getRefHeaderCode())
                .refType(line.getRefType())
                .refId(line.getRefId())
                .prdOrdId(line.getPrdOrdId())
                .prdOrdCode(line.getPrdOrdCode())
                .description(line.getDescription())
                .status(line.getStatus())
                .createBy(line.getCreateBy())
                .updateBy(line.getUpdateBy())
                .createDate(line.getCreateDate())
                .modifiedDate(line.getModifiedDate())
                .version(line.getVersion())
                .build();
    }

    private static Double toDouble(java.math.BigDecimal value) {
        return value != null ? value.doubleValue() : null;
    }

    private static BigDecimal remainingQuantity(WmsRequestLine line) {
        return safe(line.getReqQuantity())
                .subtract(safe(line.getExecutedQuantity()))
                .subtract(safe(line.getCancelledQuantity()))
                .max(BigDecimal.ZERO);
    }

    private static BigDecimal safe(BigDecimal value) {
        return value != null ? value : BigDecimal.ZERO;
    }

    @Schema(description = "ID header liên kết (Khóa ngoại bắt buộc)")
    Long headerId;

    @Schema(description = "Mã yêu cầu kho liên kết (Mã Phiếu Header)")
    String requestCode;

    @Schema(description = "Mã Phiếu Header liên kết (Alias của requestCode)")
    String headerCode;

    public String getHeaderCode() {
        return headerCode != null ? headerCode : requestCode;
    }

    public String getRequestCode() {
        return requestCode != null ? requestCode : headerCode;
    }

    @Schema(description = "Số thứ tự dòng chi tiết")
    Integer lineNo;

    @Schema(description = "ID vật tư")
    Long itemId;

    @Schema(description = "Mã vật tư")
    String itemCode;

    @Schema(description = "Loại vật tư")
    String itemType;

    @Schema(description = "Số lượng yêu cầu (ĐVT chính)")
    Double reqQuantity;

    @Schema(description = "Số lượng đã thực xuất/nhập thực tế")
    @Builder.Default
    Double executedQuantity = 0D;

    @Schema(
            description = "Số lượng yêu cầu đã được sử dụng bởi chứng từ nhập/xuất kho đã phê duyệt; alias chỉ đọc của executedQuantity",
            accessMode = Schema.AccessMode.READ_ONLY
    )
    @Builder.Default
    Double usedQuantity = 0D;

    @Schema(description = "Số lượng đã đóng/hủy và không còn được phép nhập hoặc xuất")
    @Builder.Default
    Double cancelledQuantity = 0D;

    @Schema(
            description = "Số lượng còn có thể sử dụng: max(reqQuantity - executedQuantity - cancelledQuantity, 0)",
            accessMode = Schema.AccessMode.READ_ONLY
    )
    @Builder.Default
    Double remainingQuantity = 0D;

    @Schema(description = "Đơn vị tính chính")
    String unit;

    @Schema(description = "Đơn vị tính phụ")
    String secondaryUnit;

    @Schema(description = "Số lượng theo ĐVT phụ")
    Double secondaryQuantity;

    @Schema(description = "Đơn giá")
    Double unitPrice;

    @Schema(description = "Thành tiền")
    Double amount;

    @Schema(description = "ID nhà máy nguồn (Site)")
    Long siteId;

    @Schema(description = "Mã nhà máy nguồn (Site)")
    String siteCode;

    @Schema(description = "ID kho yêu cầu (Nguồn)")
    Long warehouseId;

    @Schema(description = "Mã kho yêu cầu (Nguồn)")
    String warehouseCode;

    @Schema(description = "ID vị trí nguồn; với REQ-GI đây là vị trí tồn chính thức trong item_warehouse, cấp kho phải để null và không truyền vị trí cất hàng")
    Long locationId;

    @Schema(description = "Mã vị trí nguồn; với REQ-GI là vị trí tồn chính thức, còn vị trí vật lý A/B/C được chọn ở Picking qua locationOptions")
    String locationCode;

    @Schema(description = "ID nhà máy đích")
    Long toSiteId;

    @Schema(description = "Mã nhà máy đích (đối với điều chuyển)")
    String toSiteCode;

    @Schema(description = "ID kho đích")
    Long toWarehouseId;

    @Schema(description = "Mã kho đích (đối với điều chuyển)")
    String toWarehouseCode;

    @Schema(description = "ID vị trí đích")
    Long toLocationId;

    @Schema(description = "Mã vị trí đích (đối với điều chuyển)")
    String toLocationCode;

    @Schema(description = "Lot nguồn tùy chọn của REQ-TRANSFER; nếu có thì TRANSFER chỉ được dùng lot này")
    Long lotId;

    @Schema(description = "Mã lot nguồn tùy chọn của REQ-TRANSFER; item không quản lý lot để trống")
    String lotCode;

    @Schema(description = "Mã chứng từ Header gốc (PO Header code)")
    String refHeaderCode;

    String refType;

    @Schema(description = "ID dòng chứng từ gốc (PO line / SO line)")
    Long refId;

    @Schema(description = "ID lệnh sản xuất MRP sở hữu dòng nguyên vật liệu này", example = "677118891727616")
    Long prdOrdId;

    @Schema(description = "Mã lệnh sản xuất snapshot để hiển thị và tra cứu tại Kho", example = "PRO-2026-08-000060")
    String prdOrdCode;

    @Schema(description = "Ghi chú dòng")
    String description;

}
