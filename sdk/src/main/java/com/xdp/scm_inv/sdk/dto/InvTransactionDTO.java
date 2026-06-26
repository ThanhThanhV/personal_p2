package com.xdp.scm_inv.sdk.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.utils.Constants;
import com.xdp.lib.utils.SnowflakeId;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;
import org.apache.commons.lang3.ObjectUtils;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

@Setter
@Getter
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
@JsonIgnoreProperties(ignoreUnknown = true)
// Giao dich cua Lo, Hang hoa, Site, Warehouse
public class InvTransactionDTO extends BaseTransactionDTO {

    @Schema(description = "Mã định danh (ID)")
    Long id;

    @Schema(description = "ID kiểm tra")
    Long checkId;

    @Schema(description = "Mã đối tượng / Mã giao dịch")
    String code;

    @Schema(description = "Phân loại (IN/OUT/TRANSFER...)")
    String type;

    @Schema(description = "ID inv đầu phiếu")
    Long invHeaderId;

    @Deprecated
    @Schema(description = "ID lô hàng")
    Long lotId;

    @Schema(description = "Mã lô hàng")
    String lotCode;

    @Deprecated
    @Schema(description = "ID vật tư / hàng hóa")
    Long itemId;

    @Schema(description = "Mã vật tư / hàng hóa")
    String itemCode;

    @Schema(description = "Tên vật tư / hàng hóa")
    String itemName;

    @Schema(description = "Đơn vị tính cơ sở")
    String unitBase;

    @Schema(description = "Hạn sử dụng (số ngày)")
    Integer shelfLife;

    @Schema(description = "Phương pháp tính giá vốn (AVERAGE, FIFO, LOT...)")
    String pricingMethod;

    // Loai giao dich lay tu MD transactionType lay truong Code
    @Schema(description = "Mã loại giao dịch")
    String transCode;

    // Loai giao dich lay tu MD transactionType lay truong Type
    @Schema(description = "Loại giao dịch")
    String transType;

    @Schema(description = "Mã nghiệp vụ giao dịch")
    String transaction;

    @Schema(description = "Ngày giao dịch")
    Instant transDate;

    @Deprecated
    @Schema(description = "ID nhà máy / chi nhánh")
    Long siteId;

    @Schema(description = "Mã nhà máy / chi nhánh")
    String siteCode;

    @Deprecated
    @Schema(description = "ID kho hàng")
    Long warehouseId;

    @Schema(description = "Mã kho hàng")
    String warehouseCode;

    // Tai khoan ghi co
    @Schema(description = "Tài khoản kế toán ghi Có")
    String credit;

    // Tai khoan ghi no
    @Schema(description = "Tài khoản kế toán ghi Nợ")
    String debit;

    // He thong tai khoan
    @Schema(description = "ID hệ thống tài khoản (COA)")
    Long coaId;

    // So ke toan
    @Schema(description = "ID sổ cái kế toán (SOB)")
    Long sobId;

    // ID Vi tri trong kho
    @Deprecated
    @Schema(description = "ID vị trí kho (Zone/Rack/Row)")
    Long locationId;

    @Schema(description = "Mã vị trí kho (Zone/Rack/Row)")
    String locationCode;

    // Duong dan Vi tri trong kho
    @Schema(description = "Đường dẫn vị trí kho")
    String locationPath;

    // Loai Vi tri trong kho
    @Schema(description = "Loại vị trí kho")
    String locationType;

    @Schema(description = "Số lượng giao dịch")
    Double quantity;

    @Schema(description = "Đơn vị tính giao dịch")
    String unit;

    @Schema(description = "Giá tiêu chuẩn")
    Double standardCost;

    @Schema(description = "Đơn giá vốn vật tư")
    Double unitCost;

    // Total Amount = unitCost * quantity
    @Schema(description = "Tổng giá trị / Tổng số tiền")
    BigDecimal totalAmount;

    // Gia tri chenh lech dung cho Dieu chinh
    @Schema(description = "Giá trị chênh lệch điều chỉnh")
    BigDecimal adjustDiffAmount;

    // Dieu chinh Hang hoa Hoa don day sang (TK: 156)
    @Schema(description = "Chênh lệch giá trị hàng hóa điều chỉnh")
    BigDecimal adjustInvDiffAmount;

    // Dieu chinh Gia von Hoa don day sang (TK: 632)
    @Schema(description = "Chênh lệch giá vốn hàng bán điều chỉnh")
    BigDecimal adjustCogsDiffAmount;

    @Schema(description = "Trạng thái xử lý")
    String state;

    @Schema(description = "Mô tả / Ghi chú")
    String description;

    @Schema(description = "Trạng thái của phiếu kho")
    Integer headerStatus;

    @Schema(description = "Cau hinh check kho")
    String configWarehouse;

    @Schema(description = "Danh sách hạch toán kế toán chi tiết")
    List<InvAccountingDTO> invAccountingDTOs;

    @Builder.Default
    List<LotTransactionDTO> lotTransactions = new ArrayList<>();

    @Builder.Default
    List<LotMasterDTO> lotMasterDTOs = new ArrayList<>();

    public static BigDecimal getTotalAmount(String transaction, InvTransactionDTO dto) {
        BigDecimal quantity =
                BigDecimal.valueOf(Optional.ofNullable(dto.getQuantity()).orElse(0.0));

        BigDecimal unitCost =
                BigDecimal.valueOf(Optional.ofNullable(dto.getUnitCost()).orElse(0.0));

        BigDecimal totalAmount =
                Optional.ofNullable(dto.getTotalAmount()).orElse(BigDecimal.ZERO);

        // GR + NO_COST + unitCost = 0 → giu nguyen
        if (ApplicationConstants.TransactionType.GR.getValue().equals(transaction)
                && ApplicationConstants.PricingMethod.NO_COST.getValue().equals(dto.getPricingMethod())
                && unitCost.compareTo(BigDecimal.ZERO) == 0) {
            return totalAmount;
        }

        if (quantity.compareTo(BigDecimal.ZERO) == 0) {
            return totalAmount;
        }

        return quantity.multiply(unitCost);
    }

    public InvTransactionDTO(Long id, String code, String type, Long refId, String refCode, String refHeaderCode,
                             Long invHeaderId, Long lotId, Long itemId, String itemCode, String unitBase,
                             Integer shelfLife, String pricingMethod, String transCode, String transType, String transaction,
                             Instant transDate, Long siteId, Long warehouseId, String credit, String debit, Long coaId, Long sobId,
                             Long locationId, String locationPath, String locationType, Double quantity, String unit,
                             Double standardCost, Double unitCost, BigDecimal totalAmount, String state, String description, Integer headerStatus,
                             Long companyId, Instant createDate, String createBy, Instant modifiedDate,
                             String updateBy, Long version, Integer status) {
        this.id = id;
        this.code = code;
        this.type = type;
        this.refId = refId;
        this.refCode = refCode;
        this.refHeaderCode = refHeaderCode;
        this.invHeaderId = invHeaderId;
        this.lotId = lotId;
        this.itemId = itemId;
        this.itemCode = itemCode;
        this.unitBase = unitBase;
        this.shelfLife = shelfLife;
        this.pricingMethod = pricingMethod;
        this.transCode = transCode;
        this.transType = transType;
        this.transaction = transaction;
        this.transDate = transDate;
        this.siteId = siteId;
        this.warehouseId = warehouseId;
        this.credit = credit;
        this.debit = debit;
        this.coaId = coaId;
        this.sobId = sobId;
        this.locationId = locationId;
        this.locationPath = locationPath;
        this.locationType = locationType;
        this.quantity = quantity;
        this.unit = unit;
        this.standardCost = standardCost;
        this.unitCost = unitCost;
        this.totalAmount = totalAmount;
        this.state = state;
        this.description = description;
        this.headerStatus = headerStatus;
        setAuditFields(companyId, createDate, createBy, modifiedDate, updateBy, version, status);
    }

    public static InvTransactionDTO create(RequestContext context, String transaction, InvTransactionDTO dto) {
        Long id = (ObjectUtils.isNotEmpty(dto.getRefCode()) || ObjectUtils.isEmpty(dto.getId()))
                ? SnowflakeId.getInstance().nextId()
                : dto.getId();

        Instant now = context.getRequestTime();

        return InvTransactionDTO.builder()
                .id(id)
                .companyId(context.getCompanyId())
                .createBy(context.getRequester())
                .updateBy(context.getRequester())
                .code(dto.getCode())
                .createDate(now)
                .modifiedDate(now)
                .status(Constants.ENTITY_ACTIVE)
                .invHeaderId(dto.getInvHeaderId())
                .refId(dto.getRefId())
                .refCode(dto.getRefCode())
                .refHeaderCode(dto.getRefHeaderCode())
                .lotId(dto.getLotId())
                .lotCode(dto.getLotCode())
                .itemId(dto.getItemId())
                .itemCode(dto.getItemCode())
                .siteId(dto.getSiteId())
                .siteCode(dto.getSiteCode())
                .warehouseId(dto.getWarehouseId())
                .warehouseCode(dto.getWarehouseCode())
                .credit(dto.getCredit())
                .debit(dto.getDebit())
                .coaId(dto.getCoaId())
                .sobId(dto.getSobId())
                .locationId(dto.getLocationId())
                .locationCode(dto.getLocationCode())
                .locationPath(dto.getLocationPath())
                .locationType(dto.getLocationType())
                .quantity(dto.getQuantity())
                .unit(dto.getUnit())
                .unitCost(dto.getUnitCost())
                .totalAmount(getTotalAmount(transaction, dto))
                .adjustDiffAmount(dto.getAdjustDiffAmount())
                .state(dto.getState())
                .description(dto.getDescription())
                .isNew(true)
                .build();
    }

    public void update(RequestContext context, String transaction, InvTransactionDTO dto) {
        Instant now = context.getRequestTime();

        this.itemId = dto.getItemId();
        this.itemCode = dto.getItemCode();
        this.siteId = dto.getSiteId();
        this.siteCode = dto.getSiteCode();
        this.warehouseId = dto.getWarehouseId();
        this.warehouseCode = dto.getWarehouseCode();
        this.locationId = dto.getLocationId();
        this.locationCode = dto.getLocationCode();
        this.lotId = dto.getLotId();
        this.lotCode = dto.getLotCode();
        this.locationPath = dto.getLocationPath();
        this.locationType = dto.getLocationType();
        this.quantity = dto.getQuantity();
        this.debit = dto.getDebit();
        this.credit = dto.getCredit();
        this.coaId = dto.getCoaId();
        this.sobId = dto.getSobId();
        this.unit = dto.getUnit();
        this.unitCost = dto.getUnitCost();
        this.totalAmount = getTotalAmount(transaction, dto);
        this.adjustDiffAmount = dto.getAdjustDiffAmount();
        this.state = dto.getState();
        this.description = dto.getDescription();
        // Audit
        this.setUpdateBy(context.getRequester());
        this.setModifiedDate(now);
        this.setNew(false);
    }

}
