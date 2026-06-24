package com.xdp.scm_inv.sdk.dto;

// import com.fasterxml.jackson.annotation.JsonFormat;
import io.swagger.v3.oas.annotations.media.Schema;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.utils.Constants;
import com.xdp.lib.utils.SnowflakeId;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.StringUtils;
import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Optional;

@Setter
@Getter
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
// Giao dich cua Lo
public class LotTransactionDTO extends BaseTransactionDTO {

    @Schema(description = "ID kiểm tra")
    Long checkId;

    @Schema(description = "ID inv đầu phiếu")
    Long invHeaderId;

    @Schema(description = "ID inv transaction")
    Long invTransactionId;

    @Schema(description = "ID inv Kiểm kê chi tiết")
    Long invAuditDetailId;

    // Thon tin Lo
    @Deprecated
    @Schema(description = "ID lô hàng")
    Long lotId;

    @Schema(description = "Mã số lô hàng")
    String lotCode;

    // Thong tin Hang hoa
    @Deprecated
    @Schema(description = "ID vật tư / hàng hóa")
    Long itemId;

    @Schema(description = "Mã vật tư / hàng hóa")
    String itemCode;

    @Schema(description = "Tên vật tư / hàng hóa")
    String itemName;

    @Schema(description = "Phương pháp tính giá vốn (AVERAGE, FIFO, LOT...)")
    String pricingMethod;

    @Schema(description = "Đơn vị tính cơ sở")
    String unitBase;

    @Schema(description = "Giá tiêu chuẩn")
    Double standardCost;

    // Nha may
    @Deprecated
    @Schema(description = "ID nhà máy / chi nhánh")
    Long siteId;

    @Schema(description = "Mã nhà máy / chi nhánh")
    String siteCode;

    // Kho
    @Deprecated
    @Schema(description = "ID kho hàng")
    Long warehouseId;

    @Schema(description = "Mã kho hàng")
    String warehouseCode;

    // ID cua Vi tri trong Kho
    @Deprecated
    @Schema(description = "ID vị trí kho (Zone/Rack/Row)")
    Long locationId;

    @Schema(description = "Mã vị trí kho (Zone/Rack/Row)")
    String locationCode;

    // Loai cua Vi tri trong Kho
    @Schema(description = "Loại vị trí kho")
    String locationType;

    @Schema(description = "Mã tham chiếu")
    String refCode;

    @Schema(description = "Loại tham chiếu")
    String refType;

    @Schema(description = "Đơn vị tính giao dịch")
    String unit;

    @Schema(description = "Số lượng giao dịch")
    Double quantity;

    @Schema(description = "Đơn giá vốn vật tư")
    Double unitCost;

    // Don gia tai thoi diem
    @Schema(description = "Unit giá vốn at time")
    Double unitCostAtTime;

    // So tien chenh lech (Kiem ke)
    @Schema(description = "Different số tiền/giá trị")
    BigDecimal differentAmount;

    // So luong chenh lech (Kiem ke)
    @Schema(description = "Different số lượng")
    BigDecimal differentQuantity;

    // Gia tri dieu chinh chenh lech
    @Schema(description = "Giá trị chênh lệch điều chỉnh")
    BigDecimal adjustDiffAmount;

    // Dung de dieu chinh don gia
    @Schema(description = "Tổng giá trị / Tổng số tiền")
    BigDecimal totalAmount;

    @Schema(description = "Mã loại giao dịch")
    String transCode;

    /*@JsonFormat(
            shape = JsonFormat.Shape.STRING,
            pattern = "yyyy-MM-dd'T'HH:mm:ssZ",
            timezone = "Asia/Ho_Chi_Minh"
    )*/
    @Schema(description = "Ngày hết hạn giao dịch")
    Instant expiredDate;

    @Schema(description = "Reason")
    String reason;

    @Schema(description = "Action")
    String action;

    @Schema(description = "Lô hàng transaction Điều chuyển dto")
    LotTransactionTransferDTO lotTransactionTransferDTO;

    public LotTransactionDTO(Long id, Long invHeaderId, Long invTransactionId, Long lotId, String lotCode,
                             Long itemId, String itemCode, String itemName, String pricingMethod, String unitBase,
                             Long siteId, String siteCode, Long warehouseId, String warehouseCode, Long locationId, String locationCode, String locationType, String refCode, String refType, String unit,
                             Double quantity, Double standardCost, Double unitCost, Double unitCostAtTime, String transCode,
                             Instant expiredDate, String reason, String action,
                             Long companyId, Instant createDate, String createBy, Instant modifiedDate,
                             String updateBy, Long version, Integer status) {
        this.id = id;
        this.invHeaderId = invHeaderId;
        this.invTransactionId = invTransactionId;
        this.lotId = lotId;
        this.lotCode = lotCode;
        this.itemId = itemId;
        this.itemCode = itemCode;
        this.itemName = itemName;
        this.pricingMethod = pricingMethod;
        this.unitBase = unitBase;
        this.siteId = siteId;
        this.siteCode = siteCode;
        this.warehouseId = warehouseId;
        this.warehouseCode = warehouseCode;
        this.locationId = locationId;
        this.locationCode = locationCode;
        this.locationType = locationType;
        this.refCode = refCode;
        this.refType = refType;
        this.unit = unit;
        this.quantity = quantity;
        this.standardCost = standardCost;
        this.unitCost = unitCost;
        this.unitCostAtTime = unitCostAtTime;
        this.transCode = transCode;
        this.expiredDate = expiredDate;
        this.reason = reason;
        this.action = action;
        setAuditFields(companyId, createDate, createBy, modifiedDate, updateBy, version, status);
    }

    // Co Total Amount de dieu chinh don gia
    public LotTransactionDTO(Long id, Long invHeaderId, Long invTransactionId, Long lotId, String lotCode,
                             Long itemId, String itemCode, String itemName, String pricingMethod, String unitBase,
                             Long siteId, String siteCode, Long warehouseId, String warehouseCode, Long locationId, String locationCode, String locationType, String refCode, String refType, String unit,
                             Double quantity, Double standardCost, Double unitCost, Double unitCostAtTime, String transCode,
                             Instant expiredDate, String reason, String action, BigDecimal adjustDiffAmount, BigDecimal totalAmount,
                             Long companyId, Instant createDate, String createBy, Instant modifiedDate,
                             String updateBy, Long version, Integer status) {
        this.id = id;
        this.invHeaderId = invHeaderId;
        this.invTransactionId = invTransactionId;
        this.lotId = lotId;
        this.lotCode = lotCode;
        this.itemId = itemId;
        this.itemCode = itemCode;
        this.itemName = itemName;
        this.pricingMethod = pricingMethod;
        this.unitBase = unitBase;
        this.siteId = siteId;
        this.siteCode = siteCode;
        this.warehouseId = warehouseId;
        this.warehouseCode = warehouseCode;
        this.locationId = locationId;
        this.locationCode = locationCode;
        this.locationType = locationType;
        this.refCode = refCode;
        this.refType = refType;
        this.unit = unit;
        this.quantity = quantity;
        this.standardCost = standardCost;
        this.unitCost = unitCost;
        this.unitCostAtTime = unitCostAtTime;
        this.transCode = transCode;
        this.expiredDate = expiredDate;
        this.reason = reason;
        this.action = action;
        this.adjustDiffAmount = adjustDiffAmount;
        this.totalAmount = totalAmount;
        setAuditFields(companyId, createDate, createBy, modifiedDate, updateBy, version, status);
    }

    public LotTransactionDTO(
            Long lotId,
            String lotCode,
            String unit,
            Long itemId,
            String itemCode,
            Long siteId,
            String siteCode,
            Long warehouseId,
            String warehouseCode,
            Double quantity
    ) {
        this.lotId = lotId;
        this.lotCode = lotCode;
        this.unit = unit;
        this.itemId = itemId;
        this.itemCode = itemCode;
        this.siteId = siteId;
        this.siteCode = siteCode;
        this.warehouseId = warehouseId;
        this.warehouseCode = warehouseCode;
        this.quantity = quantity;
    }

    public LotTransactionDTO(
            Long lotId,
            String lotCode,
            Long invTransactionId,
            String unit,
            Long itemId,
            String itemCode,
            Long siteId,
            String siteCode,
            Long warehouseId,
            String warehouseCode,
            Double quantity
    ) {
        this.lotId = lotId;
        this.lotCode = lotCode;
        this.invTransactionId = invTransactionId;
        this.unit = unit;
        this.itemId = itemId;
        this.itemCode = itemCode;
        this.siteId = siteId;
        this.siteCode = siteCode;
        this.warehouseId = warehouseId;
        this.warehouseCode = warehouseCode;
        this.quantity = quantity;
    }


    public static LotTransactionDTO create(
            RequestContext context, Long invHeaderId, String transCode, String transaction,
            InvTransactionDTO invTransaction, LotMasterDTO lotMasterDTO, Double quantity
    ) {
        boolean isAdjustTransaction =
                ApplicationConstants.TransactionType.ADJ_IN.getValue().equals(transaction)
                        || ApplicationConstants.TransactionType.ADJ_OUT.getValue().equals(transaction);

        double unitCost = isAdjustTransaction
                ? (invTransaction.getUnitCost() != null
                ? invTransaction.getUnitCost()
                : lotMasterDTO.getUnitCost())
                : lotMasterDTO.getUnitCost();

        Instant now = context.getRequestTime();

        return LotTransactionDTO.builder()
                .id(SnowflakeId.getInstance().nextId())
                .companyId(context.getCompanyId())
                .createBy(context.getRequester())
                .updateBy(context.getRequester())
                .createDate(now)
                .modifiedDate(now)
                .invHeaderId(invHeaderId)
                .invTransactionId(invTransaction.getId())
                .transCode(transCode)
                .itemId(invTransaction.getItemId())
                .siteId(invTransaction.getSiteId())
                .warehouseId(invTransaction.getWarehouseId())
                .locationId(lotMasterDTO.getLocationId())
                .locationType(lotMasterDTO.getLocationType())
                .lotId(lotMasterDTO.getId())
                .unit(lotMasterDTO.getUnit())
                .unitCost(unitCost)
                .unitCostAtTime(unitCost)
                .quantity(quantity)
                .status(Constants.ENTITY_DRAFT)
                .isNew(true)
                .build();
    }

    public void updateTotalAmount() {
        Double quantity = Optional.ofNullable(this.getQuantity()).orElse(0.0);
        Double unitCost = Optional.ofNullable(this.getUnitCost()).orElse(0.0);
        this.setTotalAmount(BigDecimal.valueOf(quantity * unitCost));
    }

    public String buildKeyItemSite(boolean isCompany, LotTransactionDTO dto) {
        // Group by unit + itemId + siteId
        return isCompany
                ? StringUtils.buildMultiKey(dto.getUnit(), dto.getItemId(), 0)
                : StringUtils.buildMultiKey(dto.getUnit(), dto.getItemId(), dto.getSiteId());
    }

    public String buildKeyLotTransaction(LotTransactionDTO dto) {
        return StringUtils.buildKey(
                dto.getUnitBase(),
                dto.getItemId(),
                dto.getSiteId(),
                dto.getWarehouseId(),
                dto.getLocationId()
        );
    }

}
