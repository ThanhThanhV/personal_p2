package com.xdp.scm_inv.sdk.dto.response;

import com.xdp.md.sdk.dto.ItemPackagingDTO;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.*;
import lombok.experimental.FieldDefaults;

import java.math.BigDecimal;

/** Kết quả nhận diện barcode quy cách và quy đổi về đơn vị cơ sở của item. */
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
@Schema(name = "PackagingBarcodeResponse", description = "Kết quả resolve barcode quy cách đóng gói")
@Deprecated(forRemoval = true)
public class PackagingBarcodeResponse {

    @Schema(description = "Thông tin quy cách được nhận diện")
    ItemPackagingDTO packaging;

    @Schema(description = "Số lượng theo UOM của barcode", example = "2")
    BigDecimal packagingQuantity;

    @Schema(description = "Đơn vị cơ sở của item", example = "PCS")
    String baseUom;

    @Schema(description = "Số lượng sau khi quy đổi về đơn vị cơ sở", example = "10")
    BigDecimal baseQuantity;
}
