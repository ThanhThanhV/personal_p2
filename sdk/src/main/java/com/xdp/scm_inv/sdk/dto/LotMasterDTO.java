package com.xdp.scm_inv.sdk.dto;

// import com.fasterxml.jackson.annotation.JsonFormat;
import io.swagger.v3.oas.annotations.media.Schema;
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

    @Schema(description = "Mã định danh (ID)")
    Long id;

    @Schema(description = "Mã đối tượng / Mã giao dịch")
    String code;

    @Schema(description = "Mã loại giao dịch")
    String transCode;

    @Schema(description = "Loại giao dịch")
    String transType;

    @Schema(description = "Phân loại (IN/OUT/TRANSFER...)")
    String type;

    @Schema(description = "ID inv đầu phiếu")
    Long invHeaderId;

    @Schema(description = "Inv đầu phiếu mã")
    String invHeaderCode;

    @Schema(description = "ID inv transaction")
    Long invTransactionId;

    @Schema(description = "ID inv transaction tham chiếu")
    Long invTransactionRefId;

    @Schema(description = "Index")
    Long index;

    @Deprecated
    @Schema(description = "ID vật tư / hàng hóa")
    Long itemId;

    @Schema(description = "Mã vật tư / hàng hóa")
    String itemCode;

    @Schema(description = "Tên vật tư / hàng hóa")
    String itemName;

    @Schema(description = "ID vật tư/hàng hóa tài khoản")
    String itemAccountId;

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

    /*@JsonFormat(
            shape = JsonFormat.Shape.STRING,
            pattern = "yyyy-MM-dd'T'HH:mm:ssZ",
            timezone = "Asia/Ho_Chi_Minh"
    )*/
    @Schema(description = "Receiver ngày")
    Instant receiverDate;

    // Ngay het han bang (Ngay nhap hang + Ngay luu kho cua Item shelfLife)
    /*@JsonFormat(
            shape = JsonFormat.Shape.STRING,
            pattern = "yyyy-MM-dd'T'HH:mm:ssZ",
            timezone = "Asia/Ho_Chi_Minh"
    )*/
    @Schema(description = "Ngày hết hạn giao dịch")
    Instant expiredDate;

    // ID Vi tri trong Kho
    @Deprecated
    @Schema(description = "ID vị trí kho (Zone/Rack/Row)")
    Long locationId;

    @Schema(description = "Mã vị trí kho (Zone/Rack/Row)")
    String locationCode;

    // Loai Vi tri trong Kho
    @Schema(description = "Loại vị trí kho")
    String locationType;

    // Tong so hang nhap ve
    @Builder.Default
    @Schema(description = "Số lượng giao dịch")
    Double quantity = 0D;

    // So luong con lai
    @Builder.Default
    @Schema(description = "Số lượng tồn kho khả dụng (Available)")
    Double available = 0D;

    // Kha dung cu
    @Builder.Default
    @Schema(description = "Old available")
    Double oldAvailable = 0D;

    // Hang giu cho
    // @Builder.Default
    // Double allocated = 0D;

    // Don vi tinh
    @Schema(description = "Đơn vị tính giao dịch")
    String unit;

    // Don gia
    @Builder.Default
    @Schema(description = "Đơn giá vốn vật tư")
    Double unitCost = 0D;

    // Total amount = unitCost * quantity
    @Schema(description = "Tổng giá trị / Tổng số tiền")
    BigDecimal totalAmount;

    @Schema(description = "Mô tả / Ghi chú")
    String description;

    @Schema(description = "Is new")
    boolean isNew;

    @Schema(description = "Inv đầu phiếu dto")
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
