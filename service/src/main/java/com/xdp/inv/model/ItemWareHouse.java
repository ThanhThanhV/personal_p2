package com.xdp.inv.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.xdp.inv.dto.RequestContext;
import com.xdp.inv.dto.md.TransactionTypeDto;
import com.xdp.inv.dto.response.LotWarehouseStatistic;
import com.xdp.inv.intergration.MasterDataService;
import com.xdp.lib.models.PersistableEntity;
import com.xdp.lib.utils.StaticContextAccessor;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;
import lombok.experimental.SuperBuilder;

@Entity
@Data
@SuperBuilder
@AllArgsConstructor
@NoArgsConstructor
@EqualsAndHashCode(callSuper = false)
@Table(indexes = {
})
@JsonIgnoreProperties(ignoreUnknown = true)
public class ItemWareHouse extends PersistableEntity<Long> {
    @Id
    private Long id;
    private Long warehouseId;
    private Long siteId;
    private Long itemId;

    private Double available;
    private Double onHand;
    private Double onPO;
    private Double onSO;

    @Column(columnDefinition = "text")
    private String description;

    public static ItemWareHouse of(RequestContext context, LotWarehouseStatistic statistic) {
        TransactionTypeDto transactionType = StaticContextAccessor.getBean(MasterDataService.class).getTransactionType(context, statistic.getTransType());
        Double onSO = 0.0;
        //Nhập
        if (transactionType.getType().equalsIgnoreCase("out")) {
            onSO = statistic.getAvailable();
        }
        return ItemWareHouse.builder()
                .itemId(statistic.getItemId())
                .siteId(statistic.getSiteId())
                .warehouseId(statistic.getWarehouseId())
                .available(statistic.getAvailable())
                .build();
    }
}
