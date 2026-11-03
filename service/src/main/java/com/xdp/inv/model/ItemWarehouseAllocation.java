package com.xdp.inv.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.xdp.lib.annotation.IdSnowflake;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.models.PersistableEntity;
import com.xdp.lib.utils.SnowflakeId;
import com.xdp.scm_inv.sdk.dto.BaseTransactionDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.inv.wms.request.model.WmsRequestLine;
import jakarta.persistence.*;
import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * Sổ phần giữ tồn, lưu tại bảng {@code item_warehouse_allocation}.
 *
 * <p>Mỗi row gắn một dòng nghiệp vụ với bucket {@link ItemWarehouse}. WMS
 * REQ-GI/REQ-TRANSFER gửi duyệt mới tạo phần giữ; Picking chỉ lập kế hoạch trên
 * phần giữ này. GI/TRANSFER claim tạo allocation con có refId trỏ về allocation
 * cha, chuyển quyền giữ thay vì tăng tổng allocated lần nữa.</p>
 *
 * <p>executedQuantity của allocation request là phần đã bàn giao cho chứng từ
 * con, không đồng nghĩa hàng đã xuất/ghi sổ. remainingQuantity của cha là phần
 * chưa bàn giao; con theo dõi phần chứng từ chưa tiêu thụ. Fulfillment lưu
 * liên kết/tiến độ, còn bảng này mới là reservation của tồn chính thức.</p>
 *
 * <p>Hủy chứng từ con chưa ghi sổ trả claim về cha; hủy/đóng request chỉ nhả
 * phần giữ được phép theo lifecycle. Entity không tự cập nhật số dư master hay
 * tồn vị trí: service phải xử lý chung transaction và khóa hiện hữu.</p>
 */
@Entity
@Setter
@Getter
@SuperBuilder
@AllArgsConstructor
@NoArgsConstructor
@EqualsAndHashCode(callSuper = false)
@Table(
        name = "item_warehouse_allocation",
        indexes = {
                @Index(name = "item_wh_allocation_idx_ref", columnList = "companyId, refId"),
                @Index(name = "item_wh_allocation_idx_group_id", columnList = "companyId, itemId, warehouseId, siteId, state"),
                @Index(name = "item_wh_allocation_idx_header", columnList = "companyId, type, headerId"),
                @Index(name = "item_wh_allocation_idx_transaction", columnList = "companyId, transactionId"),
                @Index(name = "item_wh_allocation_idx_transaction_ref", columnList = "companyId, transactionId, type, state"),
                @Index(name = "item_wh_allocation_idx_item_warehouse", columnList = "companyId, itemWarehouseId")
        }
)
@JsonIgnoreProperties(ignoreUnknown = true)
@FieldDefaults(level = AccessLevel.PRIVATE)
public class ItemWarehouseAllocation extends PersistableEntity<Long> {

    @Id
    // @IdSnowflake
    Long id;

    /** Allocation cha khi claim; không phải ID dòng request hay dòng GI. */
    @Column(name = "ref_id")
    Long refId;

    /** Bucket tồn chính thức được giữ, trong cùng companyId. */
    @Column(name = "item_warehouse_id")
    Long itemWarehouseId;

    @Column(nullable = false)
    Long siteId;

    @Column(nullable = false)
    Long warehouseId;

    /** Vị trí bucket đang giữ; không đổi thành vị trí lấy/staging WMS. */
    Long locationId;

    @Column(name = "location_type", length = 30)
    String locationType;

    @Column(nullable = false)
    Long itemId;

    /**
     * Lô nguồn khi nghiệp vụ giữ đích danh, hiện dùng cho REQ-TRANSFER/TRANSFER.
     * Allocation REQ-GI theo bucket có thể null; lô ràng buộc nằm ở request line,
     * lô kế hoạch/thực lấy nằm ở task line và picking execution.
     */
    Long lotId;

    /** Chủ sở hữu phần giữ theo AllocationType, ví dụ REQ_GI, GI, REQ_TRANSFER. */
    @Column(name = "type", nullable = false, length = 20)
    String type;

    /** ID đầu phiếu sở hữu, diễn giải theo type; request và chứng từ là hai bảng khác. */
    @Column(name = "header_id", nullable = false)
    Long headerId;

    /** ID dòng sở hữu: WmsRequestLine, InvTransaction hoặc vế nguồn LotTransaction. */
    @Column(name = "transaction_id", nullable = false)
    Long transactionId;

    /** Lượng được cấp cho row, có thể điều chỉnh theo amendment/variance/lifecycle. */
    @Column(name = "reserved_quantity", nullable = false, precision = 38, scale = 6)
    BigDecimal reservedQuantity;

    /** Phần đã bàn giao/tiêu thụ theo type; không mặc định là số đã xuất thực tế. */
    @Column(name = "executed_quantity", nullable = false, precision = 38, scale = 6)
    @Builder.Default
    BigDecimal executedQuantity = BigDecimal.ZERO;

    /** Phần giữ còn sử dụng được trên row sau claim/thực hiện/nhả giữ. */
    @Column(name = "remaining_quantity", nullable = false, precision = 38, scale = 6)
    BigDecimal remainingQuantity;

    /** AllocationState: HOLD, CONFIRMED, RELEASED hoặc CANCELLED; khác workflow. */
    @Column(nullable = false, length = 20)
    String state;

    private static ItemWarehouseAllocation base(
            RequestContext context,
            Long itemWarehouseId,
            Long itemId,
            Long warehouseId,
            Long locationId,
            String locationType,
            Long siteId,
            String type,
            Long headerId,
            Long transactionId,
            BigDecimal quantity,
            String state
    ) {
        return ItemWarehouseAllocation.builder()
                .id(SnowflakeId.getInstance().nextId())
                .companyId(context.getCompanyId())
                .itemWarehouseId(itemWarehouseId)
                .itemId(itemId)
                .warehouseId(warehouseId)
                .locationId(locationId)
                .locationType(locationType)
                .siteId(siteId)
                .type(type)
                .headerId(headerId)
                .transactionId(transactionId)
                .reservedQuantity(quantity)
                .executedQuantity(BigDecimal.ZERO)
                .remainingQuantity(quantity)
                .state(state)
                .build();
    }

    public static ItemWarehouseAllocation ofGI(
            RequestContext context,
            Long itemWarehouseId,
            InvTransaction tran,
            BigDecimal quantity
    ) {
        return base(
                context,
                itemWarehouseId,
                tran.getItemId(),
                tran.getWarehouseId(),
                tran.getLocationId(),
                tran.getLocationType(),
                tran.getSiteId(),
                ApplicationConstants.AllocationType.GI.getValue(),
                tran.getInvHeaderId(),
                tran.getId(),
                quantity,
                ApplicationConstants.AllocationState.HOLD.name()
        );
    }

    /** Tạo giữ theo bucket cho REQ-GI; chưa chốt lô/vị trí thực lấy của Picking. */
    public static ItemWarehouseAllocation ofRequestGI(
            RequestContext context,
            ItemWarehouse stock,
            WmsRequestLine line,
            BigDecimal quantity
    ) {
        return base(
                context,
                stock.getId(),
                line.getItemId(),
                line.getWarehouseId(),
                stock.getLocationId(),
                stock.getLocationType(),
                line.getSiteId(),
                ApplicationConstants.AllocationType.REQ_GI.getValue(),
                line.getHeaderId(),
                line.getId(),
                quantity,
                ApplicationConstants.AllocationState.HOLD.name()
        );
    }

    /** Giữ tồn nguồn và lô cho một dòng REQ-TRANSFER. */
    public static ItemWarehouseAllocation ofRequestTransfer(
            RequestContext context,
            ItemWarehouse stock,
            WmsRequestLine line,
            BigDecimal quantity
    ) {
        ItemWarehouseAllocation allocation = base(
                context,
                stock.getId(),
                line.getItemId(),
                line.getWarehouseId(),
                line.getLocationId(),
                stock.getLocationType(),
                line.getSiteId(),
                ApplicationConstants.AllocationType.REQ_TRANSFER.getValue(),
                line.getHeaderId(),
                line.getId(),
                quantity,
                ApplicationConstants.AllocationState.HOLD.name()
        );
        allocation.setLotId(line.getLotId());
        return allocation;
    }

    /** Tạo allocation con từ REQ-TRANSFER; caller cập nhật số dư claim của cha. */
    public static ItemWarehouseAllocation ofTransfer(
            RequestContext context,
            ItemWarehouseAllocation parent,
            InvHeader header,
            LotTransaction source,
            BigDecimal quantity
    ) {
        ItemWarehouseAllocation allocation = base(
                context,
                parent.getItemWarehouseId(),
                source.getItemId(),
                source.getWarehouseId(),
                source.getLocationId(),
                source.getLocationType(),
                source.getSiteId(),
                ApplicationConstants.AllocationType.TRANSFER.getValue(),
                header.getId(),
                source.getId(),
                quantity,
                ApplicationConstants.AllocationState.HOLD.name()
        );
        allocation.setLotId(source.getLotId());
        allocation.setRefId(parent.getId());
        return allocation;
    }

    public static ItemWarehouseAllocation ofSO(
            RequestContext context,
            ItemWarehouse itemWarehouse,
            BaseTransactionDTO dto,
            BigDecimal quantity
    ) {
        return base(
                context,
                itemWarehouse.getId(),
                dto.getItemId(),
                dto.getWarehouseId(),
                dto.getLocationId(),
                ApplicationConstants.WarehouseType.WAREHOUSE.getValue(),
                dto.getSiteId(),
                ApplicationConstants.AllocationType.SO.getValue(),
                dto.getHeaderId(),
                dto.getId(),
                quantity,
                ApplicationConstants.AllocationState.HOLD.name()
        );
    }

    public static ItemWarehouseAllocation ofDO(
            RequestContext context,
            ItemWarehouseAllocation refAllocation,
            BaseTransactionDTO dto,
            BigDecimal quantity
    ) {
        Long warehouseId = refAllocation.getWarehouseId();
        ItemWarehouseAllocation r = base(
                context,
                refAllocation.getItemWarehouseId(),
                dto.getItemId(),
                warehouseId,
                refAllocation.getLocationId(),
                ApplicationConstants.WarehouseType.WAREHOUSE.getValue(),
                refAllocation.getSiteId(),
                ApplicationConstants.AllocationType.DO.getValue(),
                dto.getHeaderId(),
                dto.getId(),
                quantity,
                ApplicationConstants.AllocationState.HOLD.name()
        );
        r.setRefId(refAllocation.getId());
        return r;
    }

    public static ItemWarehouseAllocation ofDO(
            RequestContext context,
            ItemWarehouse itemWarehouse,
            BaseTransactionDTO dto,
            BigDecimal quantity
    ) {
        return base(
                context,
                itemWarehouse.getId(),
                dto.getItemId(),
                dto.getWarehouseId(),
                dto.getLocationId(),
                ApplicationConstants.WarehouseType.WAREHOUSE.getValue(),
                dto.getSiteId(),
                ApplicationConstants.AllocationType.DO.getValue(),
                dto.getHeaderId(),
                dto.getId(),
                quantity,
                ApplicationConstants.AllocationState.HOLD.name()
        );
    }

    public void updateStateCanceled(RequestContext context) {
        this.setState(ApplicationConstants.AllocationState.CANCELLED.name());
        this.setStatus(ApplicationConstants.STATUS_INACTIVE);
        this.setModifiedDate(Instant.now());
        this.setUpdateBy(context.getRequester());
    }

}
