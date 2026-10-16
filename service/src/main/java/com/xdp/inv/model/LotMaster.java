package com.xdp.inv.model;


// import com.fasterxml.jackson.annotation.JsonFormat;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.xdp.inv.dto.LotActionInfo;
import com.xdp.inv.dto.request.LotMasterRequest;
import com.xdp.inv.dto.request.LotSplitItem;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.models.PersistableEntity;
import com.xdp.lib.utils.MapperUtils;
import com.xdp.lib.utils.SnowflakeId;
import com.xdp.scm_inv.sdk.dto.LotMasterDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ValidationCode;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.persistence.*;
import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;
import lombok.extern.slf4j.Slf4j;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static com.xdp.inv.utils.ValidateUtils.handleError;

/**
 * Số dư lô chính thức, lưu tại bảng {@code lot_master}.
 *
 * <p>Mô tả lô của hàng tại site/kho/bucket chính thức, kèm giá và hạn sử dụng.
 * Khác {@link ItemLocation} là số dư hàng đã cất tại vị trí WMS; một lô có thể
 * nằm ở nhiều vị trí vật lý mà vẫn chung lotId.</p>
 *
 * <p>Outbound luôn phải tìm lô hợp lệ theo phương pháp xuất, kể cả khi Item
 * không bật quản lý lô nhập tay. REQ-GI có thể chọn đích danh hoặc AUTO; lập
 * Picking mới chốt lô kế hoạch, execution giữ lô thực lấy và GI ghi
 * {@link LotTransaction} theo lô đó. Picking không tự trừ số dư lô chính thức;
 * Core posting GI/TRANSFER mới ghi biến động lô và lịch sử.</p>
 *
 * <p>OFFICIAL_STOCK là cách Picking dùng phần tồn lô chính thức chưa cất vào
 * ItemLocation, không phải tạo lô giả hay bỏ qua kiểm tra lô/tồn.</p>
 */
@Entity
@Data
@SuperBuilder
@AllArgsConstructor
@NoArgsConstructor
@EqualsAndHashCode(callSuper = false)
@Table(indexes = {
        @Index(name = "lot_master_idx_code", columnList = "companyId, code"),
        @Index(name = "lot_master_idx_item_id", columnList = "companyId, itemId"),
        @Index(name = "lot_master_idx_warehouse_id", columnList = "companyId, warehouseId"),
        @Index(name = "lot_master_idx_location_id", columnList = "companyId, locationId"),
        @Index(name = "lot_master_idx_site_warehouse_id", columnList = "companyId, siteId, warehouseId"),
        @Index(name = "lot_master_idx_audit_scope",
                columnList = "companyId, siteId, warehouseId, status, locationId, id"),
        @Index(name = "lot_master_idx_inv_transaction_id", columnList = "companyId, invTransactionId"),
        @Index(name = "lot_master_idx_status", columnList = "companyId, status"),
        @Index(name = "lot_master_idx_expired_date", columnList = "companyId, expiredDate"),
        @Index(name = "lot_master_idx_receiver_date", columnList = "companyId, receiverDate"),
        @Index(name = "lot_master_idx_item_warehouse_status_id", columnList = "companyId, itemId, warehouseId, status"),
        @Index(name = "lot_master_idx_lot_catalog", columnList = "companyId, lotCatalogId"),
        @Index(name = "lot_master_uq_manual_binding",
                columnList = "companyId, lotBindingId", unique = true),
})
@JsonIgnoreProperties(ignoreUnknown = true)
@Slf4j
@FieldDefaults(level = AccessLevel.PRIVATE)
@Schema(name = "LotMaster", description = "Lô tồn kho hiện tại của hàng hóa tại nhà máy, kho và vị trí")
public class LotMaster extends PersistableEntity<Long> {

    @Id
    // @IdSnowflake
    @Schema(description = "Định danh lô", example = "1000000000001", accessMode = Schema.AccessMode.READ_ONLY)
    Long id;

    @Schema(description = "Mã lô", example = "LOT-20260918-001")
    String code;

    @Schema(description = "Mã chứng từ phát sinh lô", example = "GR-20260918-001")
    String transCode;

    @Schema(description = "Loại giao dịch phát sinh lô", example = "GR")
    String transType;

    @Schema(description = "Loại lô", example = "AUTO")
    String type;

    @Schema(description = "Định danh chứng từ kho", example = "1000000000101")
    Long invHeaderId;

    @Schema(description = "Định danh dòng giao dịch kho", example = "1000000000201")
    Long invTransactionId;

    /**
     * Catalog nguồn của lô thủ công; null với lô AUTO/legacy.
     */
    @Column(name = "lot_catalog_id")
    @Schema(description = "Định danh danh mục lô thủ công", example = "1000000000301", nullable = true)
    Long lotCatalogId;

    /**
     * Binding Warehouse hoặc Location độc lập định danh lô thủ công; null với AUTO/legacy.
     */
    @Column(name = "lot_binding_id")
    @Schema(description = "Định danh liên kết lô thủ công", example = "1000000000401", nullable = true)
    Long lotBindingId;

    @Schema(description = "Thứ tự lô trong giao dịch", example = "0")
    Long index;

    @Column(nullable = false)
    @Schema(description = "Định danh hàng hóa", example = "1000000000501", requiredMode = Schema.RequiredMode.REQUIRED)
    Long itemId;

    @Column(nullable = false)
    @Schema(description = "Định danh nhà máy", example = "1000000000601", requiredMode = Schema.RequiredMode.REQUIRED)
    Long siteId;

    @Column(nullable = false)
    @Schema(description = "Định danh kho", example = "1000000000701", requiredMode = Schema.RequiredMode.REQUIRED)
    Long warehouseId;

    // Ngày nhập hàng default = ngày giao dịch của inv header
    @Column(columnDefinition = "TIMESTAMP WITH TIME ZONE")
    @Schema(description = "Thời điểm nhập kho", example = "2026-09-18T08:30:00Z")
    Instant receiverDate;

    @Column(name = "manufactured_at")
    Instant manufacturedAt;

    @Column(columnDefinition = "TIMESTAMP WITH TIME ZONE")
    @Schema(description = "Mốc hết hạn loại trừ; giữ nguyên timestamp lịch sử")
    Instant expiredDate;

    /** Vị trí bucket chính thức của lô, có thể khác điểm lấy vật lý sau Put-away. */
    @Schema(description = "Định danh vị trí kho", example = "1000000000801", nullable = true)
    Long locationId;

    // Loại Vị trí trong Kho
    @Schema(description = "Loại vị trí kho", example = "STORAGE", nullable = true)
    String locationType;

    /** Lượng tạo/nhập của lô; không dùng thay available để tính phần còn lại. */
    @Builder.Default
    @Column(precision = 38, scale = 6)
    @Schema(description = "Tổng số lượng nhập vào lô", example = "100.000000")
    BigDecimal quantity = BigDecimal.ZERO;

    /**
     * Số dư lô còn lại theo bộ tính lô, khác ItemWarehouse.available đã trừ giữ.
     * Gợi ý Picking còn phải đối chiếu bucket, allocation và kế hoạch/execution mở.
     */
    @Builder.Default
    @Column(precision = 38, scale = 6)
    @Schema(description = "Số lượng còn khả dụng", example = "80.000000")
    BigDecimal available = BigDecimal.ZERO;

    // Hàng giữ chỗ
    // @Builder.Default
    // BigDecimal allocated = 0D;

    // Đơn vị tính
    @Schema(description = "Đơn vị tính", example = "CAI")
    String unit;

    // Giá
    @Builder.Default
    @Column(precision = 38, scale = 6)
    @Schema(description = "Đơn giá của lô", example = "125000.000000")
    BigDecimal unitCost = BigDecimal.ZERO;

    // Total amount = unitCost * quantity
    @Column(precision = 38, scale = 6)
    @Schema(description = "Tổng giá trị tồn của lô", example = "10000000.000000")
    BigDecimal totalAmount;

    @Column(columnDefinition = "TEXT")
    @Schema(description = "Mô tả lô", example = "Lô nhập tháng 09/2026", nullable = true)
    String description;

    @Transient
    @Builder.Default
    @Schema(description = "Số lượng khả dụng trước khi xử lý", example = "100.000000", accessMode = Schema.AccessMode.READ_ONLY)
    BigDecimal oldAvailable = BigDecimal.ZERO;

    public void setAvailable(BigDecimal available) {
        this.available = available != null ? available : BigDecimal.ZERO;

        setTotalAmount(this.available.multiply(
                unitCost != null ? unitCost : BigDecimal.ZERO
        ));

        if (this.available.compareTo(BigDecimal.ZERO) <= 0) {
            setStatus(ApplicationConstants.ENTITY_INACTIVE);
        } else {
            setStatus(ApplicationConstants.ENTITY_ACTIVE);
        }
    }

    public void setInitAvailable(BigDecimal available) {
        this.available = available;
    }

    public void setQuantity(BigDecimal quantity) {
        this.quantity = quantity;
        this.available = quantity;
    }

    public void setUnitCost(BigDecimal unitCost) {
        this.unitCost = unitCost;
        setTotalAmount(getAvailable().multiply(getUnitCost() != null ? getUnitCost() : BigDecimal.ZERO));
    }

    public static LotMaster createLotMaster(RequestContext context, LotMasterRequest request, String lotCode) {
        return createLotMaster(context, request, lotCode, 0L);
    }

    public static LotMaster createLotMaster(RequestContext context, LotMaster request, String lotCode) {
        return createLotMaster(context, request, lotCode, 0L);
    }

    public static LotMaster splitLotMaster(RequestContext context, LotMaster master, LotSplitItem request, Long index) {
        BigDecimal totalAmount = request.getQuantity().multiply(master.getUnitCost() != null ? master.getUnitCost() : BigDecimal.ZERO);
        //nếu request không có unit thì lấy từ master
        String unit = request.getUnit() != null ? request.getUnit() : master.getUnit();
        return LotMaster.builder()
                .id(SnowflakeId.getInstance().nextId())
                .companyId(context.getCompanyId())
                .createBy(context.getRequester())
                .updateBy(context.getRequester())
                .createDate(context.getRequestTime())
                .modifiedDate(context.getRequestTime())
                .status(ApplicationConstants.ENTITY_ACTIVE)
                .code(request.getCode())
                .invTransactionId(master.getInvTransactionId())
                .invHeaderId(master.getInvHeaderId())
                .index(index)
                .type(master.getType())
                .transCode(master.getTransCode())
                .itemId(master.getItemId())
                .receiverDate(master.getReceiverDate())
                .manufacturedAt(master.getManufacturedAt())
                .siteId(master.getSiteId())
                .warehouseId(master.getWarehouseId())
                .expiredDate(master.getExpiredDate())
                .locationId(master.getLocationId())
                .locationType(master.getLocationType())
                .quantity(request.getQuantity())
                .available(request.getQuantity()) // Ban đầu available = quantity
                .unit(unit)
                .unitCost(master.getUnitCost())
                .totalAmount(totalAmount)
                .build();
    }

    public LotHistory split(RequestContext context,
                            BigDecimal quantity,
                            LotActionInfo lotActionInfo,
                            LotMaster source) {
        BigDecimal qty = quantity != null ? quantity : BigDecimal.ZERO;
        BigDecimal available = getAvailable() != null ? getAvailable() : BigDecimal.ZERO;

        if (ApplicationConstants.Command.DECREASE.name().equals(lotActionInfo.getCommand())) {
            if (available.compareTo(qty) >= 0) {
                setAvailable(available.subtract(qty));
            } else {
                throw new IllegalArgumentException("Available quantity is not enough");
            }
        } else {
            setAvailable(available.add(qty));
        }

        BigDecimal unitCost = getUnitCost() != null ? getUnitCost() : BigDecimal.ZERO;
        setTotalAmount(getAvailable().multiply(unitCost));

        return LotHistory.transfer(context, qty, unitCost, lotActionInfo, source);
    }

    public List<LotHistory> transferTo(RequestContext context,
                                       BigDecimal newAvailable,
                                       BigDecimal unitCost,
                                       LotMaster targetLot,
                                       InvHeader header) {

        BigDecimal transferQty = newAvailable != null ? newAvailable : BigDecimal.ZERO;
        BigDecimal available = getAvailable() != null ? getAvailable() : BigDecimal.ZERO;

        if (available.compareTo(transferQty) <= 0) {
            throw new BusinessException(ValidationCode.lot_master_validate_not_transfer_quantity_all);
        }

        List<LotHistory> lotHistories = new ArrayList<>();

        // Giảm tồn lot nguồn
        setAvailable(available.subtract(transferQty));
        setTotalAmount(getAvailable().multiply(
                getUnitCost() != null ? getUnitCost() : BigDecimal.ZERO));

        // Lưu trạng thái cũ của lot đích
        LotMaster oldTargetLot = MapperUtils.copy(targetLot, new LotMaster());

        // Tăng tồn lot đích
        BigDecimal targetAvailable = targetLot.getAvailable() != null
                ? targetLot.getAvailable()
                : BigDecimal.ZERO;

        targetLot.setAvailable(targetAvailable.add(transferQty));

        if (targetLot.isNew()) {
            targetLot.setQuantity(targetLot.getAvailable());
            targetLot.setUnitCost(unitCost);
        }

        targetLot.setTotalAmount(
                targetLot.getAvailable().multiply(
                        targetLot.getUnitCost() != null
                                ? targetLot.getUnitCost()
                                : BigDecimal.ZERO));

        // Tạo history
        LotActionInfo lotActionDes =
                LotActionInfo.createMerge(ApplicationConstants.Command.DECREASE);

        lotHistories.add(
                LotHistory.buildHistory(
                        context,
                        this,
                        oldTargetLot,
                        header,
                        lotActionDes,
                        transferQty));

        if (getAvailable().compareTo(BigDecimal.ZERO) == 0) {
            lotHistories.add(close(context, "Available is zero"));
        }

        return lotHistories;
    }

    public void splitTo(
            RequestContext context,
            Map<Long, Object> errors,
            LotMaster targetLot,
            LotSplitItem splitItem,
            boolean showError,
            List<LotHistory> lotHistories
    ) {
        BigDecimal quantity = splitItem.getQuantity() != null
                ? splitItem.getQuantity()
                : BigDecimal.ZERO;

        BigDecimal available = getAvailable() != null
                ? getAvailable()
                : BigDecimal.ZERO;

        if (available.compareTo(quantity) < 0) {
            handleError(errors, this.getId(), "quantity",
                    ValidationCode.lot_master_validate_not_enough_quantity,
                    showError);
            return;
        }

        BigDecimal newAvailable = available.subtract(quantity);

        if (newAvailable.compareTo(BigDecimal.ZERO) <= 0) {
            handleError(errors, this.getId(), "quantity",
                    ValidationCode.lot_master_validate_not_enough_quantity_split,
                    showError);
            return;
        }

        // Dữ liệu nguồn cũ trước khi thay đổi
        LotMaster oldSourceLot = MapperUtils.copy(this, new LotMaster());

        this.setAvailable(newAvailable);

        // Tạo LotActionInfo cho split operation
        LotActionInfo lotActionDec =
                LotActionInfo.createSplit(ApplicationConstants.Command.DECREASE);

        lotHistories.add(
                LotHistory.createSplitHistory(
                        context,
                        lotActionDec,
                        oldSourceLot,
                        quantity,
                        this.getAvailable()));

        LotActionInfo lotActionInc =
                LotActionInfo.createSplit(ApplicationConstants.Command.INCREASE);

        lotHistories.add(
                LotHistory.createSplitHistory(
                        context,
                        lotActionInc,
                        oldSourceLot,
                        targetLot,
                        quantity));

        if (getAvailable().compareTo(BigDecimal.ZERO) == 0) {
            lotHistories.add(close(context, "Available is zero"));
        }
    }

    /**
     * Điều chỉnh số lượng của lot này và tự động tạo lịch sử
     *
     * @param context  RequestContext
     * @param quantity Số lượng điều chỉnh (dương = tăng, âm = giảm)
     * @param reason   Lý do điều chỉnh
     */
    public LotHistory adjustQuantity(RequestContext context,
                                     BigDecimal quantity,
                                     String reason) {

        BigDecimal qty = quantity != null ? quantity : BigDecimal.ZERO;

        BigDecimal available = getAvailable() != null
                ? getAvailable()
                : BigDecimal.ZERO;

        BigDecimal currentQuantity = getQuantity() != null
                ? getQuantity()
                : BigDecimal.ZERO;

        BigDecimal newAvailable = available.add(qty);

        if (newAvailable.compareTo(BigDecimal.ZERO) < 0) {
            throw new BusinessException(ValidationCode.request_invalid);
        }

        // Cập nhật số lượng
        setAvailable(newAvailable);
        setQuantity(currentQuantity.add(qty));

        BigDecimal unitCost = getUnitCost() != null
                ? getUnitCost()
                : BigDecimal.ZERO;

        setTotalAmount(newAvailable.multiply(unitCost));

        // Cập nhật trạng thái
        if (newAvailable.compareTo(BigDecimal.ZERO) == 0) {
            setStatus(ApplicationConstants.ENTITY_INACTIVE);
        } else {
            setStatus(ApplicationConstants.ENTITY_ACTIVE);
        }

        LotActionInfo lotActionInfo = LotActionInfo.createAdjustment(
                qty.compareTo(BigDecimal.ZERO) > 0
                        ? ApplicationConstants.Command.INCREASE
                        : ApplicationConstants.Command.DECREASE
        );

        return LotHistory.createAdjustmentDetail(
                context,
                lotActionInfo,
                this,
                qty,
                reason
        );
    }

    /**
     * Đóng lot này và tự động tạo lịch sử
     *
     * @param context RequestContext
     * @param reason  Lý do đóng lot
     */
    public LotHistory close(RequestContext context, String reason) {
        BigDecimal available = getAvailable() != null
                ? getAvailable()
                : BigDecimal.ZERO;

        if (available.compareTo(BigDecimal.ZERO) <= 0) {
            throw new BusinessException(ValidationCode.data_has_closed);
        }

        setAvailable(BigDecimal.ZERO);
        setStatus(ApplicationConstants.ENTITY_INACTIVE);
        setTotalAmount(BigDecimal.ZERO);

        LotActionInfo lotActionInfo =
                LotActionInfo.createClose(ApplicationConstants.Command.DECREASE);

        return LotHistory.createCloseDetail(
                context,
                lotActionInfo,
                this,
                reason);
    }

    public LotHistory createHistory(RequestContext context, String parentType, Long parentId) {
        LotActionInfo lotActionInfo = LotActionInfo.createNewLot(ApplicationConstants.Command.INCREASE);
        return LotHistory.createFromMaster(context, lotActionInfo, parentType, parentId, this);
    }

    public static LotMaster createLotMaster(RequestContext context, LotMasterRequest request, String lotCode, Long index) {
        Instant expiredDate = request.getExpiredAt();
        return LotMaster.builder()
                .id(SnowflakeId.getInstance().nextId())
                .companyId(context.getCompanyId())
                .createBy(context.getRequester())
                .updateBy(context.getRequester())
                .createDate(context.getRequestTime())
                .modifiedDate(context.getRequestTime())
                .status(ApplicationConstants.ENTITY_ACTIVE)
                .code(lotCode)
                .transCode(request.getTransCode())
                .type(request.getType())
                .invTransactionId(request.getId())
                .index(index)
                .itemId(request.getItemId())
                .receiverDate(request.getTransDate())
                .siteId(request.getSiteId())
                .warehouseId(request.getWarehouseId())
                .expiredDate(expiredDate)
                .manufacturedAt(request.getManufacturedAt())
                .locationId(request.getLocationId())
                .locationType(request.getLocationType())
                .quantity(request.getQuantity())
                .available(request.getQuantity()) // Ban đầu available = quantity
                .unit(request.getUnit())
                .unitCost(request.getCost())
                .totalAmount(request.getTotalAmount())
                .description(request.getDescription())
                .build();
    }

    public static LotMaster createLotMaster(RequestContext context, LotMaster request, String lotCode, Long index) {
        return LotMaster.builder()
                .id(SnowflakeId.getInstance().nextId())
                .companyId(context.getCompanyId())
                .createBy(context.getRequester())
                .updateBy(context.getRequester())
                .createDate(context.getRequestTime())
                .modifiedDate(context.getRequestTime())
                .status(ApplicationConstants.ENTITY_ACTIVE)
                .code(lotCode)
                .transCode(request.getTransCode())
                .type(request.getType())
                .invTransactionId(request.getId())
                .index(index)
                .itemId(request.getItemId())
                .receiverDate(request.getReceiverDate())
                .siteId(request.getSiteId())
                .warehouseId(request.getWarehouseId())
                .expiredDate(request.getExpiredDate())
                .manufacturedAt(request.getManufacturedAt())
                .locationId(request.getLocationId())
                .locationType(request.getLocationType())
                .quantity(request.getQuantity())
                .available(request.getQuantity()) // Ban đầu available = quantity
                .unit(request.getUnit())
                .unitCost(request.getUnitCost())
                .totalAmount(request.getTotalAmount())
                .description(request.getDescription())
                .build();
    }

    public void update(RequestContext context, LotMasterDTO dto) {
        this.locationId = dto.getLocationId();
        this.locationType = dto.getLocationType();

        // Audit
        this.setUpdateBy(context.getRequester());
        this.setModifiedDate(context.getRequestTime());
    }

    public void updateAvailable(RequestContext context, LotMaster entity) {
        this.available = entity.getAvailable();

        // Audit
        this.setUpdateBy(context.getRequester());
        this.setModifiedDate(context.getRequestTime());
    }

}
