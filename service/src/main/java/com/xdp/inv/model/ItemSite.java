package com.xdp.inv.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.xdp.inv.dto.RequestContext;
import com.xdp.inv.utils.ApplicationConstants;
import com.xdp.lib.models.PersistableEntity;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;
import lombok.experimental.SuperBuilder;
import org.hibernate.annotations.GenericGenerator;

@Entity
@Data
@SuperBuilder
@AllArgsConstructor
@NoArgsConstructor
@EqualsAndHashCode(callSuper = false)
@Table(indexes = {
        @Index(name = "item_site_item_idx", columnList = "companyId, itemId"),
        @Index(name = "item_site_site_idx", columnList = "companyId, siteId"),
        @Index(name = "item_site_item_site_idx", columnList = "companyId, itemId, siteId"),
        @Index(name = "item_site_type_idx", columnList = "companyId, type"),
        @Index(name = "item_site_status_idx", columnList = "companyId, status"),
})
@JsonIgnoreProperties(ignoreUnknown = true)
public class ItemSite extends PersistableEntity<Long> {
    @Id
    @GenericGenerator(name = "id", strategy = "com.xdp.lib.generator.SnowflakeId")
    @GeneratedValue(generator = "id")
    private Long id;
    private Long siteId;
    private Long itemId;

    private Double unitCost;

    private Double lastCost;
    private Double averageCost;
    private Double standardCost;
    private String unit;
    private Double available;
    private String type; // Type từ lot (available, po, so, etc.)

    public static ItemSite of(RequestContext context,Long siteId,Long itemId) {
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

    public static ItemSite of(RequestContext context,Long siteId,Long itemId, String unit) {
        return ItemSite.builder()
                .companyId(context.getCompanyId())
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
