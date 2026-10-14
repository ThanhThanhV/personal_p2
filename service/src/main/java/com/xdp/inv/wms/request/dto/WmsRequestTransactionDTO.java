package com.xdp.inv.wms.request.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.*;
import lombok.experimental.FieldDefaults;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * Dòng giao dịch kho đã ghi sổ thực hiện cho một dòng yêu cầu WMS:
 * GI xuất theo REQ-GI (qua WmsRequestFulfillment ISSUED), GR nhập theo REQ-GR (InvTransaction.refId = dòng yêu cầu).
 */
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "Giao dịch xuất/nhập kho đã ghi sổ của dòng yêu cầu kho WMS")
@FieldDefaults(level = AccessLevel.PRIVATE)
public class WmsRequestTransactionDTO {

    @Schema(description = "ID yêu cầu kho")
    Long requestHeaderId;

    @Schema(description = "ID dòng yêu cầu kho")
    Long requestLineId;

    @Schema(description = "Loại giao dịch kho", example = "GI")
    String transaction;

    @Schema(description = "ID phiếu kho")
    Long invHeaderId;

    @Schema(description = "ID dòng giao dịch kho")
    Long invTransactionId;

    @Schema(description = "Mã phiếu kho", example = "GI-2026-10-000123")
    String invCode;

    @Schema(description = "Ngày giao dịch")
    Instant transDate;

    @Schema(description = "Ngày chứng từ")
    Instant documentDate;

    @Schema(description = "Trạng thái phiếu kho")
    Integer status;

    @Schema(description = "Phiếu đã có chứng từ huỷ")
    Boolean canceled;

    @Schema(description = "ID hàng hoá")
    Long itemId;

    @Schema(description = "Số lượng xuất / nhập thực tế của dòng yêu cầu trên giao dịch này")
    BigDecimal quantity;

    @Schema(description = "Đơn vị tính")
    String unit;

    @Schema(description = "Đơn giá vốn của giao dịch")
    BigDecimal unitCost;
}
