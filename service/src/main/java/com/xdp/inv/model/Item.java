package com.xdp.inv.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.xdp.inv.dto.request.ItemRequest;
import com.xdp.inv.dto.md.ItemSyncRequest;
import com.xdp.lib.converter.HashMapConverter;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.models.CouchDbEntity;
import com.xdp.lib.models.PersistableEntity;
import com.xdp.lib.utils.Constants;
import com.xdp.lib.utils.SnowflakeId;
import com.xdp.scm_inv.sdk.dto.ItemDTO;
import com.xdp.scm_inv.sdk.dto.ItemExchangeDTO;
import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;
import lombok.experimental.SuperBuilder;

import java.util.List;
import java.util.Map;

@Entity
@Data
@SuperBuilder
@AllArgsConstructor
@NoArgsConstructor
@EqualsAndHashCode(callSuper = false)
@Table(indexes = {
        @Index(name = "item_code_idx", columnList = "companyId, code", unique = true),
        @Index(name = "item_category_idx", columnList = "companyId, goodsTypeId,goodsGroupId"),
        @Index(name = "item_status_idx", columnList = "companyId, status"),
        @Index(name = "item_goods_type_idx", columnList = "companyId, goodsTypeId"),
        @Index(name = "item_goods_group_idx", columnList = "companyId, goodsGroupId"),
        @Index(name = "item_goods_group_id_idx", columnList = "goodsGroupId"),
        @Index(name = "item_goods_origin_idx", columnList = "companyId, goodsOriginId"),
        @Index(name = "item_goods_property_idx", columnList = "companyId, goodsPropertyId"),
        @Index(name = "item_pricing_method_idx", columnList = "companyId, pricingMethod"),
        @Index(name = "item_unit_idx", columnList = "companyId, unit"),
        @Index(name = "item_account_idx", columnList = "companyId, accountId"),
        @Index(name = "item_name_idx", columnList = "companyId, name"),
})
@JsonIgnoreProperties(ignoreUnknown = true)
public class Item extends PersistableEntity<Long> implements CouchDbEntity {
    @Id
    private Long id;

    private String code;
    private String sku;
    private String name;

    @Column(columnDefinition = "text")
    private String description;

    //base unit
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
    //tài khoản hoạch toán
    private String accountId;
    private Double lastCost;
    private Double standardCost;
    private Boolean stock;
    @Convert(converter = HashMapConverter.class)
    @Column(columnDefinition = "jsonb")
    private Map<String, Object> attributes;

    public static Item of(RequestContext context, ItemSyncRequest request) {
        return Item.builder().
                id(request.getId()).
                companyId(context.getCompanyId()).name(request.getName()).description(request.getDescription())
                .stock(request.getStock())
                .pricingMethod(request.getPricingMethod())
                .unit(request.getUnit()).code(request.getCode()).sku(request.getSku())
                .goodsTypeId(request.getGoodsTypeId()).goodsGroupId(request.getGoodsGroupId())
                .createBy(request.getCreateBy()).updateBy(request.getUpdateBy()).status(request.getStatus()).build();
    }

    public static Item of(RequestContext context, ItemRequest dto) {
        return Item.builder()
                .id(SnowflakeId.getInstance().nextId())
                .companyId(context.getCompanyId())
                .createBy(context.getRequester())
                .updateBy(context.getRequester())
                .createDate(context.getRequestTime())
                .modifiedDate(context.getRequestTime())
                .status(Constants.ENTITY_ACTIVE)
                .code(dto.getCode())
                .sku(dto.getCode())
                .name(dto.getName())
                .accountId(dto.getAccountId())
                .description(dto.getDescription())
                .unit(dto.getUnit())
                .sku(dto.getSku())
                .stock(dto.getStock())
                .standardCost(dto.getStandardCost())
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

    public void updateFrom(RequestContext context, ItemSyncRequest request) {
        this.setName(request.getName());
        this.setDescription(request.getDescription());
        this.setStock(request.getStock());
        this.setGoodsGroupId(request.getGoodsGroupId());
        this.setGoodsTypeId(request.getGoodsTypeId());
        this.setStatus(request.getStatus());
        this.setUnit(request.getUnit());
        this.setUpdateBy(request.getUpdateBy());
        this.setModifiedDate(request.getModifiedDate());
        //khong update code,sku
        //this.setCode(request.getCode());
        //this.setSku(request.getSku());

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
        this.setStock(request.getStock());
        this.setAccountId(request.getAccountId());
        this.setGoodsOriginId(request.getGoodsOriginId());
        this.setGoodsTypeId(request.getGoodsTypeId());
        this.setGoodsGroupId(request.getGoodsGroupId());
        this.setGoodsPropertyId(request.getGoodsPropertyId());
        this.setStandardCost(request.getStandardCost());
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

    public String getCode() {
        if (this.code != null) {
            return this.code.trim().toUpperCase();
        }
        return null;
    }

    public ItemDTO toItemDto() {
        return ItemDTO.builder()
                .id(getId())
                .code(getCode())
                .sku(getSku())
                .name(getName())
                .description(getDescription())
                .unit(getUnit())
                .goodsTypeId(getGoodsTypeId())
                .goodsOriginId(getGoodsOriginId())
                .goodsGroupId(getGoodsGroupId())
                .goodsPropertyId(getGoodsPropertyId())
                .pricingMethod(getPricingMethod())
                .standardCost(getStandardCost())
                .leadTime(getLeadTime())
                .safetyStock(getSafetyStock())
                .shelfLife(getShelfLife())
                .stock(getStock())
                .minOnHand(getMinOnHand())
                .maxOnHand(getMaxOnHand())
                .accountId(getAccountId())
                .attributes(getAttributes())
                .companyId(getCompanyId())
                .version(getVersion())
                .createDate(getCreateDate())
                .createBy(getCreateBy())
                .modifiedDate(getModifiedDate())
                .updateBy(getUpdateBy())
                .status(getStatus())
                .build();
    }

    public ItemDTO toItemDto(List<ItemExchange> exchanges) {
        List<ItemExchangeDTO> itemExchangeDTOs = exchanges.stream().map(ItemExchange::toItemExchangeDto).toList();
        return fromExchangeDTO(itemExchangeDTOs);
    }

    public ItemDTO fromExchangeDTO(List<ItemExchangeDTO> itemExchangeDTOs) {
        ItemDTO itemDto = toItemDto();
        itemDto.setExchanges(itemExchangeDTOs);
        return itemDto;
    }

    @Override
    public String getCouchId() {
        return id != null ? String.valueOf(id) : null;
    }


}