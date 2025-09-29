package com.xdp.inv.dto.response;

import com.xdp.inv.dto.request.ItemExchangeRequest;
import com.xdp.inv.model.Item;
import com.xdp.inv.model.ItemExchange;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.Date;
import java.util.List;
import java.util.Map;

@Data
@AllArgsConstructor
@NoArgsConstructor
@Builder
public class ItemResponse {
    private Long id;
    private String code;
    private String sku;
    private String name;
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
    // Chi phi tieu chuan
    private Double standardCost;

    private Integer status;
    private Date createDate;
    private String createBy;
    private Date modifiedDate;
    private String updateBy;

    private Map<String, Object> attributes;
    private List<ItemExchangeRequest> exchanges;

    public static ItemResponse of(Item item, List<ItemExchange> exchanges) {
        List<ItemExchangeRequest> exchangeRequests = exchanges.stream().map(ItemExchangeRequest::of).toList();
        return ItemResponse.builder()
                .id(item.getId())
                .status(item.getStatus())
                .createDate(item.getCreateDate())
                .createBy(item.getCreateBy())
                .modifiedDate(item.getModifiedDate())
                .updateBy(item.getUpdateBy())
                .code(item.getCode())
                .sku(item.getSku())
                .name(item.getName())
                .description(item.getDescription())
                .unit(item.getUnit())
                .goodsTypeId(item.getGoodsTypeId())
                .goodsOriginId(item.getGoodsOriginId())
                .goodsGroupId(item.getGoodsGroupId())
                .goodsPropertyId(item.getGoodsPropertyId())
                .pricingMethod(item.getPricingMethod())
                .standardCost(item.getStandardCost())
                .leadTime(item.getLeadTime())
                .safetyStock(item.getSafetyStock())
                .shelfLife(item.getShelfLife())
                .minOnHand(item.getMinOnHand())
                .maxOnHand(item.getMaxOnHand())
                .accountId(item.getAccountId())
                .attributes(item.getAttributes())
                .exchanges(exchangeRequests)
                .build();
    }
}
