package com.xdp.inv.report.stock_card.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.*;

import java.math.BigDecimal;
import java.time.Instant;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Schema(description = "Một dòng giao dịch trong thẻ kho")
public class StockCardRow {

    @Schema(description = "Ngày chứng từ (null = dòng tồn đầu kỳ)")
    private Instant transDate;

    @Schema(description = "Mã giao dịch (inv_header.code)")
    private String invHeaderCode;

    @Schema(description = "Diễn giải")
    private String description;

    @Schema(description = "Loại giao dịch: OPENING / GR / GI / ADJ-IN / ADJ-OUT / TRANSFER / ...")
    private String transactionType;

    @Schema(description = "Số lượng nhập")
    private BigDecimal inboundQty;

    @Schema(description = "Giá trị nhập")
    private BigDecimal inboundAmount;

    @Schema(description = "Số lượng xuất")
    private BigDecimal outboundQty;

    @Schema(description = "Giá trị xuất")
    private BigDecimal outboundAmount;

    @Schema(description = "Tồn số lượng lũy kế tại thời điểm này")
    private BigDecimal runningQty;

    @Schema(description = "Tồn giá trị lũy kế tại thời điểm này")
    private BigDecimal runningAmount;
}
