package com.xdp.inv.report.stock_card.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.*;

import java.math.BigDecimal;
import java.util.List;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Schema(description = "Thẻ kho theo từng vật tư / site")
public class StockCardResponse {

    @Schema(description = "Mã vật tư / hàng hóa")
    private String itemCode;

    @Schema(description = "Tên vật tư / hàng hóa")
    private String itemName;

    @Schema(description = "Đơn vị tính")
    private String unitName;

    @Schema(description = "Nhóm hàng hóa")
    private String itemGroup;

    @Schema(description = "Loại hàng hóa")
    private String itemType;

    @Schema(description = "Mã site")
    private String siteCode;

    @Schema(description = "Tên site")
    private String siteName;

    @Schema(description = "Tồn đầu kỳ — số lượng")
    private BigDecimal slTonDau;

    @Schema(description = "Tồn đầu kỳ — giá trị")
    private BigDecimal gtTonDau;

    @Schema(description = "Phát sinh nhập trong kỳ — số lượng")
    private BigDecimal slPsNhap;

    @Schema(description = "Phát sinh nhập trong kỳ — giá trị")
    private BigDecimal gtPsNhap;

    @Schema(description = "Phát sinh xuất trong kỳ — số lượng")
    private BigDecimal slPsXuat;

    @Schema(description = "Phát sinh xuất trong kỳ — giá trị")
    private BigDecimal gtPsXuat;

    @Schema(description = "Tồn cuối kỳ — số lượng")
    private BigDecimal slTonCuoi;

    @Schema(description = "Tồn cuối kỳ — giá trị")
    private BigDecimal gtTonCuoi;

    @Schema(description = "Chi tiết từng giao dịch trong kỳ (bao gồm dòng OPENING đầu tiên)")
    private List<StockCardRow> rows;
}
