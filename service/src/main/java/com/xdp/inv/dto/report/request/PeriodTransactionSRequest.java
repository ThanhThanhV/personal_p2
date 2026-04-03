package com.xdp.inv.dto.report.request;

import lombok.*;
import lombok.experimental.FieldDefaults;

import java.math.BigDecimal;

@Setter
@Getter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@FieldDefaults(level = AccessLevel.PRIVATE)
public class PeriodTransactionSRequest {
    private Long itemId;
    private Long siteId;
    private Long warehouseId;
    private Long locationId;
    private String period;

    @Builder.Default
    private BigDecimal slNhapTk = BigDecimal.ZERO;
    @Builder.Default
    private BigDecimal gtNhapTk = BigDecimal.ZERO;
    @Builder.Default
    private BigDecimal slXuatTk = BigDecimal.ZERO;
    @Builder.Default
    private BigDecimal gtXuatTk = BigDecimal.ZERO;
    @Builder.Default
    private BigDecimal slDcTangTk = BigDecimal.ZERO;
    @Builder.Default
    private BigDecimal gtDcTangTk = BigDecimal.ZERO;
    @Builder.Default
    private BigDecimal slDcGiamTk = BigDecimal.ZERO;
    @Builder.Default
    private BigDecimal gtDcGiamTk = BigDecimal.ZERO;
    @Builder.Default
    private BigDecimal slDcTuTk = BigDecimal.ZERO;
    @Builder.Default
    private BigDecimal gtDcTuTk = BigDecimal.ZERO;
    @Builder.Default
    private BigDecimal slDcDenTk = BigDecimal.ZERO;
    @Builder.Default
    private BigDecimal gtDcDenTk = BigDecimal.ZERO;
    @Builder.Default
    private BigDecimal slTachGiamTk = BigDecimal.ZERO;
    @Builder.Default
    private BigDecimal gtTachGiamTk = BigDecimal.ZERO;
    @Builder.Default
    private BigDecimal slTachTangTk = BigDecimal.ZERO;
    @Builder.Default
    private BigDecimal gtTachTangTk = BigDecimal.ZERO;
    @Builder.Default
    private BigDecimal slGopGiamTk = BigDecimal.ZERO;
    @Builder.Default
    private BigDecimal gtGopGiamTk = BigDecimal.ZERO;
    @Builder.Default
    private BigDecimal slGopTangTk = BigDecimal.ZERO;
    @Builder.Default
    private BigDecimal gtGopTangTk = BigDecimal.ZERO;

    // Constructor tiện lợi
    public PeriodTransactionSRequest(Long itemId, Long siteId, Long warehouseId, Long locationId, String period) {
        this.itemId = itemId;
        this.siteId = siteId;
        this.warehouseId = warehouseId;
        this.locationId = locationId;
        this.period = period;
    }
}
