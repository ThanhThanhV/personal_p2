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
        @Index(name = "item_code_idx", columnList = "companyId, code", unique = true),
        @Index(name = "item_category_idx", columnList = "companyId, goodsTypeId,goodsGroupId")
})
@IdClass(Identity.class)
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
    private String unit;
    //Loại hàsisng hóa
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
                .unit(dto.getUnit())
                .sku(dto.getSku())
                .shelfLife(dto.getShelfLife())
                .maxOnHand(dto.getMaxOnHand())
                .minOnHand(dto.getMinOnHand())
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
        this.setUnit(request.getUnit());
        this.setSku(request.getSku());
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