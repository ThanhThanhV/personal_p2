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

/**
 * Bảng định danh serial/handling unit đã tham gia một lần picking.
 *
 * <p>Mỗi mã được lưu thành một dòng riêng để database chặn hai PDA cùng sử dụng
 * một serial hoặc handling unit trong các execution khác nhau.</p>
 */
@Entity
@Getter
@Setter
@SuperBuilder
@AllArgsConstructor
@NoArgsConstructor
@EqualsAndHashCode(callSuper = false)
@JsonIgnoreProperties(ignoreUnknown = true)
@FieldDefaults(level = AccessLevel.PRIVATE)
@Table(name = "wms_picking_execution_code", indexes = {
        @Index(name = "wms_pick_code_idx_execution", columnList = "companyId,executionId"),
        @Index(name = "wms_pick_code_idx_task_line", columnList = "companyId,taskLineId")
})
public class WmsPickingExecutionCode extends PersistableEntity<Long> {

    @Id
    Long id;

    @Column(nullable = false)
    Long executionId;

    @Column(nullable = false)
    Long taskId;

    @Column(nullable = false)
    Long taskLineId;

    @Column(nullable = false)
    Long itemId;

    @Column(nullable = false)
    Long lotId;

    @Column(nullable = false, length = 20)
    String codeType;

    @Column(nullable = false, length = 100)
    String code;

    @Column(nullable = false, length = 20)
    String state;

    /** Tạo dòng audit cho một serial hoặc handling unit đã được quét. */
    public static WmsPickingExecutionCode of(
            RequestContext context,
            WmsPickingExecution execution,
            ApplicationConstants.PickingExecutionCodeType codeType,
            String code
    ) {
        return WmsPickingExecutionCode.builder()
                .id(SnowflakeId.getInstance().nextId())
                .companyId(context.getCompanyId())
                .executionId(execution.getId())
                .taskId(execution.getTaskId())
                .taskLineId(execution.getTaskLineId())
                .itemId(execution.getItemId())
                .lotId(execution.getLotId())
                .codeType(codeType.getCode())
                .code(code.trim())
                .state(ApplicationConstants.WmsFulfillmentState.PICKED.name())
                .status(ApplicationConstants.STATUS_ACTIVE)
                .createBy(context.getRequester())
                .updateBy(context.getRequester())
                .createDate(context.getRequestTime())
                .modifiedDate(context.getRequestTime())
                .build();
    }
}
