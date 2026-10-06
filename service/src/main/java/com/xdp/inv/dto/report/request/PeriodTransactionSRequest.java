package com.xdp.inv.dto.report.request;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.*;
import lombok.experimental.FieldDefaults;

import java.math.BigDecimal;

/**
 * @deprecated Legacy report component scheduled for removal.
 */
@Deprecated(forRemoval = true)
@Setter
@Getter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@FieldDefaults(level = AccessLevel.PRIVATE)
public class PeriodTransactionSRequest {
    @Schema(description = "ID vật tư / hàng hóa")
    @Deprecated
    private Long itemId;
    @Schema(description = "Mã vật tư / hàng hóa")
    private String itemCode;

    @Schema(description = "ID nhà máy / chi nhánh")
    @Deprecated
    private Long siteId;
    @Schema(description = "Mã nhà máy / chi nhánh")
    private String siteCode;

    @Schema(description = "ID kho hàng")
    @Deprecated
    private Long warehouseId;
    @Schema(description = "Mã kho hàng")
    private String warehouseCode;

    @Schema(description = "ID vị trí kho (Zone/Rack/Row)")
    @Deprecated
    private Long locationId;
    @Schema(description = "Mã vị trí kho (Zone/Rack/Row)")
    private String locationCode;

    @Schema(description = "Kỳ kế toán / Kỳ hạch toán (yyyyMM)")
    private String period;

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
    public PeriodTransactionSRequest(String itemCode, String siteCode, String warehouseCode, String locationCode, String period) {
        this.itemCode = itemCode;
        this.siteCode = siteCode;
        this.warehouseCode = warehouseCode;
        this.locationCode = locationCode;
        this.period = period;
    }
}
