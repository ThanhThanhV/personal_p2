package com.xdp.inv.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.xdp.inv.dto.request.ItemExchangeRequest;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.models.PersistableEntity;
import com.xdp.lib.utils.SnowflakeId;
import com.xdp.scm_inv.sdk.dto.ItemExchangeDTO;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;

import java.math.BigDecimal;
import java.util.List;

@Entity
@Data
@SuperBuilder
@AllArgsConstructor
@NoArgsConstructor
@EqualsAndHashCode(callSuper = false)
@Table(indexes = {
        @Index(name = "item_exchange_idx", columnList = "companyId, itemId"),
})
@JsonIgnoreProperties(ignoreUnknown = true)
@FieldDefaults(level = AccessLevel.PRIVATE)
public class ItemExchange extends PersistableEntity<Long> {

    @Id
    // @IdSnowflake
    Long id;

    String itemCode;

    Long companyId;

    BigDecimal rate;

    String fromUnit;

    String toUnit;

    @Builder.Default
    Boolean lock = false;

    public static List<ItemExchange> of(RequestContext context, Item item, List<ItemExchangeRequest> requests) {
        return requests.stream().map(exchange -> of(context, item, exchange)).toList();
    }

    public static ItemExchange of(RequestContext context, Item item, ItemExchangeRequest request) {
        return ItemExchange.builder()
                .id(SnowflakeId.getInstance().nextId())
                .companyId(context.getCompanyId())
                .createBy(context.getRequester())
                .updateBy(context.getRequester())
                .createDate(context.getRequestTime())
                .modifiedDate(context.getRequestTime())
                .itemCode(item.getCode())
                .rate(request.getRate())
                .fromUnit(request.getFromUnit())
                .toUnit(request.getToUnit())
                .lock(request.getLock() != null ? request.getLock() : false)
                .build();
    }

    public void updateFrom(RequestContext context, ItemExchangeRequest request) {
        this.setItemCode(request.getItemCode());
        this.setFromUnit(request.getFromUnit());
        this.setToUnit(request.getToUnit());
        this.setRate(request.getRate());
        this.setUpdateBy(context.getRequester());
        this.setModifiedDate(context.getRequestTime());
    }

    public void changeStatus(RequestContext context, Integer status) {
        this.setStatus(status);
        this.setModifiedDate(context.getRequestTime());
        this.setUpdateBy(context.getRequester());
    }

    public ItemExchangeDTO toItemExchangeDTO() {
        return ItemExchangeDTO.builder()
                .id(id)
                .companyId(companyId)
                .rate(rate)
                .fromUnit(fromUnit)
                .toUnit(toUnit)
                .lock(lock)
                .build();
    }

}
