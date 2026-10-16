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
 * Mã định danh đã quét, lưu tại {@code wms_picking_execution_code}.
 *
 * <p>Một {@link WmsPickingExecution} có nhiều row, mỗi row là một SERIAL hoặc
 * HANDLING_UNIT. Service dùng các row này để tra cứu mã đã dùng, kiểm tra
 * trùng và đồng bộ state khi xuất/hoàn hàng. Hàng không có serial/HU không cần
 * row tại đây; danh sách trên execution chỉ là snapshot để đọc lại.</p>
 *
 * <p>Mã phải được kiểm tra cùng companyId và codeType. Bảng này là dấu vết
 * định danh của lần lấy, không phải bảng số dư tồn hay danh mục serial chung.</p>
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

    /** Lần thực lấy sở hữu mã; không phải ID dòng GI. */
    @Column(nullable = false)
    Long executionId;

    /** Snapshot task/line để truy vết mã về kế hoạch đã giao. */
    @Column(nullable = false)
    Long taskId;

    @Column(nullable = false)
    Long taskLineId;

    /** Hàng/lô thực lấy, sao chép từ execution. */
    @Column(nullable = false)
    Long itemId;

    @Column(nullable = false)
    Long lotId;

    /** PickingExecutionCodeType: SERIAL hoặc HANDLING_UNIT. */
    @Column(nullable = false, length = 20)
    String codeType;

    /** Nội dung mã đã trim; validation rỗng/trùng nằm ở pipeline execute. */
    @Column(nullable = false, length = 100)
    String code;

    /** Trạng thái theo execution sở hữu; không phải trạng thái workflow. */
    @Column(nullable = false, length = 20)
    String state;

    /** Tạo dấu vết một mã đã qua validation, cùng company/task/lô với execution. */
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
