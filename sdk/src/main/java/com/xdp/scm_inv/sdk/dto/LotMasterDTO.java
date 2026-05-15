package com.xdp.scm_inv.sdk.dto;

// import com.fasterxml.jackson.annotation.JsonFormat;
import com.xdp.lib.utils.SnowflakeId;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.DateUtils;
import com.xdp.scm_inv.sdk.utils.StringUtils;
import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;

import java.math.BigDecimal;
import java.time.Instant;

@Setter
@Getter
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
// Lo hang hoa
public class LotMasterDTO extends XDPBaseDTO {

    Long id;

    String code;

    String transCode;

    String transType;

    String type;

    Long invHeaderId;

    String invHeaderCode;

    Long invTransactionId;

    Long invTransactionRefId;

    Long index;

    Long itemId;

    String itemCode;

    String itemName;

    String itemAccountId;

    Long siteId;

    Long warehouseId;

    /*@JsonFormat(
            shape = JsonFormat.Shape.STRING,
            pattern = "yyyy-MM-dd'T'HH:mm:ssZ",
            timezone = "Asia/Ho_Chi_Minh"
    )*/
    Instant receiverDate;

    // Ngay het han bang (Ngay nhap hang + Ngay luu kho cua Item shelfLife)
    /*@JsonFormat(
            shape = JsonFormat.Shape.STRING,
            pattern = "yyyy-MM-dd'T'HH:mm:ssZ",
            timezone = "Asia/Ho_Chi_Minh"
    )*/
    Instant expiredDate;

    // ID Vi tri trong Kho
    Long locationId;

    // Loai Vi tri trong Kho
    String locationType;

    // Tong so hang nhap ve
    @Builder.Default
    Double quantity = 0D;

    // So luong con lai
    @Builder.Default
    Double available = 0D;

    // Kha dung cu
    @Builder.Default
    Double oldAvailable = 0D;

    // Hang giu cho
    // @Builder.Default
    // Double allocated = 0D;

    // Don vi tinh
    String unit;

    // Don gia
    @Builder.Default
    Double unitCost = 0D;

    // Total amount = unitCost * quantity
    BigDecimal totalAmount;

    String description;

    boolean isNew;

    InvHeaderDTO invHeaderDTO;

    public void updateAvailable(LotMasterDTO update) {
        this.available = update.getAvailable();
    }

    public LotMasterDTO(Long id, String code, String transCode, String type, Long invHeaderId, Long invTransactionId,
                        Long invTransactionRefId, Long index, String itemCode, Long itemId, Long siteId, Long warehouseId,
                        Instant receiverDate, Instant expiredDate, Long locationId, String locationType, Double quantity,
                        Double available, String unit, Double unitCost, BigDecimal totalAmount, String description,
                        Long companyId, Instant createDate, String createBy, Instant modifiedDate,
                        String updateBy, Long version, Integer status) {
        this.id = id;
        this.code = code;
        this.transCode = transCode;
        this.type = type;
        this.invHeaderId = invHeaderId;
        this.invTransactionId = invTransactionId;
        this.invTransactionRefId = invTransactionRefId;
        this.index = index;
        this.itemCode = itemCode;
        this.itemId = itemId;
        this.siteId = siteId;
        this.warehouseId = warehouseId;
        this.receiverDate = receiverDate;
        this.expiredDate = expiredDate;
        this.locationId = locationId;
        this.locationType = locationType;
        this.quantity = quantity;
        this.available = available;
        this.unit = unit;
        this.unitCost = unitCost;
        this.totalAmount = totalAmount;
        this.description = description;
        setAuditFields(companyId, createDate, createBy, modifiedDate, updateBy, version, status);
    }

    public LotMasterDTO(Long id, String code, String transCode, String type, Long invHeaderId, Long invTransactionId,
                        Long index, String itemCode, Long itemId, Long siteId, Long warehouseId, Instant receiverDate,
                        Instant expiredDate, Long locationId, String locationType, Double quantity, Double available,
                        String unit, Double unitCost, BigDecimal totalAmount, String description,
                        Long companyId, Instant createDate, String createBy, Instant modifiedDate,
                        String updateBy, Long version, Integer status) {
        this.id = id;
        this.code = code;
        this.transCode = transCode;
        this.type = type;
        this.invHeaderId = invHeaderId;
        this.invTransactionId = invTransactionId;
        this.index = index;
        this.itemCode = itemCode;
        this.itemId = itemId;
        this.siteId = siteId;
        this.warehouseId = warehouseId;
        this.receiverDate = receiverDate;
        this.expiredDate = expiredDate;
        this.locationId = locationId;
        this.locationType = locationType;
        this.quantity = quantity;
        this.available = available;
        this.unit = unit;
        this.unitCost = unitCost;
        this.totalAmount = totalAmount;
        this.description = description;
        setAuditFields(companyId, createDate, createBy, modifiedDate, updateBy, version, status);
    }

    public LotMasterDTO(Long id, String code, String transCode, String type, Long invHeaderId, String invHeaderCode, Long invTransactionId,
                        Long index, Long itemId, String itemCode, String itemName, String itemAccountId,
                        Long siteId, Long warehouseId, Instant receiverDate, Instant expiredDate, Long locationId,
                        String locationType, Double quantity, Double available, String unit,
                        Double unitCost, BigDecimal totalAmount, String description,
                        Long companyId, Instant createDate, String createBy, Instant modifiedDate,
                        String updateBy, Long version, Integer status) {
        this.id = id;
        this.code = code;
        this.transCode = transCode;
        this.type = type;
        this.invHeaderId = invHeaderId;
        this.invHeaderCode = invHeaderCode;
        this.invTransactionId = invTransactionId;
        this.index = index;
        this.itemId = itemId;
        this.itemCode = itemCode;
        this.itemName = itemName;
        this.itemAccountId = itemAccountId;
        this.siteId = siteId;
        this.warehouseId = warehouseId;
        this.receiverDate = receiverDate;
        this.expiredDate = expiredDate;
        this.locationId = locationId;
        this.locationType = locationType;
        this.quantity = quantity;
        this.available = available;
        this.unit = unit;
        this.unitCost = unitCost;
        this.totalAmount = totalAmount;
        this.description = description;
        setAuditFields(companyId, createDate, createBy, modifiedDate, updateBy, version, status);
    }

    public static LotMasterDTO copy(LotMasterDTO source) {
        return LotMasterDTO.builder()
                .id(source.getId())
                .code(source.getCode())
                .transCode(source.getTransCode())
                .type(source.getType())
                .invHeaderId(source.getInvHeaderId())
                .invTransactionId(source.getInvTransactionId())
                .index(source.getIndex())
                .itemCode(source.getItemCode())
                .itemId(source.getItemId())
                .siteId(source.getSiteId())
                .warehouseId(source.getWarehouseId())
                .receiverDate(source.getReceiverDate())
                .expiredDate(source.getExpiredDate())
                .locationId(source.getLocationId())
                .locationType(source.getLocationType())
                .quantity(source.getQuantity())
                .available(source.getAvailable())
                .unit(source.getUnit())
                .unitCost(source.getUnitCost())
                .totalAmount(source.getTotalAmount())
                .description(source.getDescription())
                .companyId(source.getCompanyId())
                .createDate(source.getCreateDate())
                .createBy(source.getCreateBy())
                .modifiedDate(source.getModifiedDate())
                .updateBy(source.getUpdateBy())
                .status(source.getStatus())
                .build();
    }

    public static LotMasterDTO build(InvHeaderDTO headerDTO, InvTransactionDTO transactionDTO, String lotCode) {
        Instant expiredDate = DateUtils.addDays(headerDTO.getTransDate(), transactionDTO.getShelfLife());
        return LotMasterDTO.builder()
                .id(SnowflakeId.getInstance().nextId())
                .invHeaderId(headerDTO.getId())
                .invTransactionId(transactionDTO.getId())
                .status(ApplicationConstants.ENTITY_ACTIVE)
                .index(0L)
                .code(lotCode)
                .transCode(headerDTO.getTransCode())
                //.type(dto.getType())
                .itemCode(transactionDTO.getItemCode())
                .itemId(transactionDTO.getItemId())
                .receiverDate(headerDTO.getTransDate())
                .siteId(transactionDTO.getSiteId())
                .warehouseId(transactionDTO.getWarehouseId())
                .expiredDate(expiredDate)
                .locationId(transactionDTO.getLocationId())
                .locationType(transactionDTO.getLocationType())
                .quantity(transactionDTO.getQuantity())
                .available(transactionDTO.getQuantity()) // Ban dau available = quantity
                .unit(transactionDTO.getUnit())
                .unitCost(transactionDTO.getUnitCost())
                .totalAmount(transactionDTO.getTotalAmount())
                .createBy(transactionDTO.getCreateBy())
                .updateBy(transactionDTO.getUpdateBy())
                .isNew(true)
                .build();
    }

    public String buildKeyLotMaster(LotMasterDTO dto) {
        return StringUtils.buildKey(
                dto.getUnit(),
                dto.getItemId(),
                dto.getSiteId(),
                dto.getWarehouseId(),
                dto.getLocationId()
        );
    }

    public String buildKeyItemWarehouse(LotMasterDTO dto) {
        return StringUtils.buildKey(
                dto.getUnit(),
                dto.getItemId(),
                dto.getSiteId(),
                dto.getWarehouseId(),
                dto.getLocationId()
        );
    }

    public String buildKeyItemSite(boolean isCompany, LotMasterDTO dto) {
        // Group by unit + itemId + siteId
        return isCompany
                ? StringUtils.buildMultiKey(dto.getUnit(), dto.getItemId(), 0)
                : StringUtils.buildMultiKey(dto.getUnit(), dto.getItemId(), dto.getSiteId());
    }

}
