package com.xdp.inv.dto.report.request;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.*;
import lombok.experimental.FieldDefaults;

import java.math.BigDecimal;

@Setter
@Getter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@FieldDefaults(level = AccessLevel.PRIVATE)
public class OpeningBalanceSRequest {
    @Schema(description = "ID vật tư / hàng hóa")
    private Long itemId;
    @Schema(description = "ID nhà máy / chi nhánh")
    private Long siteId;
    @Schema(description = "ID kho hàng")
    private Long warehouseId;
    @Schema(description = "ID location")
    private Long LocationId;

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
    public OpeningBalanceSRequest(Long itemId, Long siteId, Long warehouseId, Long LocationId) {
        this.itemId = itemId;
        this.siteId = siteId;
        this.warehouseId = warehouseId;
        this.LocationId = LocationId;
        // Các BigDecimal đã có giá trị mặc định nhờ khai báo field
    }

    public static OpeningBalanceSRequest empty(Long itemId, Long siteId, Long warehouseId, Long LocationId) {
        return new OpeningBalanceSRequest(itemId, siteId, warehouseId, LocationId);
    }
}
