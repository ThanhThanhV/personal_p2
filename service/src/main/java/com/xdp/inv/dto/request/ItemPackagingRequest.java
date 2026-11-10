package com.xdp.inv.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.*;
import lombok.*;
import lombok.experimental.FieldDefaults;

import java.math.BigDecimal;

/** Payload tạo hoặc cập nhật một cấp quy cách đóng gói. */
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
@Schema(name = "ItemPackagingRequest", description = "Payload quy cách đóng gói vật tư")
@Deprecated(forRemoval = true)
public class ItemPackagingRequest {

    @Schema(description = "ID tạm do FE cấp để đối chiếu đúng dòng khi import", example = "-1001")
    Long id;

    @NotBlank
    @Size(max = 50)
    @Schema(description = "Mã quy cách", example = "LAPTOP-01-BOX", requiredMode = Schema.RequiredMode.REQUIRED)
    String code;

    @NotBlank
    @Size(max = 50)
    @Schema(description = "Mã vật tư", example = "LAPTOP-01", requiredMode = Schema.RequiredMode.REQUIRED)
    String itemCode;

    @NotBlank
    @Size(max = 30)
    @Schema(description = "Đơn vị tính", example = "BOX", requiredMode = Schema.RequiredMode.REQUIRED)
    String uom;

    @NotBlank
    @Size(max = 30)
    @Schema(description = "Cấp đóng gói", allowableValues = {"EACH", "INNER", "CASE", "PALLET"})
    String packagingType;

    @Size(max = 100)
    @Schema(description = "Barcode; có thể trống nếu source là INTERNAL")
    String barcode;

    @Size(max = 30)
    @Schema(description = "Nguồn barcode", allowableValues = {"MANUFACTURER", "SUPPLIER", "INTERNAL"})
    String barcodeSource;

    @Size(max = 30)
    @Schema(description = "Loại barcode", allowableValues = {"EAN13", "UPC", "GTIN14", "ITF14", "CODE128", "QR", "OTHER"})
    String barcodeType;

    @DecimalMin(value = "0", inclusive = false)
    @Schema(description = "Chiều dài")
    BigDecimal length;

    @DecimalMin(value = "0", inclusive = false)
    @Schema(description = "Chiều rộng")
    BigDecimal width;

    @DecimalMin(value = "0", inclusive = false)
    @Schema(description = "Chiều cao")
    BigDecimal height;

    @Size(max = 10)
    @Schema(description = "Đơn vị kích thước")
    String dimensionUom;

    @DecimalMin("0")
    @Schema(description = "Khối lượng tịnh")
    BigDecimal netWeight;

    @DecimalMin(value = "0", inclusive = false)
    @Schema(description = "Khối lượng cả bì")
    BigDecimal grossWeight;

    @Size(max = 10)
    @Schema(description = "Đơn vị khối lượng")
    String weightUom;

    @Builder.Default
    @Schema(description = "Mặc định nhập kho")
    Boolean defaultReceiving = false;

    @Builder.Default
    @Schema(description = "Mặc định lấy hàng")
    Boolean defaultPicking = false;

    @Builder.Default
    @Schema(description = "Mặc định xuất hàng")
    Boolean defaultShipping = false;
}
