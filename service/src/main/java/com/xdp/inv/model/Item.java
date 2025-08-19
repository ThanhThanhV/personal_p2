package com.xdp.inv.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.xdp.inv.dto.RequestContext;
import com.xdp.inv.dto.batch.ItemImportDataRequest;
import com.xdp.inv.dto.request.ItemRequest;
import com.xdp.lib.converter.HashMapConverter;
import com.xdp.lib.models.PersistableEntity;
import com.xdp.lib.utils.Constants;
import com.xdp.lib.utils.SnowflakeId;
import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;
import lombok.experimental.SuperBuilder;
import org.hibernate.annotations.GenericGenerator;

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
    //Loại hàng hóa
    private Long goodsTypeId;
    //xuất xứ
    private Long goodsOriginId;
    //Nhóm hàng hóa
    private Long goodsGroupId;
    //Thuộc tính hàng hóa
    private Long goodsPropertyId;
    //Phương thức tính giá
    private String pricingMethod;
    //Số ngày mua tối thiểu của hàng hoá đơn vị tính ngày
    private Integer leadTime;
    //Tồn kho an toàn
    private Long safetyStock;
    //Số ngày hàng tồn kho
    private Integer shelfLife;
    //Mức Tồn kho nhỏ nhất
    private Integer minOnHand;
    //Mức Tồn kho lớn nhất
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
                .leadTime(dto.getLeadTime())
                .safetyStock(dto.getSafetyStock())
                .shelfLife(dto.getShelfLife())
                .maxOnHand(dto.getMaxOnHand())
                .minOnHand(dto.getMinOnHand())
                .goodsTypeId(dto.getGoodsTypeId())
                .goodsGroupId(dto.getGoodsGroupId())
                .goodsPropertyId(dto.getGoodsPropertyId())
                .goodsOriginId(dto.getGoodsOriginId())
                .pricingMethod(dto.getPricingMethod())
                .attributes(dto.getAttributes())
                .build();
    }


    public static Item of(RequestContext context, ItemImportDataRequest request){
        return Item.builder()
                .companyId(context.getCompanyId())
                .createBy(context.getRequester())
                .updateBy(context.getRequester())
                .createDate(context.getRequestTime())
                .modifiedDate(context.getRequestTime())
                .id(SnowflakeId.getInstance().nextId())
                .modifiedDate(context.getRequestTime())
                .status(Constants.ENTITY_ACTIVE)
                .code(request.getCode())
                .sku(request.getCode())
                .name(request.getName())
                .description(request.getDescription())
                .unit(request.getUnit())
                .sku(request.getSku())
                .leadTime(request.getLeadTime())
                .safetyStock(request.getSafetyStock())
                .shelfLife(request.getShelfLife())
                .maxOnHand(request.getMaxOnHand())
                .minOnHand(request.getMinOnHand())
                .goodsTypeId(request.getGoodsTypeId())
                .goodsGroupId(request.getGoodsGroupId())
                .goodsPropertyId(request.getGoodsPropertyId())
                .goodsOriginId(request.getGoodsOriginId())
                .pricingMethod(request.getPricingMethod())
                .attributes(request.getAttributes())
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
        this.setGoodsGroupId(request.getGoodsGroupId());
        this.setGoodsPropertyId(request.getGoodsPropertyId());
        this.setSafetyStock(request.getSafetyStock());
        this.setLeadTime(request.getLeadTime());
        this.setPricingMethod(request.getPricingMethod());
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

    public String getCode(){
        if(this.code!=null){
            return this.code.trim().toUpperCase();
        }
        return null;
    }
}