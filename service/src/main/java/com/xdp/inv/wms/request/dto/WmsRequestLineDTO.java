package com.xdp.inv.wms.request.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.xdp.scm_inv.sdk.dto.XDPBaseDTO;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;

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

    @Schema(description = "ID vị trí ô kệ yêu cầu (Nguồn)")
    Long locationId;

    @Schema(description = "Mã vị trí ô kệ yêu cầu (Nguồn)")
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

    @Schema(description = "ID số lô yêu cầu")
    Long lotId;

    @Schema(description = "Mã số lô yêu cầu")
    String lotCode;

    @Schema(description = "Mã chứng từ Header gốc (PO Header code)")
    String refHeaderCode;

    @Schema(description = "Mã dòng chứng từ gốc (PO Line code)")
    String refCode;

    @Schema(description = "ID dòng chứng từ gốc (PO line / SO line)")
    Long refLineId;

    @Schema(description = "Ghi chú dòng")
    String description;

}
