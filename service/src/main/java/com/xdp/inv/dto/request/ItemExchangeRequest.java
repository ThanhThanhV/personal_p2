package com.xdp.inv.dto.request;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import io.swagger.v3.oas.annotations.media.Schema;
import com.xdp.inv.model.ItemExchange;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;
import lombok.*;
import lombok.experimental.FieldDefaults;

import java.math.BigDecimal;

@Setter
@Getter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@JsonIgnoreProperties(ignoreUnknown = true)
@FieldDefaults(level = AccessLevel.PRIVATE)
@Schema(name = "ItemExchangeRequest",
        description = "Cấu hình một cạnh quy đổi có hướng fromUnit → toUnit. Mã đơn vị chỉ gồm A-Z và 0-9.")
@Deprecated(forRemoval = true)
public class ItemExchangeRequest {

    @Schema(description = "Mã hàng hóa; dùng khi không truyền itemId", example = "PHONE-A")
    String itemCode;

    @Schema(description = "ID hàng hóa; được ưu tiên khi truyền đồng thời itemCode", example = "101")
    Long itemId;

    @Schema(description = "Đơn vị nguồn", example = "BOX", requiredMode = Schema.RequiredMode.REQUIRED)
    @NotBlank
    String fromUnit;

    @NotBlank
    @Schema(description = "Đơn vị đích", example = "EA", requiredMode = Schema.RequiredMode.REQUIRED)
    String toUnit;

    @Schema(description = "Số lượng đơn vị đích nhận được từ 1 đơn vị nguồn", example = "10", requiredMode = Schema.RequiredMode.REQUIRED)
    @NotNull
    @DecimalMin(value = "0", inclusive = false)
    BigDecimal rate;

    @Schema(description = "Chỉ cho phép nhập số lượng nguyên theo đơn vị nguồn. Khi tạo/import Item, hệ thống gán "
            + "theo serialRequired: true nếu quản lý serial, false nếu không quản lý serial. "
            + "API cấu hình quy đổi riêng cho phép bật số nguyên với Item không quản lý serial.",
            defaultValue = "false", example = "false")
    Boolean wholeQuantityOnly;

    @Schema(description = "Khóa cấu hình. Rule đơn vị gốc được hệ thống khóa tự động", example = "false")
    Boolean lock;

    public static ItemExchangeRequest of(ItemExchange item, String itemCode) {
        return ItemExchangeRequest.builder()
                .itemId(item.getItemId())
                .itemCode(itemCode)
                .fromUnit(item.getFromUnit())
                .toUnit(item.getToUnit())
                .rate(item.getRate())
                .wholeQuantityOnly(item.getWholeQuantityOnly())
                .lock(item.getLock())
                .build();
    }

}


