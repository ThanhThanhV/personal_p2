package com.xdp.inv.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.models.PersistableEntity;
import com.xdp.lib.utils.SnowflakeId;
import jakarta.persistence.*;
import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;

import java.math.BigDecimal;

@Entity
@Getter
@Setter
@SuperBuilder
@AllArgsConstructor
@NoArgsConstructor
@EqualsAndHashCode(callSuper = false)
@Table(name = "item_exchange_history", indexes = {
        @Index(name = "item_exchange_history_item_idx", columnList = "companyId,itemId,createDate"),
        @Index(name = "item_exchange_history_exchange_idx", columnList = "companyId,itemExchangeId,createDate")
})
@JsonIgnoreProperties(ignoreUnknown = true)
@FieldDefaults(level = AccessLevel.PRIVATE)
public class ItemExchangeHistory extends PersistableEntity<Long> {

    @Id
    Long id;

    @Column(nullable = false)
    Long itemExchangeId;

    @Column(nullable = false)
    Long itemId;

    @Column(nullable = false, precision = 38, scale = 12)
    BigDecimal rate;

    @Column(nullable = false, precision = 38, scale = 12)
    BigDecimal quantityStep;

    @Column(nullable = false)
    String fromUnit;

    @Column(nullable = false)
    String toUnit;

    @Column(nullable = false)
    Boolean lock;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 40)
    Source changeSource;

    public static ItemExchangeHistory snapshot(RequestContext context, ItemExchange exchange, Source source) {
        return ItemExchangeHistory.builder()
                .id(SnowflakeId.getInstance().nextId())
                .companyId(context.getCompanyId())
                .itemExchangeId(exchange.getId())
                .itemId(exchange.getItemId())
                .rate(exchange.getRate())
                .quantityStep(exchange.getQuantityStep())
                .fromUnit(exchange.getFromUnit())
                .toUnit(exchange.getToUnit())
                .lock(Boolean.TRUE.equals(exchange.getLock()))
                .changeSource(source)
                .createBy(context.getRequester())
                .updateBy(context.getRequester())
                .createDate(context.getRequestTime())
                .modifiedDate(context.getRequestTime())
                .status(exchange.getStatus())
                .isNew(true)
                .build();
    }

    public enum Source {
        UI_API,
        ITEM_IMPORT,
        MD_SYNC,
        DATA_MIGRATION,
        SYSTEM_REPAIR
    }
}
