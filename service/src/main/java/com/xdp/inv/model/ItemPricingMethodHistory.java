package com.xdp.inv.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.xdp.lib.annotation.IdSnowflake;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.models.PersistableEntity;
import com.xdp.lib.utils.Constants;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;

import java.time.LocalDate;

@Entity
@Getter
@Setter
@SuperBuilder
@AllArgsConstructor
@NoArgsConstructor
@EqualsAndHashCode(callSuper = false)
@Table(
        name = "item_pricing_method_history",
        uniqueConstraints = @UniqueConstraint(
                name = "item_pricing_method_history_day_uk",
                columnNames = {"companyId", "itemId", "effectiveFrom"}
        ),
        indexes = {
                @Index(
                        name = "item_pricing_method_history_effective_idx",
                        columnList = "companyId, itemId, effectiveFrom, effectiveTo"
                ),
                @Index(
                        name = "item_pricing_method_history_method_idx",
                        columnList = "companyId, pricingMethod"
                )
        }
)
@JsonIgnoreProperties(ignoreUnknown = true)
@FieldDefaults(level = AccessLevel.PRIVATE)
public class ItemPricingMethodHistory extends PersistableEntity<Long> {

    @Id
    @IdSnowflake
    Long id;

    @Column(nullable = false)
    Long itemId;

    @Column(nullable = false, length = 50)
    String pricingMethod;

    /** Ngày đầu tiên phương pháp có hiệu lực. */
    @Column(nullable = false)
    LocalDate effectiveFrom;

    /** Ngày kết thúc loại trừ; null nghĩa là phương pháp hiện hành. */
    LocalDate effectiveTo;

    @Column(length = 100)
    String reason;

    public static ItemPricingMethodHistory of(
            RequestContext context,
            Long itemId,
            String pricingMethod,
            LocalDate effectiveFrom,
            String reason
    ) {
        return ItemPricingMethodHistory.builder()
                .companyId(context.getCompanyId())
                .itemId(itemId)
                .pricingMethod(pricingMethod)
                .effectiveFrom(effectiveFrom)
                .reason(reason)
                .createBy(context.getRequester())
                .updateBy(context.getRequester())
                .createDate(context.getRequestTime())
                .modifiedDate(context.getRequestTime())
                .status(Constants.ENTITY_ACTIVE)
                .build();
    }
}
