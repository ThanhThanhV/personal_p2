package com.xdp.inv.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.xdp.inv.utils.converter.LongListConverter;
import com.xdp.lib.annotation.IdSnowflake;
import com.xdp.lib.converter.HashMapConverter;
import com.xdp.lib.models.PersistableEntity;
import jakarta.persistence.*;
import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;

import java.util.List;
import java.util.Map;

@Entity
@Setter
@Getter
@SuperBuilder
@AllArgsConstructor
@NoArgsConstructor
@EqualsAndHashCode(callSuper = false)
@Table(
        name = "item_site_history",
        indexes = {
                @Index(
                        name = "item_site_history_idx_main",
                        columnList = "companyId, createDate, siteId, itemId"
                ),
                @Index(
                        name = "item_site_history_idx_stock_key",
                        columnList = "companyId, itemId, siteId"
                ),
                @Index(
                        name = "item_site_history_idx_item",
                        columnList = "companyId, itemId, createDate"
                ),
                @Index(
                        name = "item_site_history_idx_site",
                        columnList = "companyId, siteId, createDate"
                ),
                @Index(
                        name = "item_site_history_idx_header",
                        columnList = "companyId, invHeaderId"
                ),
                @Index(
                        name = "item_site_history_idx_type",
                        columnList = "companyId, type, createDate"
                ),
                @Index(
                        name = "item_site_history_idx_status",
                        columnList = "companyId, status"
                )
        }
)
@JsonIgnoreProperties(ignoreUnknown = true)
@FieldDefaults(level = AccessLevel.PRIVATE)
public class ItemSiteHistory extends PersistableEntity<Long> {

    @Id
    @IdSnowflake
    Long id;

    Long itemSiteId;

    String type; // Type tu lot (available, po, so, etc.)

    Long siteId;

    Long itemId;

    Long invHeaderId;

    Double lastCost;

    Double averageCost;

    Double standardCost;

    String unit;

    Double quantity;

    Double available;

    String week;

    String action;

    String command;

    @Column(name = "transaction_ids", columnDefinition = "TEXT")
    @Convert(converter = LongListConverter.class)
    List<Long> transactionIds;

    @Column(name = "old_data", columnDefinition = "TEXT")
    @Convert(converter = HashMapConverter.class)
    Map<String, Object> oldData;

    /*public static ItemSiteHistory of(RequestContext context, Long siteId, Long itemId) {
        return ItemSiteHistory.builder()
                .companyId(context.getCompanyId())
                .siteId(siteId)
                .itemId(itemId)
                .createBy(context.getRequester())
                .updateBy(context.getRequester())
                .createDate(context.getRequestTime())
                .modifiedDate(context.getRequestTime())
                .status(ApplicationConstants.STATE_ACTIVE)
                .build();
    }*/

    /*public static ItemSiteHistory of(RequestContext context, Long siteId, Long itemId, String unit) {
        return ItemSiteHistory.builder()
                .companyId(context.getCompanyId())
                .siteId(siteId)
                .itemId(itemId)
                .unit(unit)
                .createBy(context.getRequester())
                .updateBy(context.getRequester())
                .createDate(context.getRequestTime())
                .modifiedDate(context.getRequestTime())
                .status(ApplicationConstants.STATE_ACTIVE)
                .build();
    }*/

}
