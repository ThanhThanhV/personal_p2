package com.xdp.inv.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.*;
import lombok.experimental.FieldDefaults;

import java.util.List;

/**
 * Request DTO cho việc điều chỉnh lot
 */
@Setter
@Getter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
public class LotTransferRequest {

    @Schema(description = "Target")
    Long target;

    @Schema(description = "Sources")
    List<TransferItem> sources;

    @Schema(description = "Đơn giá phương pháp")
    String priceMethod;

}
