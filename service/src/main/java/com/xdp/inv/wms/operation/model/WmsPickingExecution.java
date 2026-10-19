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
 * Sổ từng lần thực lấy, lưu tại bảng {@code wms_picking_execution}.
 *
 * <p>Mỗi row là một delta đã quét/xác nhận, không phải tổng của task line.
 * Service kiểm tra lô, vị trí, số lượng và idempotency trước khi ghi. Duyệt
 * Picking Web đầy đủ kế hoạch cũng đi qua pipeline execute này.</p>
 *
 * <p>Lượt lấy từ REQ-GI xuất hiện trước GI: request/allocation có giá trị,
 * invHeaderId/invTransactionId để trống. Nhiều GI có thể sử dụng từng phần
 * execution qua {@link WmsPickingIssueLink}; không gán một GI duy nhất vào row
 * này để thay thế liên kết nhiều phần. Lượng GI đang claim phải tính từ link
 * còn hiệu lực, không chỉ lấy quantity trừ issuedQuantity.</p>
 *
 * <p>Tồn chính thức chưa giảm khi lấy hàng. ITEM_LOCATION + CONFIRM_ONLY chỉ
 * ghi ledger, đến GI mới trừ vị trí nguồn; MOVE_TO_STAGING giảm nguồn và tăng
 * staging lúc lấy. OFFICIAL_STOCK không trừ vị trí nguồn giả: CONFIRM_ONLY chỉ
 * ghi ledger, MOVE_TO_STAGING chỉ tăng staging. GI dispatch trừ nguồn/staging
 * tương ứng, đồng thời Core ghi sổ tồn chính thức.</p>
 *
 * <p>Lô, nguồn và vị trí ở đây là dấu vết thực lấy để GI tạo LotTransaction,
 * dispatch và hoàn hàng đúng chỗ. State/issuedQuantity được cập nhật theo
 * lifecycle; hủy giữ row để truy vết thay vì xóa dấu vết quét.</p>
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

    /** Task và dòng kế hoạch trong cùng companyId; một dòng có nhiều execution. */
    @Column(nullable = false)
    Long taskId;

    @Column(nullable = false)
    Long taskLineId;

    /**
     * GI nguồn với nhánh lấy từ GI; null với nhánh REQ-GI, dùng issue link để nối GI.
     */
    Long invHeaderId;

    /**
     * Dòng GI nguồn của nhánh lấy từ GI; null với execution được lấy từ REQ-GI.
     */
    Long invTransactionId;

    /**
     * Đầu yêu cầu nguồn khi lấy từ REQ-GI, tồn tại trước GI.
     */
    Long requestHeaderId;

    /** Dòng WmsRequestLine của REQ-GI; không phải ID dòng GI. */
    Long requestLineId;

    /** Allocation REQ-GI cha, nơi giữ phần tồn chính thức được lấy. */
    Long requestAllocationId;

    /**
     * ID ItemWarehouse của bucket chính thức sẽ được GI tiêu thụ phần giữ.
     */
    Long inventoryStockId;

    /** Vị trí của bucket chính thức, không thay bằng sourceLocationId vật lý. */
    Long inventoryLocationId;

    @Column(nullable = false)
    Long itemId;

    @Column(nullable = false)
    Long siteId;

    @Column(nullable = false)
    Long warehouseId;

    /** LotMaster thực lấy đã được kiểm tra; bắt buộc cả khi Item không quản lý lô. */
    @Column(nullable = false)
    Long lotId;

    /**
     * Snapshot {@link PickingStockSource}: ITEM_LOCATION hoặc OFFICIAL_STOCK.
     * Null legacy là ITEM_LOCATION; không suy đoán lại từ tồn lúc xuất/hoàn.
     */
    @Column(length = 30)
    String stockSource;

    /** Điểm lấy đã xác nhận; OFFICIAL_STOCK không bắt buộc có row tồn vị trí này. */
    Long sourceLocationId;

    /**
     * Vị trí staging: bắt buộc khi MOVE_TO_STAGING; CONFIRM_ONLY để null.
     */
    Long targetLocationId;

    /** Lượng dương của riêng lần lấy này, không đổi thành tổng đã lấy. */
    @Column(nullable = false, precision = 38, scale = 12)
    BigDecimal quantity;

    /** Lượng được lifecycle GI ghi nhận xuất; không thay tổng claim từ issue link. */
    @Column(nullable = false, precision = 38, scale = 12)
    @Builder.Default
    BigDecimal issuedQuantity = BigDecimal.ZERO;

    @Column(nullable = false, length = 20)
    String unit;

    /** Snapshot CONFIRM_ONLY/MOVE_TO_STAGING, giữ đúng cách dispatch/hoàn hàng. */
    @Column(nullable = false, length = 30)
    String locationMode;

    /** Khóa lần xác nhận để service nhận diện retry, không phải mã task/mã lô. */
    @Column(nullable = false, length = 100)
    String idempotencyKey;

    /** Snapshot mã serial, mỗi mã một dòng; row tra cứu nằm ở execution_code. */
    @Column(columnDefinition = "TEXT")
    String serialNumbers;

    /** Snapshot mã pallet/thùng/kiện, mỗi mã một dòng; có thể để trống. */
    @Column(columnDefinition = "TEXT")
    String handlingUnitCodes;

    /** PICKED, PARTIALLY_ISSUED, ISSUED hoặc CANCELLED; tách khỏi workflow task. */
    @Column(nullable = false, length = 20)
    String state;

    /** Ghi delta cho nhánh Picking tham chiếu dòng GI đã tồn tại. */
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
     * Ghi delta từ REQ-GI trước GI. Giữ riêng bucket tồn chính thức và vị trí
     * thực lấy; các GI sau này nối qua WmsPickingIssueLink.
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
