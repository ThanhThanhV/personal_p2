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
public class OpeningBalanceRequest {
    private Long itemId;
    private Long siteId;
    private Long warehouseId;

    @Builder.Default
    private Boolean canceled = false;
    @Builder.Default
    private BigDecimal slNhapDk = BigDecimal.ZERO;
    @Builder.Default
    private BigDecimal gtNhapDk = BigDecimal.ZERO;
    @Builder.Default
    private BigDecimal slXuatDk = BigDecimal.ZERO;
    @Builder.Default
    private BigDecimal gtXuatDk = BigDecimal.ZERO;
    @Builder.Default
    private BigDecimal slDcTangDk = BigDecimal.ZERO;
    @Builder.Default
    private BigDecimal gtDcTangDk = BigDecimal.ZERO;
    @Builder.Default
    private BigDecimal slDcGiamDk = BigDecimal.ZERO;
    @Builder.Default
    private BigDecimal gtDcGiamDk = BigDecimal.ZERO;
    @Builder.Default
    private BigDecimal slDcTuDk = BigDecimal.ZERO;
    @Builder.Default
    private BigDecimal gtDcTuDk = BigDecimal.ZERO;
    @Builder.Default
    private BigDecimal slDcDenDk = BigDecimal.ZERO;
    @Builder.Default
    private BigDecimal gtDcDenDk = BigDecimal.ZERO;
    @Builder.Default
    private BigDecimal slTachGiamDk = BigDecimal.ZERO;
    @Builder.Default
    private BigDecimal gtTachGiamDk = BigDecimal.ZERO;
    @Builder.Default
    private BigDecimal slTachTangDk = BigDecimal.ZERO;
    @Builder.Default
    private BigDecimal gtTachTangDk = BigDecimal.ZERO;
    @Builder.Default
    private BigDecimal slGopGiamDk = BigDecimal.ZERO;
    @Builder.Default
    private BigDecimal gtGopGiamDk = BigDecimal.ZERO;
    @Builder.Default
    private BigDecimal slGopTangDk = BigDecimal.ZERO;
    @Builder.Default
    private BigDecimal gtGopTangDk = BigDecimal.ZERO;

    // Constructor tiện lợi nếu muốn tạo đối tượng với 3 tham số chính
    public OpeningBalanceRequest(Long itemId, Long siteId, Long warehouseId) {
        this.itemId = itemId;
        this.siteId = siteId;
        this.warehouseId = warehouseId;
        // Các BigDecimal đã có giá trị mặc định nhờ khai báo field
    }

    public static OpeningBalanceRequest empty(Long itemId, Long siteId, Long warehouseId) {
        return new OpeningBalanceRequest(itemId, siteId, warehouseId);
    }
}