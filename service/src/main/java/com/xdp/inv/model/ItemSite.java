package com.xdp.inv.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.xdp.lib.annotation.IdSnowflake;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.models.PersistableEntity;
import com.xdp.lib.utils.SnowflakeId;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;

@Entity
@Data
@SuperBuilder
@AllArgsConstructor
@NoArgsConstructor
@EqualsAndHashCode(callSuper = false)
@Table(indexes = {
        @Index(name = "item_site_idx_item_code", columnList = "companyId, itemCode"),
        @Index(name = "item_site_idx_site_code", columnList = "companyId, siteCode"),
        @Index(name = "item_site_idx_item_site_code", columnList = "companyId, itemCode, siteCode"),
        @Index(name = "item_site_idx_type", columnList = "companyId, type"),
        @Index(name = "item_site_idx_status", columnList = "companyId, status"),
})
@JsonIgnoreProperties(ignoreUnknown = true)
@FieldDefaults(level = AccessLevel.PRIVATE)
public class ItemSite extends PersistableEntity<Long> {

    @Id
    // @IdSnowflake
    Long id;

    @Deprecated
    Long siteId;

    String siteCode;

    @Deprecated
    Long itemId;

    String itemCode;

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
