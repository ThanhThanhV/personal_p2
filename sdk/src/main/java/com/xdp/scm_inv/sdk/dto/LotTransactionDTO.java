package com.xdp.scm_inv.sdk.dto;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.utils.Constants;
import com.xdp.lib.utils.SnowflakeId;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.StringUtils;
import io.swagger.v3.oas.annotations.media.Schema;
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

    @Schema(description = "ID vị trí dùng nội bộ để bổ sung danh mục MD cho lô", hidden = true)
    @JsonIgnore
    Long catalogLocationId;

    @Schema(description = "ID inv đầu phiếu")
    Long invHeaderId;

    @Schema(description = "ID inv transaction")
    Long invTransactionId;

    @Schema(description = "ID inv Kiểm kê chi tiết")
    Long invAuditDetailId;

    @Schema(description = "Phương pháp tính giá vốn (AVERAGE, FIFO, LOT...)")
    String pricingMethod;

    @Schema(description = "Giá tiêu chuẩn")
    BigDecimal standardCost;

    // Loai cua Vi tri trong Kho
    @Schema(description = "Loại vị trí kho")
    String locationType;

    @Schema(description = "Tên vị trí kho")
    String locationName;

    @Schema(description = "Tên kho hàng")
    String warehouseName;

    @Schema(description = "Tên nhà máy / chi nhánh")
    String siteName;

    @Schema(description = "Mã Header tham chiếu gốc (REQ-TRANSFER / REQ-GR / PO Header Code)")
    String refHeaderCode;

    @Schema(description = "ID dòng tham chiếu gốc (REQ-TRANSFER line / PO line ID)")
    Long refId;

    @Schema(description = "Loại tham chiếu")
    String refType;

    @Schema(description = "Đơn giá xuất của lớp lô; với MANUAL_SPECIFIC_COST đây là giá người dùng nhập")
    BigDecimal unitCost;

    /** Giá gốc của lô tại thời điểm xuất, dùng tính giá trị giảm tồn và đối chiếu giá thủ công. */
    @Schema(description = "Giá gốc của lô tại thời điểm phát sinh giao dịch")
    BigDecimal unitCostAtTime;

    // So tien chenh lech (Kiem ke)
    @Schema(description = "Different số tiền/giá trị")
    BigDecimal differentAmount;

    // So luong chenh lech (Kiem ke)
    @Schema(description = "Different số lượng")
    BigDecimal differentQuantity;

    // Gia tri dieu chinh chenh lech
    @Schema(description = "Giá trị chênh lệch điều chỉnh")
    BigDecimal adjustDiffAmount;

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

    /** Dữ liệu nghiệp vụ từ query; mã/tên danh mục được bổ sung theo batch từ MD. */
    public LotTransactionDTO(
            Long id, Long invHeaderId, Long invTransactionId, Long lotId, Long itemId, Long siteId,
            Long warehouseId, Long locationId, String lotCode, String pricingMethod, String unitBase,
            String locationType, String refCode, String refType, String unit, BigDecimal quantity,
            BigDecimal standardCost, BigDecimal unitCost, BigDecimal unitCostAtTime, String transCode,
            Instant expiredDate, String reason, String action, BigDecimal adjustDiffAmount, BigDecimal totalAmount,
            Long companyId, Instant createDate, String createBy, Instant modifiedDate, String updateBy,
            Long version, Integer status, Long catalogLocationId) {
        this.id = id;
        this.invHeaderId = invHeaderId;
        this.invTransactionId = invTransactionId;
        this.lotId = lotId;
        this.itemId = itemId;
        this.siteId = siteId;
        this.warehouseId = warehouseId;
        this.locationId = locationId;
        this.lotCode = lotCode;
        this.pricingMethod = pricingMethod;
        this.unitBase = unitBase;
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
        this.catalogLocationId = catalogLocationId;
        setAuditFields(companyId, createDate, createBy, modifiedDate, updateBy, version, status);
    }

    /** Dữ liệu nghiệp vụ từ query; mã/tên danh mục được bổ sung theo batch từ MD. */
    public LotTransactionDTO(
            Long id, Long invHeaderId, Long invTransactionId, Long lotId, Long itemId, Long siteId,
            Long warehouseId, Long locationId, String lotCode, String pricingMethod, String unitBase,
            String locationType, String refCode, String refType, String unit, BigDecimal quantity,
            BigDecimal standardCost, BigDecimal unitCost, BigDecimal unitCostAtTime, String transCode,
            Instant expiredDate, String reason, String action, Long companyId, Instant createDate, String createBy,
            Instant modifiedDate, String updateBy, Long version, Integer status) {
        this.id = id;
        this.invHeaderId = invHeaderId;
        this.invTransactionId = invTransactionId;
        this.lotId = lotId;
        this.itemId = itemId;
        this.siteId = siteId;
        this.warehouseId = warehouseId;
        this.locationId = locationId;
        this.lotCode = lotCode;
        this.pricingMethod = pricingMethod;
        this.unitBase = unitBase;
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

    public LotTransactionDTO(Long id, Long invHeaderId, Long invTransactionId,
                             Long lotId, Long itemId, Long siteId, Long warehouseId, Long locationId,
                             String lotCode, String itemCode, String itemName, String pricingMethod, String unitBase,
                             String siteCode, String warehouseCode, String locationCode, String locationType, String refCode, String refType, String unit,
                             BigDecimal quantity, BigDecimal standardCost, BigDecimal unitCost, BigDecimal unitCostAtTime, String transCode,
                             Instant expiredDate, String reason, String action,
                             Long companyId, Instant createDate, String createBy, Instant modifiedDate,
                             String updateBy, Long version, Integer status) {
        this.id = id;
        this.invHeaderId = invHeaderId;
        this.invTransactionId = invTransactionId;
        this.lotId = lotId;
        this.itemId = itemId;
        this.siteId = siteId;
        this.warehouseId = warehouseId;
        this.locationId = locationId;
        this.lotCode = lotCode;
        this.itemCode = itemCode;
        this.itemName = itemName;
        this.pricingMethod = pricingMethod;
        this.unitBase = unitBase;
        this.siteCode = siteCode;
        this.warehouseCode = warehouseCode;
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
    public LotTransactionDTO(Long id, Long invHeaderId, Long invTransactionId,
                             Long lotId, Long itemId, Long siteId, Long warehouseId, Long locationId,
                             String lotCode,
                             String itemCode, String itemName, String pricingMethod, String unitBase,
                             String siteCode, String warehouseCode, String locationCode, String locationType, String refCode, String refType, String unit,
                             BigDecimal quantity, BigDecimal standardCost, BigDecimal unitCost, BigDecimal unitCostAtTime, String transCode,
                             Instant expiredDate, String reason, String action, BigDecimal adjustDiffAmount, BigDecimal totalAmount,
                             Long companyId, Instant createDate, String createBy, Instant modifiedDate,
                             String updateBy, Long version, Integer status) {
        this.id = id;
        this.invHeaderId = invHeaderId;
        this.invTransactionId = invTransactionId;
        this.lotId = lotId;
        this.itemId = itemId;
        this.siteId = siteId;
        this.warehouseId = warehouseId;
        this.locationId = locationId;
        this.lotCode = lotCode;
        this.itemCode = itemCode;
        this.itemName = itemName;
        this.pricingMethod = pricingMethod;
        this.unitBase = unitBase;
        this.siteCode = siteCode;
        this.warehouseCode = warehouseCode;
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

    public LotTransactionDTO(Long id, Long invHeaderId, Long invTransactionId,
                             Long lotId, Long itemId, Long siteId, Long warehouseId, Long locationId,
                             String lotCode,
                             String itemCode, String itemName, String pricingMethod, String unitBase,
                             String siteCode, String warehouseCode, String locationCode, String locationType, String refCode, String refType, String unit,
                             BigDecimal quantity, BigDecimal standardCost, BigDecimal unitCost, BigDecimal unitCostAtTime, String transCode,
                             Instant expiredDate, String reason, String action, BigDecimal adjustDiffAmount, BigDecimal totalAmount,
                             Long companyId, Instant createDate, String createBy, Instant modifiedDate,
                             String updateBy, Long version, Integer status, Long catalogLocationId) {
        this(id, invHeaderId, invTransactionId, lotId, itemId, siteId, warehouseId, locationId, lotCode, itemCode, itemName, pricingMethod, unitBase, siteCode, warehouseCode, locationCode, locationType, refCode, refType, unit, quantity, standardCost, unitCost, unitCostAtTime, transCode, expiredDate, reason, action, adjustDiffAmount, totalAmount, companyId, createDate, createBy, modifiedDate, updateBy, version, status);
        this.catalogLocationId = catalogLocationId;
    }


    public LotTransactionDTO(
            Long lotId,
            Long itemId,
            Long siteId,
            Long warehouseId,
            Long locationId,
            String lotCode,
            String unit,
            String itemCode,
            String siteCode,
            String warehouseCode,
            BigDecimal quantity
    ) {
        this.lotId = lotId;
        this.itemId = itemId;
        this.siteId = siteId;
        this.warehouseId = warehouseId;
        this.locationId = locationId;
        this.lotCode = lotCode;
        this.unit = unit;
        this.itemCode = itemCode;
        this.siteCode = siteCode;
        this.warehouseCode = warehouseCode;
        this.quantity = quantity;
    }

    public LotTransactionDTO(
            Long lotId,
            Long itemId,
            Long siteId,
            Long warehouseId,
            Long locationId,
            String lotCode,
            Long invTransactionId,
            String unit,
            String itemCode,
            String siteCode,
            String warehouseCode,
            BigDecimal quantity
    ) {
        this.lotId = lotId;
        this.itemId = itemId;
        this.siteId = siteId;
        this.warehouseId = warehouseId;
        this.locationId = locationId;
        this.lotCode = lotCode;
        this.invTransactionId = invTransactionId;
        this.unit = unit;
        this.itemCode = itemCode;
        this.siteCode = siteCode;
        this.warehouseCode = warehouseCode;
        this.quantity = quantity;
    }


    public static LotTransactionDTO create(
            RequestContext context, Long invHeaderId, String transCode, String transaction,
            InvTransactionDTO invTransaction, LotMasterDTO lotMasterDTO, BigDecimal quantity
    ) {
        boolean isAdjustTransaction =
                ApplicationConstants.TransactionType.ADJ_IN.getValue().equals(transaction)
                        || ApplicationConstants.TransactionType.ADJ_OUT.getValue().equals(transaction);

        BigDecimal actualLotCost = lotMasterDTO.getUnitCost() != null
                ? lotMasterDTO.getUnitCost() : BigDecimal.ZERO;
        // unitCost luôn giữ giá thực tế. Giá tiêu chuẩn được lưu riêng ở standardCost.
        BigDecimal unitCost = isAdjustTransaction
                ? (invTransaction.getUnitCost() != null
                   ? invTransaction.getUnitCost()
                   : actualLotCost)
                : actualLotCost;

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
                .lotId(lotMasterDTO.getId())
                .itemId(invTransaction.getItemId())
                .siteId(invTransaction.getSiteId())
                .warehouseId(invTransaction.getWarehouseId())
                .locationId(lotMasterDTO.getLocationId())
                .itemCode(invTransaction.getItemCode())
                .siteCode(invTransaction.getSiteCode())
                .warehouseCode(invTransaction.getWarehouseCode())
                .locationCode(lotMasterDTO.getLocationCode())
                .locationType(lotMasterDTO.getLocationType())
                .lotCode(lotMasterDTO.getCode())
                .pricingMethod(invTransaction.getPricingMethod())
                .standardCost(invTransaction.getStandardCost())
                .unit(lotMasterDTO.getUnit())
                .unitCost(unitCost)
                .unitCostAtTime(actualLotCost)
                .quantity(quantity)
                .status(Constants.ENTITY_DRAFT)
                .isNew(true)
                .action(transaction)
                .build();
    }

    public void updateTotalAmount() {
        BigDecimal quantity = Optional.ofNullable(this.getQuantity()).orElse(BigDecimal.ZERO);
        BigDecimal unitCost = Optional.ofNullable(this.getUnitCost()).orElse(BigDecimal.ZERO);
        this.setTotalAmount(quantity.multiply(unitCost));
    }

    public String buildKeyItemSite(boolean isCompany, LotTransactionDTO dto) {
        // Group by unit + itemCode + siteCode
        return isCompany
                ? StringUtils.buildMultiKey(dto.getUnit(), dto.getItemId(), 0L)
                : StringUtils.buildMultiKey(dto.getUnit(), dto.getItemId(), dto.getSiteId());
    }

    public String buildKeyLotTransaction(LotTransactionDTO dto) {
        return StringUtils.buildKey(
                dto.getUnitBase(),
                dto.getItemId(), dto.getSiteId(), dto.getWarehouseId(), dto.getLocationId()
        );
    }

}
