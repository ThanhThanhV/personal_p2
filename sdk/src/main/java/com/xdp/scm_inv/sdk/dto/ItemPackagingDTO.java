package com.xdp.scm_inv.sdk.dto;

import com.xdp.scm_inv.sdk.cache.CacheId;
import com.xdp.scm_inv.sdk.cache.CacheIndex;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;

import java.math.BigDecimal;
import java.time.Instant;

/** Đặc tả một cấp đóng gói; tỷ lệ quy đổi được lấy từ ItemExchange. */
@Getter
@Setter
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
@Schema(name = "ItemPackagingDTO", description = "Thông tin quy cách đóng gói của vật tư")
@Deprecated(forRemoval = true)
public class ItemPackagingDTO extends XDPBaseDTO implements CacheId<Long> {

    @Schema(description = "ID quy cách")
    Long id;

    @Schema(description = "Mã quy cách", example = "LAPTOP-01-BOX")
    String code;

    @Schema(description = "Mã vật tư", example = "LAPTOP-01")
    String itemCode;

    @Schema(description = "Internal item ID that owns this packaging specification; preferred key for persistence and lookup")
    Long itemId;

    @Schema(description = "Đơn vị tính", example = "BOX")
    String uom;

    @Schema(description = "Cấp đóng gói", allowableValues = {"EACH", "INNER", "CASE", "PALLET"})
    String packagingType;

    @Schema(description = "Barcode nhận diện cấp đóng gói", example = "18930000000018")
    @CacheIndex(name = "barcode", priority = 10)
    String barcode;

    @Schema(description = "Nguồn barcode", allowableValues = {"MANUFACTURER", "SUPPLIER", "INTERNAL"})
    String barcodeSource;

    @Schema(description = "Loại barcode", allowableValues = {"EAN13", "UPC", "GTIN14", "ITF14", "CODE128", "QR", "OTHER"})
    String barcodeType;

    @Schema(description = "Chiều dài")
    BigDecimal length;

    @Schema(description = "Chiều rộng")
    BigDecimal width;

    @Schema(description = "Chiều cao")
    BigDecimal height;

    @Schema(description = "Đơn vị kích thước", allowableValues = {"MM", "CM", "M"})
    String dimensionUom;

    @Schema(description = "Khối lượng tịnh")
    BigDecimal netWeight;

    @Schema(description = "Khối lượng cả bì")
    BigDecimal grossWeight;

    @Schema(description = "Đơn vị khối lượng")
    String weightUom;

    @Schema(description = "Mặc định nhập kho")
    Boolean defaultReceiving;

    @Schema(description = "Mặc định lấy hàng")
    Boolean defaultPicking;

    @Schema(description = "Mặc định xuất hàng")
    Boolean defaultShipping;

    public ItemPackagingDTO(Long id, String code, Long itemId, String itemCode, String uom, String packagingType,
                            String barcode, String barcodeSource, String barcodeType,
                            BigDecimal length, BigDecimal width, BigDecimal height, String dimensionUom,
                            BigDecimal netWeight, BigDecimal grossWeight, String weightUom,
                            Boolean defaultReceiving, Boolean defaultPicking, Boolean defaultShipping,
                            Long companyId, Instant createDate, String createBy, Instant modifiedDate,
                            String updateBy, Long version, Integer status) {
        this.id = id;
        this.code = code;
        this.itemId = itemId;
        this.itemCode = itemCode;
        this.uom = uom;
        this.packagingType = packagingType;
        this.barcode = barcode;
        this.barcodeSource = barcodeSource;
        this.barcodeType = barcodeType;
        this.length = length;
        this.width = width;
        this.height = height;
        this.dimensionUom = dimensionUom;
        this.netWeight = netWeight;
        this.grossWeight = grossWeight;
        this.weightUom = weightUom;
        this.defaultReceiving = defaultReceiving;
        this.defaultPicking = defaultPicking;
        this.defaultShipping = defaultShipping;

        setAuditFields(companyId, createDate, createBy, modifiedDate, updateBy, version, status);
    }
}
