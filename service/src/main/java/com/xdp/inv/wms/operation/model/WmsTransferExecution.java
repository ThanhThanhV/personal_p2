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

/**
 * Dấu vết từng lần điều chuyển vật lý, lưu tại {@code wms_transfer_execution}.
 *
 * <p>Mỗi row là một delta execute của task TRANSFER, gắn đúng cặp LotTransaction
 * nguồn/đích. Khi execute, tồn ItemLocation giảm nguồn/tăng đích và row ở state
 * COMPLETED; tồn ItemWarehouse/LotMaster chính thức chưa vì thế mà ghi sổ.</p>
 *
 * <p>Khi tổng delta đủ để posting, Core ghi sổ chứng từ TRANSFER và service
 * chuyển ledger sang POSTED trong transaction ghi sổ. Nếu posting lỗi sau
 * execute, ledger COMPLETED giữ lại để reconcile posting, không quét/di chuyển
 * lần hai. Hủy trước posting phải hoàn movement rồi chuyển CANCELLED; đã POSTED
 * phải dùng luồng đảo chứng từ, không hủy ledger để tự đảo tồn.</p>
 *
 * <p>Giữ nguyên snapshot cặp nguồn/đích và quantity; state/audit thay đổi theo
 * lifecycle. Idempotency được kiểm tra ở service, mọi liên kết cùng companyId.</p>
 */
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

    /** Task và dòng kế hoạch TRANSFER; một dòng có thể execute nhiều lần. */
    @Column(nullable = false)
    Long taskId;

    @Column(nullable = false)
    Long taskLineId;

    /** Chứng từ điều chuyển được release cho task; không phải header yêu cầu. */
    @Column(nullable = false)
    Long invHeaderId;

    /** Vế nguồn của cặp giao dịch lô, cũng là refId của task line. */
    @Column(nullable = false)
    Long sourceLotTransactionId;

    /** Vế đích của cùng cặp; lượng di chuyển phải cân bằng với vế nguồn. */
    @Column(nullable = false)
    Long targetLotTransactionId;

    @Column(nullable = false)
    Long itemId;

    /** Snapshot chiều nguồn thực hiện, dùng lại khi hoàn movement trước posting. */
    Long sourceSiteId;

    Long sourceWarehouseId;

    Long sourceLocationId;

    Long sourceLotId;

    /** Snapshot chiều đích; lô đích có thể khác lô nguồn của chứng từ. */
    Long targetSiteId;

    Long targetWarehouseId;

    Long targetLocationId;

    Long targetLotId;

    /** Delta dương của lần execute này; không phải lượng tổng trên task line. */
    @Column(nullable = false, precision = 38, scale = 12)
    BigDecimal quantity;

    /** Khóa nhận diện retry của lần xác nhận; không dùng mã task để thay thế. */
    @Column(nullable = false, length = 150)
    String idempotencyKey;

    /** COMPLETED: đã di chuyển; POSTED: đã ghi sổ; CANCELLED: đã hoàn trước posting. */
    @Column(nullable = false, length = 20)
    String state;

    @Column(columnDefinition = "TEXT")
    String comments;

    /** Tạo snapshot lần execute đã kiểm tra; movement và lưu ledger do service quản lý. */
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

    /** Ghi state sau posting; method này không tự ghi sổ tồn chính thức. */
    public void markPosted(RequestContext context) {
        state = ApplicationConstants.WmsTransferExecutionState.POSTED.name();
        touch(context);
    }

    /** Chỉ gọi sau khi service đã kiểm tra chưa POSTED và hoàn movement. */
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
