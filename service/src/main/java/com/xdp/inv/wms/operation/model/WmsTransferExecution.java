package com.xdp.inv.wms.operation.model;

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

/** Ledger bất biến cho từng lần xác nhận thực hiện TRANSFER task. */
@Entity
@Getter
@Setter
@SuperBuilder
@AllArgsConstructor
@NoArgsConstructor
@EqualsAndHashCode(callSuper = false)
@Table(
        name = "wms_transfer_execution",
        indexes = {
                @Index(
                        name = "wms_trn_exec_idx_task",
                        columnList = "companyId,taskId,taskLineId"
                ),
                @Index(
                        name = "wms_trn_exec_idx_header",
                        columnList = "companyId,invHeaderId,state"
                )
        }
)
@JsonIgnoreProperties(ignoreUnknown = true)
@FieldDefaults(level = AccessLevel.PRIVATE)
public class WmsTransferExecution extends PersistableEntity<Long> {

    @Id
    Long id;

    @Column(nullable = false)
    Long taskId;

    @Column(nullable = false)
    Long taskLineId;

    @Column(nullable = false)
    Long invHeaderId;

    @Column(nullable = false)
    Long sourceLotTransactionId;

    @Column(nullable = false)
    Long targetLotTransactionId;

    @Column(nullable = false)
    Long itemId;

    Long sourceSiteId;
    Long sourceWarehouseId;
    Long sourceLocationId;
    Long sourceLotId;
    Long targetSiteId;
    Long targetWarehouseId;
    Long targetLocationId;
    Long targetLotId;

    @Column(nullable = false, precision = 38, scale = 12)
    BigDecimal quantity;

    @Column(nullable = false, length = 150)
    String idempotencyKey;

    @Column(nullable = false, length = 20)
    String state;

    @Column(columnDefinition = "TEXT")
    String comments;

    public static WmsTransferExecution completed(
            RequestContext context,
            WmsTask task,
            WmsTaskLine line,
            Long invHeaderId,
            Long targetLotTransactionId,
            Long sourceLocationId,
            Long targetLocationId,
            BigDecimal quantity,
            String idempotencyKey,
            String comments
    ) {
        Instant now = context.getRequestTime() != null
                ? context.getRequestTime()
                : Instant.now();
        String requester = context.getRequester() != null
                ? context.getRequester()
                : "system";

        return WmsTransferExecution.builder()
                .id(SnowflakeId.getInstance().nextId())
                .companyId(context.getCompanyId())
                .taskId(task.getId())
                .taskLineId(line.getId())
                .invHeaderId(invHeaderId)
                .sourceLotTransactionId(line.getRefId())
                .targetLotTransactionId(targetLotTransactionId)
                .itemId(line.getItemId())
                .sourceSiteId(line.getSiteId())
                .sourceWarehouseId(line.getWarehouseId())
                .sourceLocationId(sourceLocationId)
                .sourceLotId(line.getLotId())
                .targetSiteId(line.getToSiteId())
                .targetWarehouseId(line.getToWarehouseId())
                .targetLocationId(targetLocationId)
                .targetLotId(line.getToLotId())
                .quantity(quantity)
                .idempotencyKey(idempotencyKey)
                .state(ApplicationConstants.WmsTransferExecutionState.COMPLETED.name())
                .comments(comments)
                .status(ApplicationConstants.STATUS_ACTIVE)
                .createBy(requester)
                .updateBy(requester)
                .createDate(now)
                .modifiedDate(now)
                .build();
    }

    public boolean isCompleted() {
        return ApplicationConstants.WmsTransferExecutionState.COMPLETED.name()
                .equals(state);
    }

    public boolean isPosted() {
        return ApplicationConstants.WmsTransferExecutionState.POSTED.name()
                .equals(state);
    }

    public void markPosted(RequestContext context) {
        state = ApplicationConstants.WmsTransferExecutionState.POSTED.name();
        touch(context);
    }

    public void markCancelled(RequestContext context) {
        state = ApplicationConstants.WmsTransferExecutionState.CANCELLED.name();
        touch(context);
    }

    private void touch(RequestContext context) {
        setUpdateBy(context.getRequester() != null
                ? context.getRequester()
                : "system");
        setModifiedDate(context.getRequestTime() != null
                ? context.getRequestTime()
                : Instant.now());
    }
}
