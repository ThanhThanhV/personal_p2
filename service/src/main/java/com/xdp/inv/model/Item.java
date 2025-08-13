package com.xdp.inv.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.xdp.inv.dto.request.ItemRequest;
import com.xdp.inv.dto.RequestContext;
import com.xdp.lib.converter.HashMapConverter;
import com.xdp.lib.models.PersistableEntity;
import com.xdp.lib.utils.Constants;
import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;
import lombok.experimental.SuperBuilder;
import org.hibernate.annotations.GenericGenerator;

import java.math.BigDecimal;
import java.util.Map;

@Entity
@Data
@SuperBuilder
@AllArgsConstructor
@NoArgsConstructor
@EqualsAndHashCode(callSuper = false)
@Table(indexes = {
        @Index(name = "item_code_idx", columnList = "companyId, code"),
        @Index(name = "item_category_idx", columnList = "companyId, categoryId")
})
@JsonIgnoreProperties(ignoreUnknown = true)
public class Item extends PersistableEntity<Long> {
    @Id
    @GenericGenerator(name = "id", strategy = "com.xdp.lib.generator.SnowflakeId")
    @GeneratedValue(generator = "id")
    private Long id;

    private String code;
    private String sku;
    private String name;
    private String description;
    private Long categoryId;
    private String unit;
    private BigDecimal price;
    private String barcode;

    private String brand;
    private String model;
    private String manufacturer;
    private String origin;
    private String specifications;

    //Loại hàng hóa
    private Long goodsTypeId;
    //kiểu hàng hóa
    private Long goodsKindId;
    //xuất xứ
    private Long goodsOriginId;
    //Nhóm hàng hóa
    private Long goodsGroupId;
    //Thuộc tính hàng hóa
    private Long goodsPropertyId;
    //Phương thức tính giá
    private Long pricingMethodId;

    private Integer shelfLife;
    private Integer minOnHand;
    private Integer maxOnHand;


    @Convert(converter = HashMapConverter.class)
    @Column(columnDefinition = "jsonb")
    private Map<String, Object> attributes;

    public static Item of(RequestContext context, ItemRequest dto) {
        return Item.builder()
                .companyId(context.getCompanyId())
                .createBy(context.getRequester())
                .updateBy(context.getRequester())
                .createDate(context.getRequestTime())
                .modifiedDate(context.getRequestTime())
                .status(Constants.ENTITY_ACTIVE)
                .code(dto.getCode())
                .sku(dto.getCode())
                .name(dto.getName())
                .description(dto.getDescription())
                .categoryId(dto.getCategoryId())
                .unit(dto.getUnit())
                .price(dto.getPrice())
                .barcode(dto.getBarcode())
                .sku(dto.getSku())
                .brand(dto.getBrand())
                .model(dto.getModel())
                .shelfLife(dto.getShelfLife())
                .maxOnHand(dto.getMaxOnHand())
                .minOnHand(dto.getMinOnHand())
                .manufacturer(dto.getManufacturer())
                .origin(dto.getOrigin())
                .specifications(dto.getSpecifications())
                .goodsTypeId(dto.getGoodsTypeId())
                .goodsKindId(dto.getGoodsKindId())
                .goodsGroupId(dto.getGoodsGroupId())
                .goodsPropertyId(dto.getGoodsPropertyId())
                .goodsOriginId(dto.getGoodsOriginId())
                .pricingMethodId(dto.getPricingMethodId())
                .attributes(dto.getAttributes())
                .build();
    }

    public void updateFrom(RequestContext context, ItemRequest request) {
        this.setName(request.getName());
        this.setDescription(request.getDescription());
        this.setCategoryId(request.getCategoryId());
        this.setUnit(request.getUnit());
        this.setPrice(request.getPrice());
        this.setBarcode(request.getBarcode());
        this.setSku(request.getSku());
        this.setBrand(request.getBrand());
        this.setModel(request.getModel());
        this.setManufacturer(request.getManufacturer());
        this.setOrigin(request.getOrigin());
        this.setSpecifications(request.getSpecifications());
        this.setShelfLife(request.getShelfLife());
        this.setMinOnHand(request.getMinOnHand());
        this.setMaxOnHand(request.getMaxOnHand());
        this.setSku(request.getCode());
        this.setGoodsOriginId(request.getGoodsOriginId());
        this.setGoodsTypeId(request.getGoodsTypeId());
        this.setGoodsKindId(request.getGoodsKindId());
        this.setGoodsGroupId(request.getGoodsGroupId());
        this.setGoodsPropertyId(request.getGoodsPropertyId());
        this.setPricingMethodId(request.getPricingMethodId());

        this.setAttributes(request.getAttributes());
        this.setUpdateBy(context.getRequester());
        this.setModifiedDate(context.getRequestTime());
        this.setStatus(request.getStatus() == null ? Constants.ENTITY_INACTIVE : request.getStatus());
    }

    public void changeStatus(RequestContext context, Integer status) {
        this.setStatus(status);
        this.setModifiedDate(context.getRequestTime());
        this.setUpdateBy(context.getRequester());
    }
}