package com.xdp.inv.dto.report.request;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.*;
import lombok.experimental.FieldDefaults;

import java.math.BigDecimal;

/**
 * Shared with inventory-report-by-site; keep when removing deprecated report components.
 */
@Setter
@Getter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@FieldDefaults(level = AccessLevel.PRIVATE)
public class PeriodTransactionRequest {
    @Schema(description = "ID vật tư / hàng hóa")
    private Long itemId;

    @Schema(description = "ID nhà máy / chi nhánh")
    private Long siteId;

    @Schema(description = "ID kho hàng")
    private Long warehouseId;

    @Schema(description = "Kỳ kế toán / Kỳ hạch toán (yyyyMM)")
    private String period;

    @Builder.Default
    @Schema(description = "Canceled")
    private Boolean Canceled = false;
    @Builder.Default
    @Schema(description = "Sl nhap tk")
    private BigDecimal slNhapTk = BigDecimal.ZERO;
    @Builder.Default
    @Schema(description = "Gt nhap tk")
    private BigDecimal gtNhapTk = BigDecimal.ZERO;
    @Builder.Default
    @Schema(description = "Sl xuat tk")
    private BigDecimal slXuatTk = BigDecimal.ZERO;
    @Builder.Default
    @Schema(description = "Gt xuat tk")
    private BigDecimal gtXuatTk = BigDecimal.ZERO;
    @Builder.Default
    @Schema(description = "Sl dc tang tk")
    private BigDecimal slDcTangTk = BigDecimal.ZERO;
    @Builder.Default
    @Schema(description = "Gt dc tang tk")
    private BigDecimal gtDcTangTk = BigDecimal.ZERO;
    @Builder.Default
    @Schema(description = "Sl dc giam tk")
    private BigDecimal slDcGiamTk = BigDecimal.ZERO;
    @Builder.Default
    @Schema(description = "Gt dc giam tk")
    private BigDecimal gtDcGiamTk = BigDecimal.ZERO;
    @Builder.Default
    @Schema(description = "Sl dc tu tk")
    private BigDecimal slDcTuTk = BigDecimal.ZERO;
    @Builder.Default
    @Schema(description = "Gt dc tu tk")
    private BigDecimal gtDcTuTk = BigDecimal.ZERO;
    @Builder.Default
    @Schema(description = "Sl dc den tk")
    private BigDecimal slDcDenTk = BigDecimal.ZERO;
    @Builder.Default
    @Schema(description = "Gt dc den tk")
    private BigDecimal gtDcDenTk = BigDecimal.ZERO;
    @Builder.Default
    @Schema(description = "Sl tach giam tk")
    private BigDecimal slTachGiamTk = BigDecimal.ZERO;
    @Builder.Default
    @Schema(description = "Gt tach giam tk")
    private BigDecimal gtTachGiamTk = BigDecimal.ZERO;
    @Builder.Default
    @Schema(description = "Sl tach tang tk")
    private BigDecimal slTachTangTk = BigDecimal.ZERO;
    @Builder.Default
    @Schema(description = "Gt tach tang tk")
    private BigDecimal gtTachTangTk = BigDecimal.ZERO;
    @Builder.Default
    @Schema(description = "Sl gop giam tk")
    private BigDecimal slGopGiamTk = BigDecimal.ZERO;
    @Builder.Default
    @Schema(description = "Gt gop giam tk")
    private BigDecimal gtGopGiamTk = BigDecimal.ZERO;
    @Builder.Default
    @Schema(description = "Sl gop tang tk")
    private BigDecimal slGopTangTk = BigDecimal.ZERO;
    @Builder.Default
    @Schema(description = "Gt gop tang tk")
    private BigDecimal gtGopTangTk = BigDecimal.ZERO;

    // Constructor tiện lợi
    public PeriodTransactionRequest(Long itemId, Long siteId, Long warehouseId, String period) {
        this.itemId = itemId;
        this.siteId = siteId;
        this.warehouseId = warehouseId;
        this.period = period;
    }
}