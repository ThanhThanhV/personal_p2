package com.xdp.inv.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.models.PersistableEntity;
import jakarta.persistence.*;
import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;
import org.hibernate.annotations.GenericGenerator;

@Entity
@Setter
@Getter
@SuperBuilder
@AllArgsConstructor
@NoArgsConstructor
@EqualsAndHashCode(callSuper = false)
@Table(indexes = {
        @Index(name = "item_site_history_idx_item_id", columnList = "companyId, itemId"),
        @Index(name = "item_site_history_idx_site_id", columnList = "companyId, siteId"),
        @Index(name = "item_site_history_idx_item_site", columnList = "companyId, itemId, siteId"),
        @Index(name = "item_site_history_idx_type", columnList = "companyId, type"),
        @Index(name = "item_site_history_idx_status", columnList = "companyId, status"),
})
@JsonIgnoreProperties(ignoreUnknown = true)
@FieldDefaults(level = AccessLevel.PRIVATE)
public class ItemSiteHistory extends PersistableEntity<Long> {

    @Id
    @GenericGenerator(name = "id", strategy = "com.xdp.lib.generator.SnowflakeId")
    @GeneratedValue(generator = "id")
    Long id;

    Long siteId;

    Long itemId;

    Double lastCost;

    Double averageCost;

    Double standardCost;

    String unit;

    Double available;

    String type; // Type tu lot (available, po, so, etc.)

    public static ItemSiteHistory of(RequestContext context, Long siteId, Long itemId) {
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
    }

    public static ItemSiteHistory of(RequestContext context, Long siteId, Long itemId, String unit) {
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
    }

}
