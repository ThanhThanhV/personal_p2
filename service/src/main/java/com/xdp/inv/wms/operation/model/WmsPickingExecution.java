package com.xdp.inv.wms.operation.model;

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
import java.util.List;

/**
 * Sổ ghi nhận từng lần quét/xác nhận lấy hàng.
 *
 * <p>Bảng lưu delta thực lấy theo task line, lot và vị trí; idempotencyKey ngăn
 * một lần quét PDA bị ghi nhận hai lần. Dữ liệu này là nguồn dựng lại
 * LotTransaction và thực hiện dispatch/put-back tồn vị trí.</p>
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
@Table(name = "wms_picking_execution", indexes = {
        @Index(name = "wms_pick_exec_idx_task", columnList = "companyId,taskId,state"),
        @Index(name = "wms_pick_exec_idx_gi", columnList = "companyId,invHeaderId,state"),
        @Index(name = "wms_pick_exec_idx_transaction", columnList = "companyId,invTransactionId,state"),
        @Index(name = "wms_pick_exec_idx_source", columnList = "companyId,sourceLocationId,itemId,lotId,state")
})
public class WmsPickingExecution extends PersistableEntity<Long> {

    @Id
    Long id;

    @Column(nullable = false)
    Long taskId;

    @Column(nullable = false)
    Long taskLineId;

    /**
     * Nullable khi Picking được thực hiện trực tiếp từ REQ-GI trước khi phiếu GI tồn tại.
     */
    Long invHeaderId;

    /**
     * Nullable khi Picking được thực hiện trực tiếp từ REQ-GI trước khi dòng GI tồn tại.
     */
    Long invTransactionId;

    /**
     * Yêu cầu và allocation nguồn tồn tại trước GI trong outbound flow chuẩn.
     */
    Long requestHeaderId;

    Long requestLineId;

    Long requestAllocationId;

    /**
     * Bucket tồn chính thức được giữ; tách khỏi sourceLocationId vật lý.
     */
    Long inventoryStockId;

    Long inventoryLocationId;

    @Column(nullable = false)
    Long itemId;

    @Column(nullable = false)
    Long siteId;

    @Column(nullable = false)
    Long warehouseId;

    @Column(nullable = false)
    Long lotId;

    /** Giu nguon cua ke hoach de dispatch/hoan hang dung so ton ban dau. */
    @Column(length = 30)
    String stockSource;

    Long sourceLocationId;

    /**
     * Chỉ bắt buộc với MOVE_TO_STAGING; CONFIRM_ONLY không có vị trí đích.
     */
    Long targetLocationId;

    @Column(nullable = false, precision = 38, scale = 12)
    BigDecimal quantity;

    @Column(nullable = false, precision = 38, scale = 12)
    @Builder.Default
    BigDecimal issuedQuantity = BigDecimal.ZERO;

    @Column(nullable = false, length = 20)
    String unit;

    @Column(nullable = false, length = 30)
    String locationMode;

    @Column(nullable = false, length = 100)
    String idempotencyKey;

    @Column(columnDefinition = "TEXT")
    String serialNumbers;

    @Column(columnDefinition = "TEXT")
    String handlingUnitCodes;

    @Column(nullable = false, length = 20)
    String state;

    public static WmsPickingExecution picked(
            RequestContext context,
            WmsTask task,
            WmsTaskLine line,
            Long invHeaderId,
            Long lotId,
            Long sourceLocationId,
            Long targetLocationId,
            BigDecimal quantity,
            String locationMode,
            String idempotencyKey,
            List<String> serialNumbers,
            List<String> handlingUnitCodes
    ) {
        return WmsPickingExecution.builder()
                .id(SnowflakeId.getInstance().nextId())
                .companyId(context.getCompanyId())
                .taskId(task.getId())
                .taskLineId(line.getId())
                .invHeaderId(invHeaderId)
                .invTransactionId(line.getRefId())
                .itemId(line.getItemId())
                .siteId(line.getSiteId())
                .warehouseId(line.getWarehouseId())
                .lotId(lotId)
                .stockSource(line.getStockSource())
                .sourceLocationId(sourceLocationId)
                .targetLocationId(targetLocationId)
                .quantity(quantity)
                .issuedQuantity(BigDecimal.ZERO)
                .unit(line.getUnit())
                .locationMode(locationMode)
                .idempotencyKey(idempotencyKey)
                .serialNumbers(joinCodes(serialNumbers))
                .handlingUnitCodes(joinCodes(handlingUnitCodes))
                .state(ApplicationConstants.WmsFulfillmentState.PICKED.name())
                .status(ApplicationConstants.STATUS_ACTIVE)
                .createBy(context.getRequester())
                .updateBy(context.getRequester())
                .createDate(context.getRequestTime())
                .modifiedDate(context.getRequestTime())
                .build();
    }

    /**
     * Ghi execution lấy hàng từ REQ-GI trước khi tồn tại phiếu GI.
     * inventoryStockId/inventoryLocationId là nguồn tồn chính thức; sourceLocationId
     * là vị trí vật lý và hai khái niệm này tuyệt đối không được gán lẫn nhau.
     */
    public static WmsPickingExecution pickedFromRequest(
            RequestContext context,
            WmsTask task,
            WmsTaskLine line,
            Long lotId,
            Long sourceLocationId,
            Long targetLocationId,
            BigDecimal quantity,
            String locationMode,
            String idempotencyKey,
            List<String> serialNumbers,
            List<String> handlingUnitCodes
    ) {
        return WmsPickingExecution.builder()
                .id(SnowflakeId.getInstance().nextId())
                .companyId(context.getCompanyId())
                .taskId(task.getId())
                .taskLineId(line.getId())
                .requestHeaderId(line.getRequestHeaderId())
                .requestLineId(line.getRefId())
                .requestAllocationId(line.getRequestAllocationId())
                .inventoryStockId(line.getInventoryStockId())
                .inventoryLocationId(line.getInventoryLocationId())
                .itemId(line.getItemId())
                .siteId(line.getSiteId())
                .warehouseId(line.getWarehouseId())
                .lotId(lotId)
                .stockSource(line.getStockSource())
                .sourceLocationId(sourceLocationId)
                .targetLocationId(targetLocationId)
                .quantity(quantity)
                .issuedQuantity(BigDecimal.ZERO)
                .unit(line.getUnit())
                .locationMode(locationMode)
                .idempotencyKey(idempotencyKey)
                .serialNumbers(joinCodes(serialNumbers))
                .handlingUnitCodes(joinCodes(handlingUnitCodes))
                .state(ApplicationConstants.WmsFulfillmentState.PICKED.name())
                .status(ApplicationConstants.STATUS_ACTIVE)
                .createBy(context.getRequester())
                .updateBy(context.getRequester())
                .createDate(context.getRequestTime())
                .modifiedDate(context.getRequestTime())
                .build();
    }

    private static String joinCodes(List<String> codes) {
        return codes == null || codes.isEmpty()
                ? null
                : String.join("\n", codes);
    }
}
