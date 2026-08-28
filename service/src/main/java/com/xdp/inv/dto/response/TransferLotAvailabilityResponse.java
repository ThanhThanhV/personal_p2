package com.xdp.inv.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Map;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "Tồn khả dụng của một lô tại nguồn điều chuyển")
public class TransferLotAvailabilityResponse {

    @Schema(description = "ID lô")
    Long lotId;

    @Schema(description = "Mã lô")
    String lotCode;

    @Schema(description = "Ngày nhận lô")
    Instant receiverDate;

    @Schema(description = "Ngày hết hạn lô")
    Instant expiredDate;

    @Schema(description = "Đơn vị gốc của hàng hóa")
    String baseUnit;

    @Schema(description = "Đơn vị UI đang chọn")
    String selectedUnit;

    @Schema(description = "Tồn khả dụng của lô theo đơn vị gốc")
    BigDecimal baseAvailable;

    @Schema(description = "Tồn vật lý của lô trước khi trừ các phiếu TRANSFER đang chờ xử lý")
    BigDecimal availableBeforePendingBase;

    @Schema(description = "Số lượng đơn vị gốc đang được các phiếu TRANSFER khác chờ xử lý sử dụng")
    BigDecimal pendingTransferBase;

    @Schema(description = "Tồn khả dụng của lô theo đơn vị UI đang chọn")
    BigDecimal available;

    @Schema(description = "Tồn khả dụng của lô theo tất cả đơn vị có thể quy đổi")
    Map<String, BigDecimal> availableByUnit;
}
