package com.xdp.scm_inv.sdk.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;

import java.math.BigDecimal;
import java.time.Instant;

@Setter
@Getter
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
// Ty le quy doi
public class ItemExchangeDTO extends XDPBaseDTO {

    @Schema(description = "Mã định danh (ID)")
    Long id;

    @Schema(description = "Mã vật tư / hàng hóa")
    String itemCode;

    @Schema(description = "Internal item ID whose units are converted by this exchange rule; preferred over itemCode")
    Long itemId;

    @Schema(description = "Tỷ lệ/tỷ giá")
    BigDecimal rate;

    @Schema(description = "Bước số lượng được phép nhập")
    BigDecimal quantityStep;

    @Schema(description = "From unit")
    String fromUnit;

    @Schema(description = "To unit")
    String toUnit;

    @Builder.Default
    @Schema(description = "Lock")
    Boolean lock = false;

    public ItemExchangeDTO(Long id, Long itemId, String itemCode, BigDecimal rate, BigDecimal quantityStep, String fromUnit, String toUnit, Boolean lock,
                           Long companyId, Instant createDate, String createBy, Instant modifiedDate,
                           String updateBy, Long version, Integer status) {
        this.id = id;
        this.itemId = itemId;
        this.itemCode = itemCode;
        this.rate = rate;
        this.quantityStep = quantityStep;
        this.fromUnit = fromUnit;
        this.toUnit = toUnit;
        this.lock = lock;
        // Info Audit
        setAuditFields(companyId, createDate, createBy, modifiedDate, updateBy, version, status);
    }

}
