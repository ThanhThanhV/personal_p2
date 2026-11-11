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
@Schema(name = "ItemExchangeDTO", description = "Thông tin cấu hình quy đổi đơn vị của một Item")
@Deprecated(forRemoval = true)
public class ItemExchangeDTO extends XDPBaseDTO {

    @Schema(description = "ID cấu hình quy đổi", example = "9001")
    Long id;

    @Schema(description = "Mã hàng hóa", example = "PHONE-A")
    String itemCode;

    @Schema(description = "ID hàng hóa", example = "101")
    Long itemId;

    @Schema(description = "Số lượng đơn vị đích trên 1 đơn vị nguồn", example = "10")
    BigDecimal rate;

    @Builder.Default
    @Schema(description = "Chỉ cho phép nhập số lượng nguyên theo đơn vị nguồn", example = "false")
    Boolean wholeQuantityOnly = false;

    @Schema(description = "Đơn vị nguồn", example = "BOX")
    String fromUnit;

    @Schema(description = "Đơn vị đích", example = "EA")
    String toUnit;

    @Builder.Default
    @Schema(description = "Cấu hình bị khóa, không được xóa hoặc đổi invariant", example = "false")
    Boolean lock = false;

    public ItemExchangeDTO(Long id, Long itemId, String itemCode, BigDecimal rate, Boolean wholeQuantityOnly, String fromUnit, String toUnit, Boolean lock,
                           Long companyId, Instant createDate, String createBy, Instant modifiedDate,
                           String updateBy, Long version, Integer status) {
        this.id = id;
        this.itemId = itemId;
        this.itemCode = itemCode;
        this.rate = rate;
        this.wholeQuantityOnly = wholeQuantityOnly;
        this.fromUnit = fromUnit;
        this.toUnit = toUnit;
        this.lock = lock;
        // Info Audit
        setAuditFields(companyId, createDate, createBy, modifiedDate, updateBy, version, status);
    }

}
