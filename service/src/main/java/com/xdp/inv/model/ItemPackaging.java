package com.xdp.inv.model;

import com.xdp.inv.integration.CatalogCoexistenceListener;
import jakarta.persistence.EntityListeners;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.xdp.inv.dto.request.ItemPackagingRequest;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.models.PersistableEntity;
import com.xdp.lib.utils.Constants;
import com.xdp.lib.utils.SnowflakeId;
import com.xdp.md.sdk.dto.ItemPackagingDTO;
import jakarta.persistence.*;
import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;

import java.math.BigDecimal;
import java.util.Locale;

/**
 * Đặc tả vật lý của một cấp đóng gói thuộc item.
 * Tỷ lệ BOX/PCS/PALLET tiếp tục do ItemExchange quản lý.
 */
@EntityListeners(CatalogCoexistenceListener.class)
@Entity
@Data
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@EqualsAndHashCode(callSuper = false)
@JsonIgnoreProperties(ignoreUnknown = true)
@FieldDefaults(level = AccessLevel.PRIVATE)
@Table(indexes = {
        @Index(name = "item_packaging_code_idx", columnList = "companyId, code", unique = true),
        @Index(name = "item_packaging_barcode_idx", columnList = "companyId, barcode", unique = true),
        @Index(name = "item_packaging_item_idx", columnList = "companyId, itemId, status")
})
// Danh mục đã chuyển quyền sở hữu sang MD; giữ mapping cho truy vấn cũ chờ giai đoạn 2/4.
@Deprecated(forRemoval = true)
public class ItemPackaging extends PersistableEntity<Long> {

    @Id
    Long id;

    @Column(nullable = false, length = 50)
    String code;

    @Column(nullable = false)
    Long itemId;

    @Column(nullable = false, length = 30)
    String uom;

    @Column(nullable = false, length = 30)
    String packagingType;

    /**
     * Product/package barcode; không phải serial hoặc mã Handling Unit.
     */
    @Column(length = 100)
    String barcode;
    /**
     * MANUFACTURER, SUPPLIER hoặc INTERNAL.
     */
    @Column(length = 30)
    String barcodeSource;
    /**
     * EAN13, UPC, GTIN14, ITF14, CODE128, QR hoặc OTHER.
     */
    @Column(length = 30)
    String barcodeType;

    @Column(precision = 38, scale = 6)
    BigDecimal length;

    @Column(precision = 38, scale = 6)
    BigDecimal width;

    @Column(precision = 38, scale = 6)
    BigDecimal height;

    @Column(length = 10)
    String dimensionUom;

    @Column(precision = 38, scale = 6)
    BigDecimal netWeight;

    @Column(precision = 38, scale = 6)
    BigDecimal grossWeight;

    @Column(length = 10)
    String weightUom;

    @Builder.Default
    Boolean defaultReceiving = false;

    @Builder.Default
    Boolean defaultPicking = false;

    @Builder.Default
    Boolean defaultShipping = false;

    /**
     * Tạo entity mới và chuẩn hóa mã nghiệp vụ.
     */
    public static ItemPackaging create(RequestContext context, ItemPackagingRequest request, Long itemId) {
        ItemPackaging entity = ItemPackaging.builder().id(SnowflakeId.getInstance().nextId())
                .companyId(context.getCompanyId()).createBy(context.getRequester())
                .updateBy(context.getRequester()).createDate(context.getRequestTime())
                .modifiedDate(context.getRequestTime()).status(Constants.ENTITY_ACTIVE).build();
        entity.apply(request, itemId);
        return entity;
    }

    /**
     * Cập nhật nội dung quy cách và audit.
     */
    public void update(RequestContext context, ItemPackagingRequest request, Long itemId) {
        apply(request, itemId);
        setUpdateBy(context.getRequester());
        setModifiedDate(context.getRequestTime());
    }

    /**
     * Bật/tắt mềm quy cách.
     */
    public void changeStatus(RequestContext context, Integer newStatus) {
        setStatus(newStatus);
        setUpdateBy(context.getRequester());
        setModifiedDate(context.getRequestTime());
    }

    /**
     * Chuyển entity sang DTO SDK.
     */
    public ItemPackagingDTO toDTO(String itemCode) {
        return ItemPackagingDTO.builder().id(id).code(code).itemId(itemId).itemCode(itemCode).uom(uom)
                .packagingType(packagingType).barcode(barcode).barcodeSource(barcodeSource)
                .barcodeType(barcodeType).length(length).width(width).height(height)
                .dimensionUom(dimensionUom).netWeight(netWeight).grossWeight(grossWeight)
                .weightUom(weightUom).defaultReceiving(defaultReceiving)
                .defaultPicking(defaultPicking).defaultShipping(defaultShipping)
                .companyId(getCompanyId()).createDate(getCreateDate()).createBy(getCreateBy())
                .modifiedDate(getModifiedDate()).updateBy(getUpdateBy()).version(getVersion())
                .status(getStatus()).build();
    }

    private void apply(ItemPackagingRequest request, Long itemId) {
        code = normalize(request.getCode());
        this.itemId = itemId;
        uom = normalize(request.getUom());
        packagingType = normalize(request.getPackagingType());
        barcode = trimToNull(request.getBarcode());
        barcodeSource = normalize(request.getBarcodeSource());
        barcodeType = normalize(request.getBarcodeType());
        length = request.getLength();
        width = request.getWidth();
        height = request.getHeight();
        dimensionUom = normalize(request.getDimensionUom());
        netWeight = request.getNetWeight();
        grossWeight = request.getGrossWeight();
        weightUom = normalize(request.getWeightUom());
        defaultReceiving = Boolean.TRUE.equals(request.getDefaultReceiving());
        defaultPicking = Boolean.TRUE.equals(request.getDefaultPicking());
        defaultShipping = Boolean.TRUE.equals(request.getDefaultShipping());
    }

    private static String normalize(String value) {
        return value == null ? null : value.strip().toUpperCase(Locale.ROOT);
    }

    private static String trimToNull(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }
}
