package com.xdp.inv.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.xdp.inv.dto.RequestContext;
import com.xdp.inv.utils.ApplicationConstants;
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
        @Index(name = "item_site_history_item_idx", columnList = "companyId, itemId"),
        @Index(name = "item_site_history_site_idx", columnList = "companyId, siteId"),
        @Index(name = "item_site_history_item_site_idx", columnList = "companyId, itemId, siteId"),
        @Index(name = "item_site_history_type_idx", columnList = "companyId, type"),
        @Index(name = "item_site_history_status_idx", columnList = "companyId, status"),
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
