package com.xdp.scm_inv.sdk.dto;

import com.xdp.lib.utils.SnowflakeId;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.StringUtils;
import io.swagger.v3.oas.annotations.media.Schema;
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

    @Schema(description = "ID mã lô danh mục; null đối với AUTO/legacy")
    Long lotCatalogId;

    @Schema(description = "ID binding dùng để định danh LotMaster MANUAL")
    Long lotBindingId;

    @Schema(description = "ID inv transaction tham chiếu")
    Long invTransactionRefId;

    @Schema(description = "Index")
    Long index;

    @Schema(description = "ID vật tư dùng nội bộ")
    Long itemId;

    @Schema(description = "Mã vật tư / hàng hóa")
    String itemCode;

    @Schema(description = "Tên vật tư / hàng hóa")
    String itemName;

    @Schema(description = "ID vật tư/hàng hóa tài khoản")
    String itemAccountId;

    @Schema(description = "ID nhà máy/chi nhánh dùng nội bộ")
    Long siteId;

    @Schema(description = "Mã nhà máy / chi nhánh")
    String siteCode;

    @Schema(description = "ID kho dùng nội bộ")
    Long warehouseId;

    @Schema(description = "Mã kho hàng")
    String warehouseCode;

    /*
     * @JsonFormat(
     * shape = JsonFormat.Shape.STRING,
     * pattern = "yyyy-MM-dd'T'HH:mm:ssZ",
     * timezone = "Asia/Ho_Chi_Minh"
     * )
     */
    @Schema(description = "Receiver ngày")
    Instant receiverDate;

    // NSX/HSD thực tế lấy từ dòng nhập hoặc lô nguồn khi điều chuyển.
    /*
     * @JsonFormat(
     * shape = JsonFormat.Shape.STRING,
     * pattern = "yyyy-MM-dd'T'HH:mm:ssZ",
     * timezone = "Asia/Ho_Chi_Minh"
     * )
     */
    @Schema(description = "Ngày sản xuất thực tế của lô; giữ ngày nguồn khi điều chuyển", type = "string", format = "date-time", example = "2026-09-30T17:00:00Z", nullable = true)
    Instant manufacturedAt;

    @Schema(description = "Hạn thực tế của lô dưới dạng timestamp loại trừ. Receipt mới dùng hết ngày HSD theo "
            + "Asia/Ho_Chi_Minh; timestamp legacy giữ nguyên.", type = "string", format = "date-time", example = "2026-10-31T17:00:00Z", nullable = true)
    Instant expiredDate;

    @Schema(description = "ID vị trí kho dùng nội bộ")
    Long locationId;

    @Schema(description = "Mã vị trí kho (Zone/Rack/Row)")
    String locationCode;

    // Loai Vi tri trong Kho
    @Schema(description = "Loại vị trí kho")
    String locationType;

    // Tong so hang nhap ve
    @Builder.Default
    @Schema(description = "Số lượng giao dịch")
    BigDecimal quantity = BigDecimal.ZERO;

    // So luong con lai
    @Builder.Default
    @Schema(description = "Số lượng tồn kho khả dụng (Available)")
    BigDecimal available = BigDecimal.ZERO;

    // Kha dung cu
    @Builder.Default
    @Schema(description = "Old available")
    BigDecimal oldAvailable = BigDecimal.ZERO;

    // Hang giu cho
    // @Builder.Default
    // Double allocated = 0D;

    // Don vi tinh
    @Schema(description = "Đơn vị tính giao dịch")
    String unit;

    // Don gia
    @Builder.Default
    @Schema(description = "Đơn giá lô; trong payload GI MANUAL_SPECIFIC_COST có thể truyền giá vốn tùy chỉnh, bỏ trống hoặc 0 sẽ dùng giá gốc của lô")
    BigDecimal unitCost = BigDecimal.ZERO;

    // Total amount = unitCost * quantity
    @Schema(description = "Tổng giá trị / Tổng số tiền")
    BigDecimal totalAmount;

    @Schema(description = "Mô tả / Ghi chú")
    String description;

    @Schema(description = "Is new")
    boolean isNew;

    @Schema(description = "Inv đầu phiếu dto")
    InvHeaderDTO invHeaderDTO;

    /** Dữ liệu nghiệp vụ từ query; mã/tên danh mục được bổ sung theo batch từ MD. */
    public LotMasterDTO(
            Long id, String code, String transCode, String type, Long invHeaderId, Long invTransactionId,
            Long index, Long itemId, Long siteId, Long warehouseId, Long locationId, String locationType,
            Instant receiverDate, Instant expiredDate, BigDecimal quantity, BigDecimal available, String unit,
            BigDecimal unitCost, BigDecimal totalAmount, String description, Long companyId, Instant createDate,
            String createBy, Instant modifiedDate, String updateBy, Long version, Integer status,
            Instant manufacturedAt) {
        this.id = id;
        this.code = code;
        this.transCode = transCode;
        this.type = type;
        this.invHeaderId = invHeaderId;
        this.invTransactionId = invTransactionId;
        this.index = index;
        this.itemId = itemId;
        this.siteId = siteId;
        this.warehouseId = warehouseId;
        this.locationId = locationId;
        this.locationType = locationType;
        this.receiverDate = receiverDate;
        this.expiredDate = expiredDate;
        this.quantity = quantity;
        this.available = available;
        this.unit = unit;
        this.unitCost = unitCost;
        this.totalAmount = totalAmount;
        this.description = description;
        this.manufacturedAt = manufacturedAt;
        setAuditFields(companyId, createDate, createBy, modifiedDate, updateBy, version, status);
    }

    /** Dữ liệu nghiệp vụ từ query; mã/tên danh mục được bổ sung theo batch từ MD. */
    public LotMasterDTO(
            Long id, String code, String transCode, String type, Long invHeaderId, Long invTransactionId,
            Long invTransactionRefId, Long index, Long itemId, Long siteId, Long warehouseId, Long locationId,
            String locationType, Instant receiverDate, Instant expiredDate, BigDecimal quantity,
            BigDecimal available, String unit, BigDecimal unitCost, BigDecimal totalAmount, String description,
            Long companyId, Instant createDate, String createBy, Instant modifiedDate, String updateBy,
            Long version, Integer status, Instant manufacturedAt) {
        this.id = id;
        this.code = code;
        this.transCode = transCode;
        this.type = type;
        this.invHeaderId = invHeaderId;
        this.invTransactionId = invTransactionId;
        this.invTransactionRefId = invTransactionRefId;
        this.index = index;
        this.itemId = itemId;
        this.siteId = siteId;
        this.warehouseId = warehouseId;
        this.locationId = locationId;
        this.locationType = locationType;
        this.receiverDate = receiverDate;
        this.expiredDate = expiredDate;
        this.quantity = quantity;
        this.available = available;
        this.unit = unit;
        this.unitCost = unitCost;
        this.totalAmount = totalAmount;
        this.description = description;
        this.manufacturedAt = manufacturedAt;
        setAuditFields(companyId, createDate, createBy, modifiedDate, updateBy, version, status);
    }

    /** Dữ liệu nghiệp vụ từ query; mã/tên danh mục được bổ sung theo batch từ MD. */
    public LotMasterDTO(
            Long id, String code, String transCode, String type, Long invHeaderId, String invHeaderCode,
            Long invTransactionId, Long index, Long itemId, Long siteId, Long warehouseId, Long locationId,
            String locationType, Instant receiverDate, Instant expiredDate, BigDecimal quantity,
            BigDecimal available, String unit, BigDecimal unitCost, BigDecimal totalAmount, String description,
            Long companyId, Instant createDate, String createBy, Instant modifiedDate, String updateBy,
            Long version, Integer status, Instant manufacturedAt) {
        this.id = id;
        this.code = code;
        this.transCode = transCode;
        this.type = type;
        this.invHeaderId = invHeaderId;
        this.invHeaderCode = invHeaderCode;
        this.invTransactionId = invTransactionId;
        this.index = index;
        this.itemId = itemId;
        this.siteId = siteId;
        this.warehouseId = warehouseId;
        this.locationId = locationId;
        this.locationType = locationType;
        this.receiverDate = receiverDate;
        this.expiredDate = expiredDate;
        this.quantity = quantity;
        this.available = available;
        this.unit = unit;
        this.unitCost = unitCost;
        this.totalAmount = totalAmount;
        this.description = description;
        this.manufacturedAt = manufacturedAt;
        setAuditFields(companyId, createDate, createBy, modifiedDate, updateBy, version, status);
    }

    // Co thong invTransactionRefId
    public LotMasterDTO(Long id, String code, String transCode, String type, Long invHeaderId, Long invTransactionId,
                        Long invTransactionRefId, Long index,
                        Long itemId, Long siteId, Long warehouseId, Long locationId,
                        String siteCode, String warehouseCode, String locationCode, String locationType, String itemCode,
                        Instant receiverDate, Instant expiredDate, BigDecimal quantity,
                        BigDecimal available, String unit, BigDecimal unitCost, BigDecimal totalAmount, String description,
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
        this.itemId = itemId;
        this.siteId = siteId;
        this.warehouseId = warehouseId;
        this.locationId = locationId;
        this.siteCode = siteCode;
        this.warehouseCode = warehouseCode;
        this.locationCode = locationCode;
        this.locationType = locationType;
        this.itemCode = itemCode;
        this.receiverDate = receiverDate;
        this.expiredDate = expiredDate;
        this.quantity = quantity;
        this.available = available;
        this.unit = unit;
        this.unitCost = unitCost;
        this.totalAmount = totalAmount;
        this.description = description;
        // Info Audit
        setAuditFields(companyId, createDate, createBy, modifiedDate, updateBy, version, status);
    }

    // Co thong tin Co ban
    public LotMasterDTO(Long id, String code, String transCode, String type, Long invHeaderId, Long invTransactionId,
                        Long index, Long itemId, Long siteId, Long warehouseId, Long locationId,
                        String siteCode, String warehouseCode, String locationCode, String locationType, String itemCode,
                        Instant receiverDate, Instant expiredDate, BigDecimal quantity, BigDecimal available,
                        String unit, BigDecimal unitCost, BigDecimal totalAmount, String description,
                        Long companyId, Instant createDate, String createBy, Instant modifiedDate,
                        String updateBy, Long version, Integer status) {
        this.id = id;
        this.code = code;
        this.transCode = transCode;
        this.type = type;
        this.invHeaderId = invHeaderId;
        this.invTransactionId = invTransactionId;
        this.index = index;
        this.itemId = itemId;
        this.siteId = siteId;
        this.warehouseId = warehouseId;
        this.locationId = locationId;
        this.siteCode = siteCode;
        this.warehouseCode = warehouseCode;
        this.locationCode = locationCode;
        this.locationType = locationType;
        this.itemCode = itemCode;
        this.receiverDate = receiverDate;
        this.expiredDate = expiredDate;
        this.quantity = quantity;
        this.available = available;
        this.unit = unit;
        this.unitCost = unitCost;
        this.totalAmount = totalAmount;
        this.description = description;
        // Info Audit
        setAuditFields(companyId, createDate, createBy, modifiedDate, updateBy, version, status);
    }

    // Co thong tin cua hang hoa bo sung
    public LotMasterDTO(Long id, String code, String transCode, String type, Long invHeaderId, String invHeaderCode, Long invTransactionId,
                        Long index, Long itemId, Long siteId, Long warehouseId, Long locationId,
                        String siteCode, String warehouseCode, String locationCode, String locationType, String itemCode,
                        String itemName, String itemAccountId, Instant receiverDate, Instant expiredDate,
                        BigDecimal quantity, BigDecimal available, String unit,
                        BigDecimal unitCost, BigDecimal totalAmount, String description,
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
        this.siteId = siteId;
        this.warehouseId = warehouseId;
        this.locationId = locationId;
        this.siteCode = siteCode;
        this.warehouseCode = warehouseCode;
        this.locationCode = locationCode;
        this.itemCode = itemCode;
        this.itemName = itemName;
        this.itemAccountId = itemAccountId;
        this.receiverDate = receiverDate;
        this.expiredDate = expiredDate;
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
                        Long invTransactionRefId, Long index,
                        Long itemId, Long siteId, Long warehouseId, Long locationId,
                        String siteCode, String warehouseCode, String locationCode, String locationType, String itemCode,
                        Instant receiverDate, Instant expiredDate, BigDecimal quantity,
                        BigDecimal available, String unit, BigDecimal unitCost, BigDecimal totalAmount, String description,
                        Long companyId, Instant createDate, String createBy, Instant modifiedDate,
                        String updateBy, Long version, Integer status,
                        Instant manufacturedAt) {
        this(id, code, transCode, type, invHeaderId, invTransactionId, invTransactionRefId, index, itemId, siteId,
                warehouseId, locationId, siteCode, warehouseCode, locationCode, locationType, itemCode, receiverDate,
                expiredDate, quantity, available, unit, unitCost, totalAmount, description, companyId, createDate,
                createBy, modifiedDate, updateBy, version, status);
        this.manufacturedAt = manufacturedAt;
    }

    public LotMasterDTO(Long id, String code, String transCode, String type, Long invHeaderId, Long invTransactionId,
                        Long index, Long itemId, Long siteId, Long warehouseId, Long locationId,
                        String siteCode, String warehouseCode, String locationCode, String locationType, String itemCode,
                        Instant receiverDate, Instant expiredDate, BigDecimal quantity, BigDecimal available,
                        String unit, BigDecimal unitCost, BigDecimal totalAmount, String description,
                        Long companyId, Instant createDate, String createBy, Instant modifiedDate,
                        String updateBy, Long version, Integer status,
                        Instant manufacturedAt) {
        this(id, code, transCode, type, invHeaderId, invTransactionId, index, itemId, siteId, warehouseId, locationId,
                siteCode, warehouseCode, locationCode, locationType, itemCode, receiverDate, expiredDate, quantity,
                available, unit, unitCost, totalAmount, description, companyId, createDate, createBy, modifiedDate,
                updateBy, version, status);
        this.manufacturedAt = manufacturedAt;
    }

    public LotMasterDTO(Long id, String code, String transCode, String type, Long invHeaderId, String invHeaderCode,
                        Long invTransactionId,
                        Long index, Long itemId, Long siteId, Long warehouseId, Long locationId,
                        String siteCode, String warehouseCode, String locationCode, String locationType, String itemCode,
                        String itemName, String itemAccountId, Instant receiverDate, Instant expiredDate,
                        BigDecimal quantity, BigDecimal available, String unit,
                        BigDecimal unitCost, BigDecimal totalAmount, String description,
                        Long companyId, Instant createDate, String createBy, Instant modifiedDate,
                        String updateBy, Long version, Integer status,
                        Instant manufacturedAt) {
        this(id, code,
                transCode, type, invHeaderId, invHeaderCode, invTransactionId, index, itemId, siteId, warehouseId,
                locationId, siteCode, warehouseCode, locationCode, locationType, itemCode, itemName, itemAccountId,
                receiverDate, expiredDate, quantity, available, unit, unitCost, totalAmount, description, companyId,
                createDate, createBy, modifiedDate, updateBy, version, status);
        this.manufacturedAt = manufacturedAt;
    }

    public void updateAvailable(LotMasterDTO update) {
        this.available = update.getAvailable();
    }

    public static LotMasterDTO copy(LotMasterDTO source) {
        return LotMasterDTO.builder()
                .id(source.getId())
                .code(source.getCode())
                .transCode(source.getTransCode())
                .type(source.getType())
                .invHeaderId(source.getInvHeaderId())
                .invHeaderCode(source.getInvHeaderCode())
                .invTransactionId(source.getInvTransactionId())
                .lotCatalogId(source.getLotCatalogId())
                .lotBindingId(source.getLotBindingId())
                .invTransactionRefId(source.getInvTransactionRefId())
                .index(source.getIndex())
                .itemId(source.getItemId())
                .siteId(source.getSiteId())
                .warehouseId(source.getWarehouseId())
                .locationId(source.getLocationId())
                .itemCode(source.getItemCode())
                .siteCode(source
                        .getSiteCode())
                .warehouseCode(source.getWarehouseCode())
                .locationCode(source.getLocationCode())
                .receiverDate(source.getReceiverDate())
                .expiredDate(source.getExpiredDate())
                .manufacturedAt(source.getManufacturedAt())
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
                .version(
                        source.getVersion())
                .status(source.getStatus())
                .isNew(source.isNew())
                .build();
    }

    public static LotMasterDTO build(InvHeaderDTO headerDTO, InvTransactionDTO transactionDTO, String lotCode) {
        Instant expiredDate = transactionDTO.getExpiredAt();
        return LotMasterDTO.builder()
                .id(SnowflakeId.getInstance().nextId())
                .invHeaderId(headerDTO.getId())
                .invHeaderCode(headerDTO.getCode())
                .invTransactionId(transactionDTO.getId())
                .lotCatalogId(transactionDTO.getSelectedLotCatalogId())
                .status(ApplicationConstants.ENTITY_ACTIVE)
                .index(0L)
                .code(lotCode)
                .transCode(headerDTO.getTransCode())
                //.type(dto.getType())
                .itemId(transactionDTO.getItemId())
                .siteId(transactionDTO.getSiteId())
                .warehouseId(transactionDTO.getWarehouseId())
                .locationId(transactionDTO.getLocationId())
                .itemCode(transactionDTO.getItemCode())
                .siteCode(transactionDTO.getSiteCode())
                .warehouseCode(transactionDTO.getWarehouseCode())
                .locationCode(transactionDTO.getLocationCode())
                .receiverDate(headerDTO.getTransDate())
                .expiredDate(expiredDate)
                .manufacturedAt(transactionDTO.getManufacturedAt())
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
                dto.getItemId(), dto.getSiteId(), dto.getWarehouseId(), dto.getLocationId()
        );
    }

    public String buildKeyItemWarehouse(LotMasterDTO dto) {
        return StringUtils.buildKey(
                dto.getUnit(),
                dto.getItemId(), dto.getSiteId(), dto.getWarehouseId(), dto.getLocationId());
    }

    public String buildKeyItemSite(boolean isCompany, LotMasterDTO dto) {
        // Group by unit + itemCode + siteCode
        return isCompany
                ? StringUtils.buildMultiKey(dto.getUnit(), dto.getItemId(), 0L)
                : StringUtils.buildMultiKey(dto.getUnit(), dto.getItemId(), dto.getSiteId());
    }
}
