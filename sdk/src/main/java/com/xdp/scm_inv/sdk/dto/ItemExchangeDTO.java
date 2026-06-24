package com.xdp.scm_inv.sdk.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;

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

    @Schema(description = "ID vật tư / hàng hóa")
    Long itemId;

    @Schema(description = "Tỷ lệ/tỷ giá")
    Double rate;

    @Schema(description = "From unit")
    String fromUnit;

    @Schema(description = "To unit")
    String toUnit;

    @Builder.Default
    @Schema(description = "Lock")
    boolean lock = false;

    public ItemExchangeDTO(Long id, Long itemId, Double rate, String fromUnit, String toUnit, boolean lock,
                           Long companyId, Instant createDate, String createBy, Instant modifiedDate,
                           String updateBy, Long version, Integer status) {
        this.id = id;
        this.itemId = itemId;
        this.rate = rate;
        this.fromUnit = fromUnit;
        this.toUnit = toUnit;
        this.lock = lock;
        setAuditFields(companyId, createDate, createBy, modifiedDate, updateBy, version, status);
    }

}