package com.xdp.inv.wms.operation.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.xdp.lib.models.PersistableEntity;
import jakarta.persistence.*;
import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;

import java.math.BigDecimal;

import com.xdp.inv.model.Item;
import com.xdp.inv.model.LotMaster;
import com.xdp.inv.model.WarehouseLocation;
import com.xdp.inv.wms.operation.dto.WmsTaskDetailDTO;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.utils.SnowflakeId;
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
@Table(name = "wms_task_detail", indexes = {
        @Index(name = "idx_wms_tsk_dtl_task", columnList = "companyId, taskId"),
        @Index(name = "idx_wms_tsk_dtl_item", columnList = "companyId, itemId")
})
@JsonIgnoreProperties(ignoreUnknown = true)
@FieldDefaults(level = AccessLevel.PRIVATE)
public class WmsTaskDetail extends PersistableEntity<Long> {

    @Id
    Long id;

    @Column(nullable = false)
    Long taskId;

    Long itemId;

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

    @Column(length = 50)
    String refCode;

    @Column(length = 50)
    String refHeaderCode;

    Long refLineId;

    @Column(nullable = false, length = 20)
    String state; // NEW, COMPLETED, CANCELLED

    @Column(length = 255)
    String note;

    public static WmsTaskDetail of(RequestContext context, Long taskId, WmsTaskDetailDTO dto, Item item, LotMaster lot, WarehouseLocation fromLoc, WarehouseLocation toLoc, String defaultRefType, String defaultRefCode) {
        Instant now = context.getRequestTime() != null ? context.getRequestTime() : Instant.now();
        String creator = context.getRequester() != null ? context.getRequester() : "system";
        String rType = dto.getRefType() != null ? dto.getRefType() : defaultRefType;
        String rCode = dto.getRefCode() != null ? dto.getRefCode() : defaultRefCode;
        String rHeaderCode = dto.getRefHeaderCode() != null ? dto.getRefHeaderCode() : rCode;

        return WmsTaskDetail.builder()
                .id(dto.getId() != null ? dto.getId() : SnowflakeId.getInstance().nextId())
                .companyId(context.getCompanyId())
                .taskId(taskId)
                .itemId(item != null ? item.getId() : null)
                .lotId(lot != null ? lot.getId() : null)
                .fromLocationId(fromLoc != null ? fromLoc.getId() : null)
                .toLocationId(toLoc != null ? toLoc.getId() : null)
                .quantity(dto.getQuantity() != null ? dto.getQuantity() : BigDecimal.ZERO)
                .executedQuantity(BigDecimal.ZERO)
                .unit(dto.getUnit())
                .refType(rType)
                .refCode(rCode)
                .refHeaderCode(rHeaderCode)
                .refLineId(dto.getRefLineId())
                .state(ApplicationConstants.WmsTaskState.NEW.getCode())
                .status(ApplicationConstants.STATUS_NEW)
                .createBy(creator)
                .updateBy(creator)
                .createDate(now)
                .modifiedDate(now)
                .version(0L)
                .build();
    }

    public static WmsTaskDetail of(RequestContext context, Long taskId, InvTransactionDTO tx) {
        Instant now = context.getRequestTime() != null ? context.getRequestTime() : Instant.now();
        String creator = context.getRequester() != null ? context.getRequester() : "system";

        return WmsTaskDetail.builder()
                .id(SnowflakeId.getInstance().nextId())
                .companyId(context.getCompanyId())
                .taskId(taskId)
                .itemId(tx.getItemId())
                .lotId(tx.getLotId())
                .fromLocationId(tx.getLocationId())
                .toLocationId(null)
                .quantity(tx.getQuantity() != null ? tx.getQuantity() : BigDecimal.ZERO)
                .executedQuantity(BigDecimal.ZERO)
                .unit(tx.getUnit())
                .state(ApplicationConstants.WmsTaskState.NEW.getCode())
                .status(ApplicationConstants.STATUS_NEW)
                .createBy(creator)
                .updateBy(creator)
                .createDate(now)
                .modifiedDate(now)
                .version(0L)
                .build();
    }
}
