package com.xdp.inv.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.xdp.lib.utils.SnowflakeId;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.models.PersistableEntity;
import jakarta.persistence.*;
import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;
import org.hibernate.annotations.GenericGenerator;

@Entity
@Data
@SuperBuilder
@AllArgsConstructor
@NoArgsConstructor
@EqualsAndHashCode(callSuper = false)
@Table(indexes = {
        @Index(name = "item_site_idx_item_id", columnList = "companyId, itemId"),
        @Index(name = "item_site_idx_site_id", columnList = "companyId, siteId"),
        @Index(name = "item_site_idx_item_site_id", columnList = "companyId, itemId, siteId"),
        @Index(name = "item_site_idx_type", columnList = "companyId, type"),
        @Index(name = "item_site_idx_status", columnList = "companyId, status"),
})
@JsonIgnoreProperties(ignoreUnknown = true)
@FieldDefaults(level = AccessLevel.PRIVATE)
public class ItemSite extends PersistableEntity<Long> {

    @Id
    @GenericGenerator(name = "id", strategy = "com.xdp.lib.generator.SnowflakeId")
    @GeneratedValue(generator = "id")
    Long id;

    Long siteId;

    Long itemId;

    Double unitCost;

    Double lastCost;

    Double averageCost;

    Double standardCost;

    String unit;

    Double available;

    String type; // Type từ lot (available, po, so, etc.)

    String description;

    public static ItemSite of(RequestContext context, Long siteId, Long itemId) {
        return ItemSite.builder()
                .companyId(context.getCompanyId())
                .siteId(siteId)
                .itemId(itemId)
                .createBy(context.getRequester())
                .updateBy(context.getRequester())
                .createDate(context.getRequestTime())
                .modifiedDate(context.getRequestTime())
                .status(ApplicationConstants.STATUS_APPROVED)
                .build();
    }

    public static ItemSite of(RequestContext context, Long siteId, Long itemId, String unit) {
        return ItemSite.builder()
                .companyId(context.getCompanyId())
                .id(SnowflakeId.getInstance().nextId())
                .siteId(siteId)
                .itemId(itemId)
                .unit(unit)
                .createBy(context.getRequester())
                .updateBy(context.getRequester())
                .createDate(context.getRequestTime())
                .modifiedDate(context.getRequestTime())
                .status(ApplicationConstants.STATUS_APPROVED)
                .build();
    }

}
