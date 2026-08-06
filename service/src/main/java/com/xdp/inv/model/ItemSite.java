package com.xdp.inv.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.models.PersistableEntity;
import com.xdp.lib.utils.SnowflakeId;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import jakarta.persistence.*;
import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;

import java.math.BigDecimal;

@Entity
@Data
@SuperBuilder
@AllArgsConstructor
@NoArgsConstructor
@EqualsAndHashCode(callSuper = false)
@Table(
        uniqueConstraints = {
                @UniqueConstraint(
                        name = "uk_item_site_company_site_item",
                        columnNames = {"companyId", "siteId", "itemId"}
                )
        },
        indexes = {
                @Index(name = "item_site_idx_item_id", columnList = "companyId, itemId"),
                @Index(name = "item_site_idx_site_id", columnList = "companyId, siteId"),
                @Index(name = "item_site_idx_item_site_id", columnList = "companyId, itemId, siteId"),
                @Index(name = "item_site_idx_type", columnList = "companyId, type"),
                @Index(name = "item_site_idx_status", columnList = "companyId, status"),
        }
)
@JsonIgnoreProperties(ignoreUnknown = true)
@FieldDefaults(level = AccessLevel.PRIVATE)
public class ItemSite extends PersistableEntity<Long> {

    @Id
    // @IdSnowflake
    Long id;

    @Column(nullable = false)
    Long siteId;

    @Column(nullable = false)
    Long itemId;

    @Column(precision = 38, scale = 6)
    BigDecimal unitCost;

    @Column(precision = 38, scale = 6)
    BigDecimal lastCost;

    @Column(precision = 38, scale = 6)
    BigDecimal averageCost;

    @Column(precision = 38, scale = 6)
    BigDecimal standardCost;

    String unit;

    @Column(precision = 38, scale = 6)
    BigDecimal available;

    String type; // Type từ lot (available, po, so, etc.)

    String description;

    @PostPersist
    void markPersisted() {
        markNotNew();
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
                .isNew(true)
                .build();
    }

}
