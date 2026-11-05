package com.xdp.scm_inv.sdk.dto;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.xdp.lib.models.CouchDbEntity;
import com.xdp.scm_inv.sdk.cache.CacheId;
import com.xdp.scm_inv.sdk.cache.CacheIndex;
import com.xdp.scm_inv.sdk.dto.response.ItemSuggestResponse;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ExpiryCalculationMethod;
import com.xdp.scm_inv.sdk.utils.StringUtils;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;

@EqualsAndHashCode(callSuper = true)
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
@Data
// Hang hoa
@JsonIgnoreProperties(ignoreUnknown = true)
@Deprecated(forRemoval = true)
public class ItemDTO extends XDPBaseDTO implements CacheId<Long>, CouchDbEntity {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    @Schema(description = "Sku")
    String sku;

    @Override
    @CacheIndex(name = "code", priority = 10)
    @Schema(description = "Mã đối tượng / Mã giao dịch")
    public String getCode() {
        return super.getCode();
    }

    @Schema(description = "Tên đối tượng")
    String name;

    @Schema(description = "Mô tả / Ghi chú")
    String description;

    // Base unit
    @Schema(description = "Đơn vị tính giao dịch")
    String unit;

    // Item Type lay o trong Category
    @Schema(description = "Vật tư/hàng hóa loại")
    String itemType;

    // Loai hang hoa
    @Schema(description = "ID goods loại")
    Long goodsTypeId;

    // Xuat su
    @Schema(description = "ID goods origin")
    Long goodsOriginId;

    // Nhom hang hoa
    @Schema(description = "ID goods nhóm")
    Long goodsGroupId;

    @Schema(description = "Goods nhóm mã")
    String goodsGroupCode;

    // Thuoc tinh hang hoa
    @Schema(description = "ID goods property")
    Long goodsPropertyId;

    // Phuong thuc tinh gia
    @Schema(description = "Phương pháp tính giá vốn (AVERAGE, FIFO, LOT...)")
    String pricingMethod;

    @Builder.Default
    @Schema(description = "Cờ quản lý lô hiện hữu dùng cho điều chuyển; độc lập với useManualLot")
    Boolean lotManaged = false;

    @Builder.Default
    @Schema(description = "Có bắt buộc chọn mã lô từ danh mục khi nhập kho hay không. "
            + "false: hệ thống tự sinh lô như hiện tại; true: người dùng chọn lô thủ công.", defaultValue = "false")
    Boolean useManualLot = false;

    @Schema(description = "Quản lý hạn sử dụng; dữ liệu hiệu lực bắt buộc có giá trị sau cutover",
            defaultValue = "false", nullable = false)
    Boolean expiryManaged;

    @Schema(description = "Phương thức HSD: theo NSX, ngày giao dịch hoặc nhập trực tiếp", allowableValues = {
            ExpiryCalculationMethod.MANUFACTURE_DATE, ExpiryCalculationMethod.TRANSACTION_DATE,
            ExpiryCalculationMethod.MANUAL}, nullable = true)
    String expiryCalculationMethod;

    @Schema(description = "Số ngày HSD nguyên dương; không dùng cho phương thức MANUAL")
    Integer expiryDays;

    @Schema(description = "Phiên bản cấu hình HSD do backend quản lý; dữ liệu cũ null được hiểu là 1 và chuẩn hóa khi cập nhật",
            accessMode = Schema.AccessMode.READ_ONLY, minimum = "1", nullable = true, example = "3")
    Long expiryPolicyVersion;

    // Chi phi tieu chuan (Danh cho Phuong phap tinh gia = SC)
    @Schema(description = "Giá tiêu chuẩn")
    BigDecimal standardCost;

    @Schema(description = "Last giá vốn")
    BigDecimal lastCost;

    @Schema(description = "Average giá vốn")
    BigDecimal averageCost;

    // So ngay mua toi thieu cua hang hoa don vi tinh ngay
    @Schema(description = "Lead time")
    Integer leadTime;

    // Ton kho an toan
    @Schema(description = "Safety stock")
    Long safetyStock;

    // Luu kho
    @Schema(description = "Stock")
    Boolean stock;

    // So ngay hang ton kho
    @Schema(description = "Số ngày tồn kho; độc lập với expiryDays")
    Integer shelfLife;

    // Muc ton kho nho nhat
    @Schema(description = "Min on hand")
    Integer minOnHand;

    // Muc ton kho lon nhat
    @Schema(description = "Max on hand")
    Integer maxOnHand;

    // Tai khoan ke toan
    @Schema(description = "ID tài khoản")
    String accountId;

    // Tai khoan doanh thu
    @Schema(description = "Revenue tài khoản")
    String revenueAccount;

    // Tai khoan ke toan
    @Schema(description = "Cogs tài khoản")
    String cogsAccount;

    // Trong luong vat tu
    @Schema(name = "grossWeight", description = "Trong luong vat tu")
    Double grossWeight;

    // Don vi tinh cua trong luong
    @Schema(name = "weightUnit", description = "Don vi tinh cua trong luong")
    String weightUnit;

    // Quy cach dong kien
    @Schema(name = "size", description = "Quy cach dong kien")
    String size;

    // Khoi luong tinh (kg)
    @Schema(name = "netWeight", description = "Khối lượng tịnh (kg)")
    Double netWeight;

    // Ma vat tu thay the
    @Schema(name = "oldMaterialNumber", description = "Ma vat tu thay the (Lay tu Danh muc Vat tu)")
    String oldMaterialNumber;

    @Schema(name = "vendorId", description = "ID nha cung cap")
    Long vendorId;

    @Schema(name = "vendorItemCode", description = "Mã hàng NCC quản lý")
    String vendorItemCode;


    @Schema(name = "itemNameXML", description = "Tên hàng hoá theo XML")
    String itemNameXML;

    @Schema(name = "orgId", description = "ID to chuc")
    Long orgId;

    @Schema(description = "Item có quản lý từng đơn vị bằng serial hay không", defaultValue = "false")
    @Builder.Default
    Boolean serialRequired = false;

    @Schema(description = "Bắt buộc nhập serial vật lý của nhà cung cấp/người dùng. "
            + "Chỉ có ý nghĩa khi serialRequired=true; false dùng serial vật lý do hệ thống sinh.",
            defaultValue = "false")
    @Builder.Default
    @JsonAlias("supplierSerialRequired")
    Boolean serialSupplierRequired = false;

    @Schema(description = "Hình thức hàng hoá (code Category type=form)")
    String tagType;

    @Schema(description = "Tags nội bộ/khách hàng (list code Category type=form)")
    List<String> tags;

    @Schema(description = "Converted quantities")
    Map<String, Double> convertedQuantities;

    @Schema(description = "Exchanges")
    List<ItemExchangeDTO> exchanges;

    @Schema(description = "Stock units")
    List<Map<String, Object>> stockUnits;

    public static ItemDTO toDTO(ItemSuggestResponse response) {
        List<Map<String, Object>> stockUnits = StringUtils.parseToList(response.getStockUnits());

        return ItemDTO.builder()
                .id(response.getId())
                .code(response.getCode())
                .name(response.getName())
                .unit(response.getUnit())
                .status(response.getStatus())
                .itemNameXML(response.getItemNameXML())
                .lotManaged(Boolean.TRUE.equals(response.getLotManaged()))
                .useManualLot(Boolean.TRUE.equals(response.getUseManualLot()))
                .serialRequired(Boolean.TRUE.equals(response.getSerialRequired()))
                .serialSupplierRequired(Boolean.TRUE.equals(response.getSerialSupplierRequired()))
                .expiryManaged(response.getExpiryManaged())
                .expiryCalculationMethod(response.getExpiryCalculationMethod())
                .expiryDays(response.getExpiryDays()).expiryPolicyVersion(response.getExpiryPolicyVersion())
                .stockUnits(stockUnits)
                .build();
    }

    // Co cac thong tin o trong danh muc Category: goodsGroupCode, itemType...
    public ItemDTO(Long id, String code, String sku, String name, String description, String unit, Long goodsTypeId,
                   Long goodsOriginId, Long goodsGroupId, String goodsGroupCode, Long goodsPropertyId, String itemType,
                   String pricingMethod, BigDecimal standardCost,
                   Integer leadTime, Long safetyStock, Boolean stock, Integer shelfLife,
                   Integer minOnHand, Integer maxOnHand, String accountId, String revenueAccount, String cogsAccount,
                   Long vendorId, String vendorItemCode, Long orgId,
                   Long companyId, Instant createDate, String createBy, Instant modifiedDate,
                   String updateBy, Long version, Integer status) {
        this.id = id;
        this.code = code;
        this.sku = sku;
        this.name = name;
        this.description = description;
        this.unit = unit;
        this.goodsTypeId = goodsTypeId;
        this.goodsOriginId = goodsOriginId;
        this.goodsGroupId = goodsGroupId;
        this.goodsGroupCode = goodsGroupCode;
        this.goodsPropertyId = goodsPropertyId;
        this.itemType = itemType;
        this.pricingMethod = pricingMethod;
        this.standardCost = standardCost;
        this.leadTime = leadTime;
        this.safetyStock = safetyStock;
        this.stock = stock;
        this.shelfLife = shelfLife;
        this.minOnHand = minOnHand;
        this.maxOnHand = maxOnHand;
        this.accountId = accountId;
        this.cogsAccount = cogsAccount;
        this.revenueAccount = revenueAccount;
        this.vendorId = vendorId;
        this.vendorItemCode = vendorItemCode;
        this.orgId = orgId;

        // Info Audit
        setAuditFields(companyId, createDate, createBy, modifiedDate, updateBy, version, status);
    }

    /**
     * Projection constructor including both independent lot flags.
     */
    public ItemDTO(Long id, String code, String sku, String name, String description, String unit, Long goodsTypeId,
                   Long goodsOriginId, Long goodsGroupId, String goodsGroupCode, Long goodsPropertyId, String itemType,
                   String pricingMethod, Boolean lotManaged, Boolean useManualLot, BigDecimal standardCost,
                   Integer leadTime, Long safetyStock, Boolean stock, Integer shelfLife,
                   Integer minOnHand, Integer maxOnHand, String accountId, String revenueAccount, String cogsAccount,
                   Long vendorId, String vendorItemCode, Long orgId,
                   Long companyId, Instant createDate, String createBy, Instant modifiedDate,
                   String updateBy, Long version, Integer status) {
        this(id, code, sku, name, description, unit, goodsTypeId, goodsOriginId, goodsGroupId, goodsGroupCode,
                goodsPropertyId, itemType, pricingMethod, standardCost, leadTime, safetyStock, stock, shelfLife,
                minOnHand, maxOnHand, accountId, revenueAccount, cogsAccount, vendorId, vendorItemCode, orgId,
                companyId, createDate, createBy, modifiedDate, updateBy, version, status);
        this.lotManaged = Boolean.TRUE.equals(lotManaged);
        this.useManualLot = Boolean.TRUE.equals(useManualLot);
    }

    /**
     * Projection constructor including lot and serial policies.
     */
    public ItemDTO(Long id, String code, String sku, String name, String description, String unit, Long goodsTypeId,
                   Long goodsOriginId, Long goodsGroupId, String goodsGroupCode, Long goodsPropertyId, String itemType,
                   String pricingMethod, Boolean lotManaged, Boolean useManualLot,
                   Boolean serialRequired, Boolean serialSupplierRequired,
                   BigDecimal standardCost, Integer leadTime, Long safetyStock, Boolean stock, Integer shelfLife,
                   Integer minOnHand, Integer maxOnHand, String accountId, String revenueAccount, String cogsAccount,
                   Long vendorId, String vendorItemCode, Long orgId,
                   Long companyId, Instant createDate, String createBy, Instant modifiedDate,
                   String updateBy, Long version, Integer status) {
        this(id, code, sku, name, description, unit, goodsTypeId, goodsOriginId, goodsGroupId, goodsGroupCode,
                goodsPropertyId, itemType, pricingMethod, lotManaged, useManualLot, standardCost, leadTime,
                safetyStock, stock, shelfLife, minOnHand, maxOnHand, accountId, revenueAccount, cogsAccount,
                vendorId, vendorItemCode, orgId, companyId, createDate, createBy, modifiedDate, updateBy,
                version, status);
        this.serialRequired = Boolean.TRUE.equals(serialRequired);
        this.serialSupplierRequired = Boolean.TRUE.equals(serialSupplierRequired);
    }

    // Co cac thong tin o trong danh muc Category: goodsGroupCode, itemType...
    // grossWeight, weightUnit, size, netWeight, oldMaterialNumber
    public ItemDTO(Long id, String code, String sku, String name, String description, String unit, Long goodsTypeId,
                   Long goodsOriginId, Long goodsGroupId, String goodsGroupCode, Long goodsPropertyId, String itemType,
                   String pricingMethod, BigDecimal standardCost, Integer leadTime, Long safetyStock, Boolean stock,
                   Integer shelfLife, Integer minOnHand, Integer maxOnHand, String accountId, String revenueAccount,
                   String cogsAccount, Double grossWeight, String weightUnit, String size, Double netWeight,
                   String oldMaterialNumber,
                   Long vendorId, String vendorItemCode, Long orgId,
                   Long companyId, Instant createDate, String createBy, Instant modifiedDate,
                   String updateBy, Long version, Integer status) {
        this.id = id;
        this.code = code;
        this.sku = sku;
        this.name = name;
        this.description = description;
        this.unit = unit;
        this.goodsTypeId = goodsTypeId;
        this.goodsOriginId = goodsOriginId;
        this.goodsGroupId = goodsGroupId;
        this.goodsGroupCode = goodsGroupCode;
        this.goodsPropertyId = goodsPropertyId;
        this.itemType = itemType;
        this.pricingMethod = pricingMethod;
        this.standardCost = standardCost;
        this.leadTime = leadTime;
        this.safetyStock = safetyStock;
        this.stock = stock;
        this.shelfLife = shelfLife;
        this.minOnHand = minOnHand;
        this.maxOnHand = maxOnHand;
        this.accountId = accountId;
        this.cogsAccount = cogsAccount;
        this.revenueAccount = revenueAccount;
        //
        this.grossWeight = grossWeight;
        this.weightUnit = weightUnit;
        this.size = size;
        this.netWeight = netWeight;
        this.oldMaterialNumber = oldMaterialNumber;
        this.vendorId = vendorId;
        this.vendorItemCode = vendorItemCode;
        this.orgId = orgId;

        // Info Audit
        setAuditFields(companyId, createDate, createBy, modifiedDate, updateBy, version, status);
    }

    /**
     * Extended projection constructor including both independent lot flags.
     */
    public ItemDTO(Long id, String code, String sku, String name, String description, String unit, Long goodsTypeId,
                   Long goodsOriginId, Long goodsGroupId, String goodsGroupCode, Long goodsPropertyId, String itemType,
                   String pricingMethod, Boolean lotManaged, Boolean useManualLot, BigDecimal standardCost,
                   Integer leadTime, Long safetyStock, Boolean stock, Integer shelfLife, Integer minOnHand,
                   Integer maxOnHand, String accountId, String revenueAccount, String cogsAccount,
                   Double grossWeight, String weightUnit, String size, Double netWeight, String oldMaterialNumber,
                   Long vendorId, String vendorItemCode, Long orgId,
                   Long companyId, Instant createDate, String createBy, Instant modifiedDate,
                   String updateBy, Long version, Integer status) {
        this(id, code, sku, name, description, unit, goodsTypeId, goodsOriginId, goodsGroupId, goodsGroupCode,
                goodsPropertyId, itemType, pricingMethod, standardCost, leadTime, safetyStock, stock, shelfLife,
                minOnHand, maxOnHand, accountId, revenueAccount, cogsAccount, grossWeight, weightUnit, size, netWeight,
                oldMaterialNumber, vendorId, vendorItemCode, orgId,
                companyId, createDate, createBy, modifiedDate, updateBy, version, status);
        this.lotManaged = Boolean.TRUE.equals(lotManaged);
        this.useManualLot = Boolean.TRUE.equals(useManualLot);
    }

    /**
     * Extended projection constructor including lot and serial policies.
     */
    public ItemDTO(Long id, String code, String sku, String name, String description, String unit, Long goodsTypeId,
                   Long goodsOriginId, Long goodsGroupId, String goodsGroupCode, Long goodsPropertyId, String itemType,
                   String pricingMethod, Boolean lotManaged, Boolean useManualLot,
                   Boolean serialRequired, Boolean serialSupplierRequired,
                   BigDecimal standardCost, Integer leadTime, Long safetyStock, Boolean stock, Integer shelfLife,
                   Integer minOnHand, Integer maxOnHand, String accountId, String revenueAccount, String cogsAccount,
                   Double grossWeight, String weightUnit, String size, Double netWeight, String oldMaterialNumber,
                   Long vendorId, String vendorItemCode, Long orgId,
                   Long companyId, Instant createDate, String createBy, Instant modifiedDate,
                   String updateBy, Long version, Integer status) {
        this(id, code, sku, name, description, unit, goodsTypeId, goodsOriginId, goodsGroupId, goodsGroupCode,
                goodsPropertyId, itemType, pricingMethod, lotManaged, useManualLot, standardCost, leadTime,
                safetyStock, stock, shelfLife, minOnHand, maxOnHand, accountId, revenueAccount, cogsAccount,
                grossWeight, weightUnit, size, netWeight, oldMaterialNumber, vendorId, vendorItemCode, orgId,
                companyId, createDate, createBy, modifiedDate, updateBy, version, status);
        this.serialRequired = Boolean.TRUE.equals(serialRequired);
        this.serialSupplierRequired = Boolean.TRUE.equals(serialSupplierRequired);
    }

    // 40-arg constructor: 38 gốc + tagType + tags (dùng cho JPQL projection getItemDTOByIds)
    public ItemDTO(Long id, String code, String sku, String name, String description, String unit, Long goodsTypeId,
                   Long goodsOriginId, Long goodsGroupId, String goodsGroupCode, Long goodsPropertyId, String itemType,
                   String pricingMethod, BigDecimal standardCost, Integer leadTime, Long safetyStock, Boolean stock,
                   Integer shelfLife, Integer minOnHand, Integer maxOnHand, String accountId, String revenueAccount,
                   String cogsAccount, Double grossWeight, String weightUnit, String size, Double netWeight,
                   String oldMaterialNumber,
                   Long vendorId, String vendorItemCode, Long orgId,
                   Long companyId, Instant createDate, String createBy, Instant modifiedDate,
                   String updateBy, Long version, Integer status,
                   String tagType, List<String> tags) {
        this(id, code, sku, name, description, unit, goodsTypeId, goodsOriginId, goodsGroupId, goodsGroupCode,
                goodsPropertyId, itemType, pricingMethod, standardCost, leadTime, safetyStock, stock, shelfLife,
                minOnHand, maxOnHand, accountId, revenueAccount, cogsAccount, grossWeight, weightUnit, size, netWeight,
                oldMaterialNumber, vendorId, vendorItemCode, orgId,
                companyId, createDate, createBy, modifiedDate, updateBy, version, status);
        this.tagType = tagType;
        this.tags = tags;
    }

    public ItemDTO(Long id, String code, String name, String goodsGroupCode) {
        this.id = id;
        this.code = code;
        this.name = name;
        this.goodsGroupCode = goodsGroupCode;
    }

    public ItemDTO(Long id, String code, String name, String goodsGroupCode, Integer status) {
        this(id, code, name, goodsGroupCode);
        this.status = status;
    }

    @Override
    public String getCouchId() {
        return id != null ? String.valueOf(id) : null;
    }

    public ItemDTO(Long id, String code, String sku, String name, String description, String unit, Long goodsTypeId,
                   Long goodsOriginId, Long goodsGroupId, String goodsGroupCode, Long goodsPropertyId, String itemType,
                   String pricingMethod, Boolean lotManaged, Boolean useManualLot,
                   Boolean serialRequired, Boolean serialSupplierRequired,
                   BigDecimal standardCost, Integer leadTime, Long safetyStock, Boolean stock, Integer shelfLife,
                   Integer minOnHand, Integer maxOnHand, String accountId, String revenueAccount, String cogsAccount,
                   Long vendorId, String vendorItemCode, Long orgId,
                   Long companyId, Instant createDate, String createBy, Instant modifiedDate,
                   String updateBy, Long version, Integer status,
                   Boolean expiryManaged, String expiryCalculationMethod, Integer expiryDays,
                   Long expiryPolicyVersion) {
        this(id, code, sku, name, description, unit, goodsTypeId, goodsOriginId, goodsGroupId, goodsGroupCode,
                goodsPropertyId, itemType, pricingMethod, lotManaged, useManualLot, serialRequired,
                serialSupplierRequired, standardCost, leadTime, safetyStock, stock, shelfLife, minOnHand, maxOnHand,
                accountId, revenueAccount, cogsAccount, vendorId, vendorItemCode, orgId, companyId, createDate,
                createBy, modifiedDate, updateBy, version, status);
        this.expiryManaged = expiryManaged;
        this.expiryCalculationMethod = expiryCalculationMethod;
        this.expiryDays = expiryDays;
        this.expiryPolicyVersion = expiryPolicyVersion;
    }

    public ItemDTO(Long id, String code, String sku, String name, String description, String unit, Long goodsTypeId,
                   Long goodsOriginId, Long goodsGroupId, String goodsGroupCode, Long goodsPropertyId, String itemType,
                   String pricingMethod, Boolean lotManaged, Boolean useManualLot,
                   Boolean serialRequired, Boolean serialSupplierRequired,
                   BigDecimal standardCost, Integer leadTime, Long safetyStock, Boolean stock, Integer shelfLife,
                   Integer minOnHand, Integer maxOnHand, String accountId, String revenueAccount, String cogsAccount,
                   Double grossWeight, String weightUnit, String size, Double netWeight, String oldMaterialNumber,
                   Long vendorId, String vendorItemCode, Long orgId,
                   Long companyId, Instant createDate, String createBy, Instant modifiedDate,
                   String updateBy, Long version, Integer status,
                   Boolean expiryManaged, String expiryCalculationMethod, Integer expiryDays,
                   Long expiryPolicyVersion) {
        this(id, code, sku, name, description, unit, goodsTypeId, goodsOriginId, goodsGroupId, goodsGroupCode,
                goodsPropertyId, itemType, pricingMethod, lotManaged, useManualLot, serialRequired,
                serialSupplierRequired, standardCost, leadTime,
                safetyStock, stock, shelfLife, minOnHand, maxOnHand, accountId, revenueAccount, cogsAccount,
                grossWeight, weightUnit, size, netWeight, oldMaterialNumber, vendorId, vendorItemCode, orgId, companyId,
                createDate, createBy, modifiedDate, updateBy, version, status);
        this.expiryManaged = expiryManaged;
        this.expiryCalculationMethod = expiryCalculationMethod;
        this.expiryDays = expiryDays;
        this.expiryPolicyVersion = expiryPolicyVersion;
    }
}
