package com.xdp.inv.wms.operation.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.xdp.lib.annotation.IdSnowflake;
import com.xdp.lib.models.PersistableEntity;
import jakarta.persistence.*;
import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;

import java.math.BigDecimal;

import com.xdp.inv.model.Item;
import com.xdp.inv.model.LotMaster;
import com.xdp.inv.model.WarehouseLocation;
import com.xdp.inv.wms.operation.dto.WmsTaskLineDTO;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;

import java.time.Instant;

@Entity
@Getter
@Setter
@SuperBuilder
@AllArgsConstructor
@NoArgsConstructor
@EqualsAndHashCode(callSuper = false)
@Table(name = "wms_task_line", indexes = {
        @Index(name = "idx_wms_tsk_line_task", columnList = "companyId, taskId"),
        @Index(name = "idx_wms_tsk_line_item", columnList = "companyId, itemId"),
        @Index(name = "idx_wms_tsk_line_site", columnList = "companyId, siteId"),
        @Index(name = "idx_wms_tsk_line_warehouse", columnList = "companyId, warehouseId"),
})
@JsonIgnoreProperties(ignoreUnknown = true)
@FieldDefaults(level = AccessLevel.PRIVATE)
public class WmsTaskLine extends PersistableEntity<Long> {

    @Id
    @IdSnowflake
    Long id;

    @Column(nullable = false)
    Long taskId;

    Long itemId;

    Long siteId;

    Long warehouseId;

    Long lotId;

    Long fromLocationId;

    Long toLocationId;

    @Column(nullable = false)
    BigDecimal quantity;

    @Column(nullable = false)
    @Builder.Default
    BigDecimal executedQuantity = BigDecimal.ZERO;

    @Column(nullable = false, length = 20)
    String unit;

    @Column(length = 20)
    String refType;

    @Column(name = "ref_header_code", length = 50)
    String refHeaderCode;

    Long refLineId;

    Long refId;

    @Column(nullable = false, length = 20)
    String state; // NEW, COMPLETED, CANCELLED

    @Column(columnDefinition = "TEXT")
    String description;

    @PostPersist
    void markPersisted() {
        markNotNew();
    }

    public static WmsTaskLine of(RequestContext context, Long taskId, WmsTaskLineDTO dto, Item item, LotMaster lot, WarehouseLocation fromLoc, WarehouseLocation toLoc) {
        Instant now = context.getRequestTime() != null ? context.getRequestTime() : Instant.now();
        String creator = context.getRequester() != null ? context.getRequester() : "system";
        return WmsTaskLine.builder()
                .companyId(context.getCompanyId())
                .taskId(taskId)
                .siteId(dto.getSiteId())
                .warehouseId(dto.getWarehouseId())
                .itemId(item != null ? item.getId() : null)
                .lotId(lot != null ? lot.getId() : null)
                .fromLocationId(fromLoc != null ? fromLoc.getId() : null)
                .toLocationId(toLoc != null ? toLoc.getId() : null)
                .quantity(dto.getQuantity() != null ? dto.getQuantity() : BigDecimal.ZERO)
                .executedQuantity(BigDecimal.ZERO)
                .unit(dto.getUnit())
                .refType(dto.getRefType())
                .refHeaderCode(dto.getRefHeaderCode())
                .refId(dto.getRefId())
                .state(ApplicationConstants.WmsTaskState.NEW.getCode())
                .status(ApplicationConstants.STATUS_NEW)
                .createBy(creator)
                .updateBy(creator)
                .createDate(now)
                .modifiedDate(now)
                .isNew(true)
                //.version(0L)
                .build();
    }

    public static WmsTaskLine of(RequestContext context, Long taskId, InvTransactionDTO tx,
                                 ApplicationConstants.WmsRefType refType, String refHeaderCode) {
        Instant now = context.getRequestTime() != null ? context.getRequestTime() : Instant.now();
        String creator = context.getRequester() != null ? context.getRequester() : "system";

        return WmsTaskLine.builder()
                .companyId(context.getCompanyId())
                .taskId(taskId)
                .siteId(tx.getSiteId())
                .warehouseId(tx.getWarehouseId())
                .itemId(tx.getItemId())
                .lotId(tx.getLotId())
                .fromLocationId(tx.getLocationId())
                .toLocationId(null)
                .quantity(tx.getQuantity() != null ? tx.getQuantity() : BigDecimal.ZERO)
                .executedQuantity(BigDecimal.ZERO)
                .unit(tx.getUnit())
                .refType(refType.getCode())
                .refHeaderCode(refHeaderCode)
                .refId(tx.getId())
                .state(ApplicationConstants.WmsTaskState.NEW.getCode())
                .status(ApplicationConstants.STATUS_NEW)
                .createBy(creator)
                .updateBy(creator)
                .createDate(now)
                .modifiedDate(now)
                .isNew(true)
                //.version(0L)
                .build();
    }
}
