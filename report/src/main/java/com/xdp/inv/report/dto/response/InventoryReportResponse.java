package com.xdp.inv.report.dto.response;

import com.fasterxml.jackson.annotation.JsonIgnore;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.experimental.FieldDefaults;

import java.math.BigDecimal;

@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
@Schema(name = "InventoryReportResponse", description = "Một dòng báo cáo nhập xuất tồn")
public class InventoryReportResponse {

    @Schema(description = "Nhóm số liệu", example = "1 - Tồn đầu kỳ")
    String transactionType;

    @Schema(description = "Loại số liệu", example = "A - Số lượng")
    String numberType;

    @Schema(description = "Tên nhà máy", example = "Nhà máy Hồ Chí Minh")
    String siteName;

    @Schema(description = "Tên kho", example = "Kho nguyên vật liệu")
    String warehouseName;

    @Schema(description = "Mã hàng hóa", example = "ITEM-001")
    String itemCode;

    @Schema(description = "Tên hàng hóa", example = "Thép cuộn")
    String itemName;

    @Schema(description = "Nhóm hàng hóa")
    String itemGroup;

    @Schema(description = "Loại hàng hóa")
    String itemType;

    @Schema(description = "Tên đơn vị tính", example = "Kilogram")
    String unitName;

    @Schema(description = "Kỳ báo cáo; yyyyMM nếu cùng tháng, hoặc yyyy-MM-dd_yyyy-MM-dd nếu qua nhiều tháng")
    String period;

    @Schema(description = "Giá trị của dòng báo cáo")
    BigDecimal itemTypeTotalValue;

    @Schema(description = "Chứng từ đã hủy; để trống đối với dòng tổng hợp")
    Boolean canceled;

    @Schema(description = "Mã tham chiếu; để trống đối với dòng tổng hợp")
    String refCode;

    @Schema(description = "Loại tham chiếu; để trống đối với dòng tổng hợp")
    String refType;

    @Schema(hidden = true)
    @JsonIgnore
    String unitCode;
}
