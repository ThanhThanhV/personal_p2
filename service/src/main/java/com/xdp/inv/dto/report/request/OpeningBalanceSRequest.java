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
public class OpeningBalanceSRequest {
    @Schema(description = "Mã vật tư / hàng hóa")
    private String itemCode;
    @Schema(description = "Mã nhà máy / chi nhánh")
    private String siteCode;
    @Schema(description = "Mã kho hàng")
    private String warehouseCode;
    @Schema(description = "Mã location")
    private String locationCode;

    @Builder.Default
    @Schema(description = "Sl nhap dk")
    private BigDecimal slNhapDk = BigDecimal.ZERO;
    @Builder.Default
    @Schema(description = "Gt nhap dk")
    private BigDecimal gtNhapDk = BigDecimal.ZERO;
    @Builder.Default
    @Schema(description = "Sl xuat dk")
    private BigDecimal slXuatDk = BigDecimal.ZERO;
    @Builder.Default
    @Schema(description = "Gt xuat dk")
    private BigDecimal gtXuatDk = BigDecimal.ZERO;
    @Builder.Default
    @Schema(description = "Sl dc tang dk")
    private BigDecimal slDcTangDk = BigDecimal.ZERO;
    @Builder.Default
    @Schema(description = "Gt dc tang dk")
    private BigDecimal gtDcTangDk = BigDecimal.ZERO;
    @Builder.Default
    @Schema(description = "Sl dc giam dk")
    private BigDecimal slDcGiamDk = BigDecimal.ZERO;
    @Builder.Default
    @Schema(description = "Gt dc giam dk")
    private BigDecimal gtDcGiamDk = BigDecimal.ZERO;
    @Builder.Default
    @Schema(description = "Sl dc tu dk")
    private BigDecimal slDcTuDk = BigDecimal.ZERO;
    @Builder.Default
    @Schema(description = "Gt dc tu dk")
    private BigDecimal gtDcTuDk = BigDecimal.ZERO;
    @Builder.Default
    @Schema(description = "Sl dc den dk")
    private BigDecimal slDcDenDk = BigDecimal.ZERO;
    @Builder.Default
    @Schema(description = "Gt dc den dk")
    private BigDecimal gtDcDenDk = BigDecimal.ZERO;
    @Builder.Default
    @Schema(description = "Sl tach giam dk")
    private BigDecimal slTachGiamDk = BigDecimal.ZERO;
    @Builder.Default
    @Schema(description = "Gt tach giam dk")
    private BigDecimal gtTachGiamDk = BigDecimal.ZERO;
    @Builder.Default
    @Schema(description = "Sl tach tang dk")
    private BigDecimal slTachTangDk = BigDecimal.ZERO;
    @Builder.Default
    @Schema(description = "Gt tach tang dk")
    private BigDecimal gtTachTangDk = BigDecimal.ZERO;
    @Builder.Default
    @Schema(description = "Sl gop giam dk")
    private BigDecimal slGopGiamDk = BigDecimal.ZERO;
    @Builder.Default
    @Schema(description = "Gt gop giam dk")
    private BigDecimal gtGopGiamDk = BigDecimal.ZERO;
    @Builder.Default
    @Schema(description = "Sl gop tang dk")
    private BigDecimal slGopTangDk = BigDecimal.ZERO;
    @Builder.Default
    @Schema(description = "Gt gop tang dk")
    private BigDecimal gtGopTangDk = BigDecimal.ZERO;

    // Constructor tiện lợi nếu muốn tạo đối tượng với 4 tham số chính
    public OpeningBalanceSRequest(String itemCode, String siteCode, String warehouseCode, String locationCode) {
        this.itemCode = itemCode;
        this.siteCode = siteCode;
        this.warehouseCode = warehouseCode;
        this.locationCode = locationCode;
        // Các BigDecimal đã có giá trị mặc định nhờ khai báo field
    }

    public static OpeningBalanceSRequest empty(String itemCode, String siteCode, String warehouseCode, String locationCode) {
        return new OpeningBalanceSRequest(itemCode, siteCode, warehouseCode, locationCode);
    }
}
