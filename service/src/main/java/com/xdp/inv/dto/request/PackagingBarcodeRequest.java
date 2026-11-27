package com.xdp.inv.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import lombok.*;
import lombok.experimental.FieldDefaults;

import java.math.BigDecimal;

/** Payload resolve một barcode và quy đổi số lượng quét về base UOM. */
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
@Schema(name = "PackagingBarcodeRequest", description = "Payload quét barcode quy cách")
@Deprecated(forRemoval = true)
public class PackagingBarcodeRequest {

    @NotBlank
    @Schema(description = "Barcode cần nhận diện", example = "18930000000018", requiredMode = Schema.RequiredMode.REQUIRED)
    String barcode;

    @DecimalMin(value = "0", inclusive = false)
    @Builder.Default
    @Schema(description = "Số lượng bao gói được quét/nhập", example = "2")
    BigDecimal quantity = BigDecimal.ONE;
}
