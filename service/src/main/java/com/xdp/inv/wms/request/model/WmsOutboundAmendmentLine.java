package com.xdp.inv.wms.request.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.models.PersistableEntity;
import com.xdp.lib.utils.SnowflakeId;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * Chi tiết thay đổi số lượng hoặc bổ sung dòng mới của amendment REQ-GI.
 */
@Entity
@Getter
@Setter
@SuperBuilder
@AllArgsConstructor
@NoArgsConstructor
@EqualsAndHashCode(callSuper = false)
@Table(name = "wms_outbound_amendment_line", indexes = {
        @Index(
                name = "wms_out_amendment_line_idx_header",
                columnList = "companyId,amendmentId"
        )
})
@JsonIgnoreProperties(ignoreUnknown = true)
@FieldDefaults(level = AccessLevel.PRIVATE)
public class WmsOutboundAmendmentLine extends PersistableEntity<Long> {

    @Id
    Long id;

    @Column(nullable = false)
    Long amendmentId;

    Long requestLineId;

    Long itemId;

    Long siteId;

    Long warehouseId;

    Long locationId;

    Long lotId;

    @Column(length = 20)
    String unit;

    @Column(nullable = false)
    BigDecimal oldQuantity;

    @Column(nullable = false)
    BigDecimal newQuantity;

    @Column(nullable = false)
    BigDecimal deltaQuantity;

    @Column(columnDefinition = "TEXT")
    String description;

    public static WmsOutboundAmendmentLine existing(
            RequestContext context,
            WmsOutboundAmendment amendment,
            WmsRequestLine source,
            BigDecimal newQuantity,
            String description
    ) {
        return base(
                context,
                amendment,
                source.getId(),
                source.getItemId(),
                source.getSiteId(),
                source.getWarehouseId(),
                source.getLocationId(),
                source.getLotId(),
                source.getUnit(),
                source.getReqQuantity(),
                newQuantity,
                description
        );
    }

    public static WmsOutboundAmendmentLine newLine(
            RequestContext context,
            WmsOutboundAmendment amendment,
            Long itemId,
            Long siteId,
            Long warehouseId,
            Long locationId,
            Long lotId,
            String unit,
            BigDecimal newQuantity,
            String description
    ) {
        return base(
                context,
                amendment,
                null,
                itemId,
                siteId,
                warehouseId,
                locationId,
                lotId,
                unit,
                BigDecimal.ZERO,
                newQuantity,
                description
        );
    }

    private static WmsOutboundAmendmentLine base(
            RequestContext context,
            WmsOutboundAmendment amendment,
            Long requestLineId,
            Long itemId,
            Long siteId,
            Long warehouseId,
            Long locationId,
            Long lotId,
            String unit,
            BigDecimal oldQuantity,
            BigDecimal newQuantity,
            String description
    ) {
        Instant now = context.getRequestTime() != null
                ? context.getRequestTime()
                : Instant.now();
        String requester = context.getRequester() != null
                ? context.getRequester()
                : "system";

        return WmsOutboundAmendmentLine.builder()
                .id(SnowflakeId.getInstance().nextId())
                .companyId(context.getCompanyId())
                .amendmentId(amendment.getId())
                .requestLineId(requestLineId)
                .itemId(itemId)
                .siteId(siteId)
                .warehouseId(warehouseId)
                .locationId(locationId)
                .lotId(lotId)
                .unit(unit)
                .oldQuantity(oldQuantity)
                .newQuantity(newQuantity)
                .deltaQuantity(newQuantity.subtract(oldQuantity))
                .description(description)
                .status(ApplicationConstants.STATUS_ACTIVE)
                .createBy(requester)
                .updateBy(requester)
                .createDate(now)
                .modifiedDate(now)
                .isNew(true)
                .build();
    }
}
