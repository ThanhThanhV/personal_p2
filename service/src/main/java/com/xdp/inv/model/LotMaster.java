package com.xdp.inv.model;


// import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.xdp.inv.dto.LotActionInfo;
import com.xdp.inv.dto.request.LotMasterRequest;
import com.xdp.inv.dto.request.LotSplitItem;
import com.xdp.lib.annotation.IdSnowflake;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.models.PersistableEntity;
import com.xdp.lib.utils.MapperUtils;
import com.xdp.lib.utils.SnowflakeId;
import com.xdp.scm_inv.sdk.dto.LotMasterDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ValidationCode;
import com.xdp.scm_inv.sdk.utils.DateUtils;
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

@Entity
@Data
@SuperBuilder
@AllArgsConstructor
@NoArgsConstructor
@EqualsAndHashCode(callSuper = false)
@Table(indexes = {
        @Index(name = "lot_master_idx_code", columnList = "companyId, code"),
        @Index(name = "lot_master_idx_item_code", columnList = "companyId, itemCode"),
        @Index(name = "lot_master_idx_warehouse_code", columnList = "companyId, warehouseCode"),
        @Index(name = "lot_master_idx_location_code", columnList = "companyId, locationCode"),
        @Index(name = "lot_master_idx_site_warehouse_code", columnList = "companyId, siteCode, warehouseCode"),
        @Index(name = "lot_master_idx_inv_transaction_id", columnList = "companyId, invTransactionId"),
        @Index(name = "lot_master_idx_status", columnList = "companyId, status"),
        @Index(name = "lot_master_idx_expired_date", columnList = "companyId, expiredDate"),
        @Index(name = "lot_master_idx_receiver_date", columnList = "companyId, receiverDate"),
        @Index(name = "lot_master_idx_item_warehouse_status_code", columnList = "companyId, itemCode, warehouseCode, status"),
})
@JsonIgnoreProperties(ignoreUnknown = true)
@Slf4j
@FieldDefaults(level = AccessLevel.PRIVATE)
public class LotMaster extends PersistableEntity<Long> {

    @Id
    // @IdSnowflake
    Long id;

    String code;

    String transCode;

    String transType;

    String type;

    Long invHeaderId;

    Long invTransactionId;

    Long index;

    String itemCode;

    @Deprecated
    Long itemId;

    @Deprecated
    Long siteId;

    String siteCode;

    @Deprecated
    Long warehouseId;

    String warehouseCode;

    // Ngày nhập hàng default = ngày giao dịch của inv header
    /*@JsonFormat(
            shape = JsonFormat.Shape.STRING,
            pattern = "yyyy-MM-dd'T'HH:mm:ssZ",
            timezone = "Asia/Ho_Chi_Minh"
    )*/
    @Column(columnDefinition = "TIMESTAMP WITH TIME ZONE")
    Instant receiverDate;

    // Ngày hết hạn bằng ngày nhập hàng  + ngày lưu kho của item (shelfLife)
    /*@JsonFormat(
            shape = JsonFormat.Shape.STRING,
            pattern = "yyyy-MM-dd'T'HH:mm:ssZ",
            timezone = "Asia/Ho_Chi_Minh"
    )*/
    @Column(columnDefinition = "TIMESTAMP WITH TIME ZONE")
    Instant expiredDate;

    // ID Vi tri trong Kho
    @Deprecated
    Long locationId;

    String locationCode;

    // Loai Vi tri trong Kho
    String locationType;

    // Tong so hang nhap ve
    @Builder.Default
    Double quantity = 0D;

    // So luong con lai
    @Builder.Default
    Double available = 0D;

    // Hang giu cho
    // @Builder.Default
    // Double allocated = 0D;

    // Đơn vị tính
    String unit;

    // Giá
    @Builder.Default
    Double unitCost = 0D;

    // Total amount = unitCost * quantity
    BigDecimal totalAmount;

    @Column(columnDefinition = "TEXT")
    String description;

    @Transient
    @Builder.Default
    Double oldAvailable = 0D;

    public void setAvailable(Double available) {
        this.available = available;
        setTotalAmount(BigDecimal.valueOf(getAvailable()).multiply(BigDecimal.valueOf(getUnitCost())));
        if (this.available == 0) {
            setStatus(ApplicationConstants.ENTITY_INACTIVE);
        }
    }

    public void setInitAvailable(Double available) {
        this.available = available;
    }

    public void setQuantity(Double quantity) {
        this.quantity = quantity;
        this.available = quantity;
    }

    public void setUnitCost(Double unitCost) {
        this.unitCost = unitCost;
        setTotalAmount(BigDecimal.valueOf(getAvailable()).multiply(BigDecimal.valueOf(getUnitCost())));
    }

    public static LotMaster createLotMaster(RequestContext context, LotMasterRequest request, String lotCode) {
        return createLotMaster(context, request, lotCode, 0L);
    }

    public static LotMaster createLotMaster(RequestContext context, LotMaster request, String lotCode) {
        return createLotMaster(context, request, lotCode, 0L);
    }

    public static LotMaster splitLotMaster(RequestContext context, LotMaster master, LotSplitItem request, Long index) {
        BigDecimal totalAmount = BigDecimal.valueOf(request.getQuantity()).multiply(BigDecimal.valueOf(master.getUnitCost()));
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
                .itemCode(master.getItemCode())
                .itemId(master.getItemId())
                .receiverDate(master.getReceiverDate())
                .siteId(master.getSiteId())
                .siteCode(master.getSiteCode())
                .warehouseId(master.getWarehouseId())
                .warehouseCode(master.getWarehouseCode())
                .expiredDate(master.getExpiredDate())
                .locationId(master.getLocationId())
                .locationCode(master.getLocationCode())
                .locationType(master.getLocationType())
                .quantity(request.getQuantity())
                .available(request.getQuantity()) // Ban đầu available = quantity
                .unit(unit)
                .unitCost(master.getUnitCost())
                .totalAmount(totalAmount)
                .build();
    }

    public LotHistory split(RequestContext context, Double quantity, LotActionInfo lotActionInfo, LotMaster source) {
        if (lotActionInfo.getCommand().equals(ApplicationConstants.Command.DECREASE.name())) {
            if (this.getAvailable() >= quantity) {
                setAvailable(getAvailable() - quantity);
            }
        } else {
            setAvailable(getAvailable() + quantity);
        }
        setTotalAmount(BigDecimal.valueOf(getAvailable()).multiply(BigDecimal.valueOf(getUnitCost())));
        return LotHistory.transfer(context, quantity, unitCost, lotActionInfo, source);
    }

    public List<LotHistory> transferTo(RequestContext context,
                                       Double newAvailable, Double unitCost,
                                       LotMaster targetLot, InvHeader header) {
        if (this.getAvailable() <= newAvailable) {
            throw new BusinessException(ValidationCode.lot_master_validate_not_transfer_quantity_all);
        }

        List<LotHistory> lotHistories = new ArrayList<>();
        setAvailable(getAvailable() - newAvailable);
        setTotalAmount(BigDecimal.valueOf(getAvailable()).multiply(BigDecimal.valueOf(getUnitCost())));

        // Lay du lieu cu
        LotMaster oldTargetLot = MapperUtils.copy(targetLot, new LotMaster());

        targetLot.setAvailable(targetLot.getAvailable() + newAvailable);
        if (targetLot.isNew()) {
            targetLot.setQuantity(targetLot.getAvailable());
            targetLot.setUnitCost(unitCost);
        }
        targetLot.setTotalAmount(BigDecimal.valueOf(targetLot.getAvailable()).multiply(BigDecimal.valueOf(targetLot.getUnitCost())));

        // Tao Lot History moi tu du lieu goc (DECREASE command) chuyen thanh gia tri am
        LotActionInfo lotActionDes = LotActionInfo.createMerge(ApplicationConstants.Command.DECREASE);
        lotHistories.add(LotHistory.buildHistory(context, this, oldTargetLot, header, lotActionDes, newAvailable));

        if (getAvailable().equals(0.0)) {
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
        if (this.getAvailable() < splitItem.getQuantity()) {
            handleError(errors, this.getId(), "quantity", ValidationCode.lot_master_validate_not_enough_quantity, showError);
            return;
        }

        double newAvailable = this.getAvailable() - splitItem.getQuantity();
        if (newAvailable <= 0) {
            handleError(errors, this.getId(), "quantity", ValidationCode.lot_master_validate_not_enough_quantity_split, showError);
            return;
        }

        // Du lieu nguon cu truoc khi thay doi
        LotMaster oldSourceLot = MapperUtils.copy(this, new LotMaster());

        this.setAvailable(newAvailable);

        // Tao LotActionInfo cho split operation
        LotActionInfo lotActionDec = LotActionInfo.createSplit(ApplicationConstants.Command.DECREASE);
        lotHistories.add(LotHistory.createSplitHistory(context, lotActionDec, oldSourceLot, splitItem.getQuantity(), this.getAvailable()));

        LotActionInfo lotActionInc = LotActionInfo.createSplit(ApplicationConstants.Command.INCREASE);
        lotHistories.add(LotHistory.createSplitHistory(context, lotActionInc, oldSourceLot, targetLot, splitItem.getQuantity()));

        if (getAvailable().equals(0.0)) {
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
    public LotHistory adjustQuantity(RequestContext context, Double quantity, String reason) {
        double newAvailable = this.getAvailable() + quantity;
        if (newAvailable < 0) {
            throw new BusinessException(ValidationCode.request_invalid);
        }
        // Cập nhật số lượng
        this.setAvailable(newAvailable);
        this.setQuantity(this.getQuantity() + quantity);
        this.setTotalAmount(BigDecimal.valueOf(this.getAvailable()).multiply(BigDecimal.valueOf(this.getUnitCost())));

        // Cập nhật trạng thái nếu available = 0
        if (newAvailable == 0) {
            this.setStatus(ApplicationConstants.ENTITY_INACTIVE);
        }

        LotActionInfo lotActionInfo = LotActionInfo.createAdjustment(
                quantity > 0 ? ApplicationConstants.Command.INCREASE : ApplicationConstants.Command.DECREASE
        );

        return LotHistory.createAdjustmentDetail(context, lotActionInfo, this, quantity, reason);
    }

    /**
     * Đóng lot này và tự động tạo lịch sử
     *
     * @param context RequestContext
     * @param reason  Lý do đóng lot
     */
    public LotHistory close(RequestContext context, String reason) {
        if (this.getAvailable() <= 0) {
            throw new BusinessException(ValidationCode.data_has_closed);
        }
        this.setAvailable(0.0);
        this.setStatus(ApplicationConstants.ENTITY_INACTIVE);
        this.setTotalAmount(BigDecimal.ZERO);
        LotActionInfo lotActionInfo = LotActionInfo.createClose(ApplicationConstants.Command.DECREASE);
        return LotHistory.createCloseDetail(context, lotActionInfo, this, reason);
    }

    public LotHistory createHistory(RequestContext context, String parentType, Long parentId) {
        LotActionInfo lotActionInfo = LotActionInfo.createNewLot(ApplicationConstants.Command.INCREASE);
        return LotHistory.createFromMaster(context, lotActionInfo, parentType, parentId, this);
    }

    public static LotMaster createLotMaster(RequestContext context, LotMasterRequest request, String lotCode, Long index) {
        Instant expiredDate = DateUtils.addDays(request.getTransDate(), request.getShelfLife());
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
                .itemCode(request.getItemCode())
                .itemId(request.getItemId())
                .receiverDate(request.getTransDate())
                .siteId(request.getSiteId())
                .siteCode(request.getSiteCode())
                .warehouseId(request.getWarehouseId())
                .warehouseCode(request.getWarehouseCode())
                .expiredDate(expiredDate)
                .locationId(request.getLocationId())
                .locationCode(request.getLocationCode())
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
                .itemCode(request.getItemCode())
                .itemId(request.getItemId())
                .receiverDate(request.getReceiverDate())
                .siteId(request.getSiteId())
                .siteCode(request.getSiteCode())
                .warehouseId(request.getWarehouseId())
                .warehouseCode(request.getWarehouseCode())
                .expiredDate(request.getExpiredDate())
                .locationId(request.getLocationId())
                .locationCode(request.getLocationCode())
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
        this.locationCode = dto.getLocationCode();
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
