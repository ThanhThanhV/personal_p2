package com.xdp.inv.mobile.dto.filter;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;

@Setter
@Getter
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
public class LotTransactionMobileFilter {

    @Schema(description = "String")
    static final String DEFAULT_STRING = "#";

    @Schema(description = "Int")
    static final Integer DEFAULT_INT = -1;

    @Builder.Default
    @Schema(description = "Key word")
    String keyword = DEFAULT_STRING;

    @Builder.Default
    @Schema(description = "item code")
    String itemCode = DEFAULT_STRING;

    @Builder.Default
    @Schema(description = "lot code")
    String lotCode = DEFAULT_STRING;

    @Builder.Default
    @Schema(description = "Trạng thái hoạt động (1: Hoạt động, 0: Ngừng hoạt động)")
    Integer status = DEFAULT_INT;
}
