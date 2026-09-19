package com.xdp.inv.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.xdp.inv.dto.md.ItemSyncRequest;
import com.xdp.inv.dto.request.ItemRequest;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.models.CouchDbEntity;
import com.xdp.lib.models.PersistableEntity;
import com.xdp.lib.utils.Constants;
import com.xdp.lib.utils.SnowflakeId;
import com.xdp.scm_inv.sdk.dto.ItemDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.dto.ItemExchangeDTO;
import io.hypersistence.utils.hibernate.type.array.ListArrayType;
import jakarta.persistence.*;
import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;
import org.hibernate.annotations.Type;

import java.math.BigDecimal;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

@Entity
@Data
@SuperBuilder
@AllArgsConstructor
@NoArgsConstructor
@EqualsAndHashCode(callSuper = false)
@Table(indexes = {
        @Index(name = "item_code_idx", columnList = "companyId, code", unique = true),
        @Index(name = "item_category_idx", columnList = "companyId, goodsTypeId,goodsGroupId"),
        @Index(name = "item_status_idx", columnList = "companyId, status"),
        @Index(name = "item_goods_type_idx", columnList = "companyId, goodsTypeId"),
        @Index(name = "item_goods_group_idx", columnList = "companyId, goodsGroupId"),
        @Index(name = "item_goods_group_id_idx", columnList = "goodsGroupId"),
        @Index(name = "item_goods_origin_idx", columnList = "companyId, goodsOriginId"),
        @Index(name = "item_goods_property_idx", columnList = "companyId, goodsPropertyId"),
        @Index(name = "item_pricing_method_idx", columnList = "companyId, pricingMethod"),
        @Index(name = "item_unit_idx", columnList = "companyId, unit"),
        @Index(name = "item_account_idx", columnList = "companyId, accountId"),
        @Index(name = "item_name_idx", columnList = "companyId, name"),
        @Index(name = "item_code_xml_idx", columnList = "companyId, itemCodeXML"),
})
@JsonIgnoreProperties(ignoreUnknown = true)
@FieldDefaults(level = AccessLevel.PRIVATE)
public class Item extends PersistableEntity<Long> implements CouchDbEntity {

    private static final Set<String> MD_UPDATABLE_FIELDS =
            Set.of(
                    "name",
                    "description",
                    "status",
                    "stock",
                    "goodsTypeId",
                    "goodsGroupId",
                    "lotManaged",
                    "useManualLot",
                    "serialRequired",
                    "supplierSerialRequired",
                    "systemSerial",
                    "pricingMethod",
                    "standardCost",
                    "unit",
                    "netWeight",
                    "tagType",
                    "tags",
                    "vendorItemCode",
                    "orgId"
            );

    @Id
    // @IdSnowflake
    Long id;

    String code;
    String sku;
    String name;

    @Column(columnDefinition = "TEXT")
    String description;

    // Base unit
    String unit;

    // Loai hang hoa
    Long goodsTypeId;

    // Xuat xu hang hoa
    Long goodsOriginId;

    // Nhom hang hoa
    Long goodsGroupId;

    // Thuoc tinh hang hoa
    Long goodsPropertyId;

    // Phuong thuc tinh gia
    String pricingMethod;

    @Column(name = "lot_managed", nullable = false)
    @Builder.Default
    Boolean lotManaged = false;

    /**
     * Cách cấp mã lô cho nghiệp vụ nhập kho.
     * false giữ nguyên cơ chế tự sinh; true bắt buộc chọn mã trong danh mục lô.
     * Trường này độc lập với lotManaged đang được luồng điều chuyển sử dụng.
     */
    @Column(name = "use_manual_lot", nullable = false)
    @Builder.Default
    Boolean useManualLot = false;

    // So ngay mua toi thieu cua Hang hoa (Don vi tinh theo Ngay)
    Integer leadTime;

    // Ton kho an toan
    Long safetyStock;

    // So ngay hang ton kho
    Integer shelfLife;

    // Muc ton kho nho nhat
    Integer minOnHand;

    // Muc ton kho lon nhat
    Integer maxOnHand;

    // Tai khoan hoach toan
    String accountId;

    @Column(precision = 38, scale = 6)
    BigDecimal lastCost;

    @Column(precision = 38, scale = 6)
    BigDecimal standardCost;

    // Hang hoa luu kho (Mac dinh la False)
    Boolean stock;

    // Trong luong vat tu
    Double grossWeight;

    // Don vi tinh trong luong
    String weightUnit;

    // Quy cach dong kien
    String size;

    // Khối lượng tịnh (kg)
    Double netWeight;

    // Ma vat tu
    String oldMaterialNumber;

    Long vendorId;

    String vendorItemCode;

    @Column(name = "item_code_xml")
    String itemCodeXML;

    @Column(name = "item_name_xml")
    String itemNameXML;

    Long orgId;

    @Column(
            name = "supplier_serial_required",
            nullable = false
    )
    @Builder.Default
    private Boolean supplierSerialRequired = false;

    // Hình thức hàng hoá — code của Category type=form (map sang MDM tagType)
    @Column(name = "tag_type")
    String tagType;

    // Tags nội bộ/khách hàng — value code từ Category type=form (map sang MDM tags text[])
    // SQL:2003 "text ARRAY" — cả Postgres (prod) và H2 PostgreSQL mode (test) đều parse OK
    @Type(ListArrayType.class)
    @Convert(disableConversion = true)
    @Column(name = "tags", columnDefinition = "text ARRAY")
    List<String> tags;

    @Column(
            name = "serial_required",
            nullable = false
    )
    @Builder.Default
    Boolean serialRequired = false;

    @Column(
            name = "system_serial"
    )
    @Builder.Default
    Boolean systemSerial = true;

    /*@Convert(converter = HashMapConverter.class)
    @Column(columnDefinition = "jsonb")
    Map<String, Object> attributes;*/

    @PostPersist
    void markPersisted() {
        markNotNew();
    }

    public static Item of(RequestContext context, ItemSyncRequest request) {
        return Item.builder()
                .id(request.getId())
                .companyId(context.getCompanyId()).name(request.getName()).description(request.getDescription())
                .stock(request.getStock())
                .pricingMethod(ApplicationConstants.PricingMethod.canonicalValue(request.getPricingMethod()))
                .lotManaged(Boolean.TRUE.equals(request.getLotManaged()))
                .useManualLot(Boolean.TRUE.equals(request.getUseManualLot()))
                .standardCost(request.getStandardCost())
                .unit(request.getUnit()).code(request.getCode()).sku(request.getSku())
                .goodsTypeId(request.getGoodsTypeId()).goodsGroupId(request.getGoodsGroupId())
                .netWeight(request.getNetWeight())
                .vendorItemCode(request.getVendorItemCode())
                .orgId(request.getOrgId())
                .tagType(request.getTagType())
                .tags(request.getTags())
                .serialRequired(request.getSerialRequired())
                .supplierSerialRequired(resolveSupplierSerial(
                        request.getSupplierSerialRequired(), request.getSystemSerial()))
                .systemSerial(!resolveSupplierSerial(
                        request.getSupplierSerialRequired(), request.getSystemSerial()))
                .createBy(request.getCreateBy()).updateBy(request.getUpdateBy()).status(request.getStatus())
                .isNew(true)
                .build();
    }

    public static Item of(RequestContext context, ItemRequest dto) {
        return Item.builder()
                .id(SnowflakeId.getInstance().nextId())
                .code(dto.getCode())
                .sku(dto.getCode())
                .name(dto.getName())
                .accountId(dto.getAccountId())
                .description(dto.getDescription())
                .unit(dto.getUnit())
                .sku(dto.getSku())
                .stock(dto.getStock())
                .standardCost(dto.getStandardCost())
                .leadTime(dto.getLeadTime())
                .safetyStock(dto.getSafetyStock())
                .shelfLife(dto.getShelfLife())
                .maxOnHand(dto.getMaxOnHand())
                .minOnHand(dto.getMinOnHand())
                .goodsTypeId(dto.getGoodsTypeId())
                .goodsGroupId(dto.getGoodsGroupId())
                .goodsPropertyId(dto.getGoodsPropertyId())
                .goodsOriginId(dto.getGoodsOriginId())
                .pricingMethod(ApplicationConstants.PricingMethod.canonicalValue(dto.getPricingMethod()))
                .lotManaged(Boolean.TRUE.equals(dto.getLotManaged()))
                .useManualLot(Boolean.TRUE.equals(dto.getUseManualLot()))
                //
                .grossWeight(dto.getGrossWeight())
                .weightUnit(dto.getWeightUnit())
                .size(dto.getSize())
                .netWeight(dto.getNetWeight())
                .oldMaterialNumber(dto.getOldMaterialNumber())
                .vendorId(dto.getVendorId())
                .vendorItemCode(dto.getVendorItemCode())
                .itemCodeXML(dto.getItemCodeXML())
                .itemNameXML(dto.getItemNameXML())
                .orgId(dto.getOrgId())
                .supplierSerialRequired(resolveSupplierSerial(
                        dto.getSupplierSerialRequired(), dto.getSystemSerial()))
                .tagType(dto.getTagType())
                .tags(dto.getTags())
                .serialRequired(dto.getSerialRequired())
                .systemSerial(!resolveSupplierSerial(
                        dto.getSupplierSerialRequired(), dto.getSystemSerial()))
                // Info Audit
                .companyId(context.getCompanyId())
                .createBy(context.getRequester())
                .updateBy(context.getRequester())
                .createDate(context.getRequestTime())
                .modifiedDate(context.getRequestTime())
                .status(Constants.ENTITY_ACTIVE)
                .isNew(true)
                .build();
    }

    public void updateFrom(RequestContext context, ItemSyncRequest request) {
        this.setName(request.getName());
        this.setDescription(request.getDescription());
        this.setStock(request.getStock());
        this.setGoodsGroupId(request.getGoodsGroupId());
        this.setGoodsTypeId(request.getGoodsTypeId());
        this.setStatus(request.getStatus());
        this.setUnit(request.getUnit());
        this.setVendorItemCode(request.getVendorItemCode());
        this.setOrgId(request.getOrgId());
        this.setUpdateBy(request.getUpdateBy());
        this.setModifiedDate(request.getModifiedDate());
        // khong update code,sku
        //this.setCode(request.getCode());
        //this.setSku(request.getSku());
    }

    public boolean updateFrom(
            RequestContext context,
            ItemSyncRequest request,
            Set<String> providedFields
    ) {
        Set<String> mdFields = new HashSet<>(providedFields);
        mdFields.retainAll(MD_UPDATABLE_FIELDS);

        String nextName = mdFields.contains("name") ? request.getName() : name;
        String nextDescription = mdFields.contains("description")
                ? request.getDescription() : description;
        Integer nextStatus = mdFields.contains("status") ? request.getStatus() : getStatus();
        Boolean nextStock = mdFields.contains("stock") ? request.getStock() : stock;
        Long nextGoodsTypeId = mdFields.contains("goodsTypeId")
                ? request.getGoodsTypeId() : goodsTypeId;
        Long nextGoodsGroupId = mdFields.contains("goodsGroupId")
                ? request.getGoodsGroupId() : goodsGroupId;
        String nextPricingMethod = mdFields.contains("pricingMethod")
                ? request.getPricingMethod() : pricingMethod;
        Boolean nextLotManaged = mdFields.contains("lotManaged")
                ? Boolean.TRUE.equals(request.getLotManaged()) : lotManaged;
        Boolean nextUseManualLot = mdFields.contains("useManualLot")
                ? Boolean.TRUE.equals(request.getUseManualLot()) : useManualLot;
        Boolean nextSerialRequired = mdFields.contains("serialRequired")
                ? Boolean.TRUE.equals(request.getSerialRequired()) : getSerialRequired();
        boolean serialSourceProvided = mdFields.contains("supplierSerialRequired")
                || mdFields.contains("systemSerial");
        Boolean nextSupplierSerialRequired = serialSourceProvided
                ? resolveSupplierSerial(
                        mdFields.contains("supplierSerialRequired")
                                ? request.getSupplierSerialRequired() : null,
                        mdFields.contains("systemSerial") ? request.getSystemSerial() : null)
                : getSupplierSerialRequired();
        Boolean nextSystemSerial = serialSourceProvided
                ? !Boolean.TRUE.equals(nextSupplierSerialRequired)
                : systemSerial;
        BigDecimal nextStandardCost = mdFields.contains("standardCost")
                ? request.getStandardCost() : standardCost;
        String nextUnit = mdFields.contains("unit") ? request.getUnit() : unit;
        Double nextNetWeight = mdFields.contains("netWeight") ? request.getNetWeight() : netWeight;
        String nextTagType = mdFields.contains("tagType") ? request.getTagType() : tagType;
        List<String> nextTags = mdFields.contains("tags") ? request.getTags() : tags;
        String nextVendorItemCode = mdFields.contains("vendorItemCode") ? request.getVendorItemCode() : vendorItemCode;
        Long nextOrgId = mdFields.contains("orgId") ? request.getOrgId() : orgId;

        if (Objects.equals(name, nextName)
                && Objects.equals(description, nextDescription)
                && Objects.equals(getStatus(), nextStatus)
                && Objects.equals(stock, nextStock)
                && Objects.equals(goodsTypeId, nextGoodsTypeId)
                && Objects.equals(goodsGroupId, nextGoodsGroupId)
                && Objects.equals(pricingMethod, nextPricingMethod)
                && Objects.equals(lotManaged, nextLotManaged)
                && Objects.equals(useManualLot, nextUseManualLot)
                && Objects.equals(getSerialRequired(), nextSerialRequired)
                && Objects.equals(getSupplierSerialRequired(), nextSupplierSerialRequired)
                && Objects.equals(getSystemSerial(), nextSystemSerial)
                && Objects.equals(standardCost, nextStandardCost)
                && Objects.equals(unit, nextUnit)
                && Objects.equals(netWeight, nextNetWeight)
                && Objects.equals(tagType, nextTagType)
                && Objects.equals(tags, nextTags)
                && Objects.equals(vendorItemCode, nextVendorItemCode)
                && Objects.equals(orgId, nextOrgId)) {
            return false;
        }

        this.setName(nextName);
        this.setDescription(nextDescription);
        this.setStatus(nextStatus);
        this.setStock(nextStock);
        this.setGoodsTypeId(nextGoodsTypeId);
        this.setGoodsGroupId(nextGoodsGroupId);
        this.setPricingMethod(nextPricingMethod);
        this.setLotManaged(nextLotManaged);
        this.setUseManualLot(nextUseManualLot);
        this.setSerialRequired(nextSerialRequired);
        this.setSupplierSerialRequired(nextSupplierSerialRequired);
        this.setSystemSerial(nextSystemSerial);
        this.setStandardCost(nextStandardCost);
        this.setUnit(nextUnit);
        this.setNetWeight(nextNetWeight);
        this.setTagType(nextTagType);
        this.setTags(nextTags);
        this.setVendorItemCode(nextVendorItemCode);
        this.setOrgId(nextOrgId);
        this.setUpdateBy(context.getRequester());
        this.setModifiedDate(context.getRequestTime());
        return true;
    }

    public void update(RequestContext context, ItemRequest request) {
        // this.setCode(request.getCode());
        this.setName(request.getName());
        this.setDescription(request.getDescription());
        this.setUnit(request.getUnit());
        this.setSku(request.getSku());
        this.setShelfLife(request.getShelfLife());
        this.setMinOnHand(request.getMinOnHand());
        this.setMaxOnHand(request.getMaxOnHand());
        this.setSku(request.getCode());
        this.setStock(request.getStock());
        this.setAccountId(request.getAccountId());
        this.setGoodsOriginId(request.getGoodsOriginId());
        this.setGoodsTypeId(request.getGoodsTypeId());
        this.setGoodsGroupId(request.getGoodsGroupId());
        this.setGoodsPropertyId(request.getGoodsPropertyId());
        this.setStandardCost(request.getStandardCost());
        this.setSafetyStock(request.getSafetyStock());
        this.setLeadTime(request.getLeadTime());
        this.setPricingMethod(request.getPricingMethod());
        this.setLotManaged(Boolean.TRUE.equals(request.getLotManaged()));
        this.setUseManualLot(Boolean.TRUE.equals(request.getUseManualLot()));
        //
        this.setGrossWeight(request.getGrossWeight());
        this.setWeightUnit(request.getWeightUnit());
        this.setSize(request.getSize());
        this.setNetWeight(request.getNetWeight());
        this.setOldMaterialNumber(request.getOldMaterialNumber());
        this.setVendorId(request.getVendorId());
        this.setVendorItemCode(request.getVendorItemCode());
        this.setItemCodeXML(request.getItemCodeXML());
        this.setItemNameXML(request.getItemNameXML());
        this.setOrgId(request.getOrgId());
        boolean supplierSerial = resolveSupplierSerial(
                request.getSupplierSerialRequired(), request.getSystemSerial());
        this.setSupplierSerialRequired(supplierSerial);
        this.setTagType(request.getTagType());
        this.setTags(request.getTags());
        this.setSerialRequired(request.getSerialRequired());
        this.setSystemSerial(!supplierSerial);
        // Info Audit
        this.setUpdateBy(context.getRequester());
        this.setModifiedDate(context.getRequestTime());
        this.setStatus(request.getStatus() == null ? Constants.ENTITY_INACTIVE : request.getStatus());
    }

    public void changeStatus(RequestContext context, Integer status) {
        this.setStatus(status);
        this.setModifiedDate(context.getRequestTime());
        this.setUpdateBy(context.getRequester());
    }

    public String getCode() {
        if (this.code != null) {
            return this.code.trim().toUpperCase();
        }
        return null;
    }

    public ItemDTO toItemDto() {
        return ItemDTO.builder()
                .id(getId())
                .code(getCode())
                .sku(getSku())
                .name(getName())
                .description(getDescription())
                .unit(getUnit())
                .goodsTypeId(getGoodsTypeId())
                .goodsOriginId(getGoodsOriginId())
                .goodsGroupId(getGoodsGroupId())
                .goodsPropertyId(getGoodsPropertyId())
                .pricingMethod(getPricingMethod())
                .lotManaged(getLotManaged())
                .useManualLot(getUseManualLot())
                .standardCost(getStandardCost())
                .leadTime(getLeadTime())
                .safetyStock(getSafetyStock())
                .shelfLife(getShelfLife())
                .stock(getStock())
                .minOnHand(getMinOnHand())
                .maxOnHand(getMaxOnHand())
                .accountId(getAccountId())
                //
                .grossWeight(getGrossWeight())
                .weightUnit(getWeightUnit())
                .size(getSize())
                .netWeight(getNetWeight())
                .oldMaterialNumber(getOldMaterialNumber())
                .vendorId(getVendorId())
                .vendorItemCode(getVendorItemCode())
                .itemCodeXML(getItemCodeXML())
                .itemNameXML(getItemNameXML())
                .orgId(getOrgId())
                .supplierSerialRequired(getSupplierSerialRequired())
                .tagType(getTagType())
                .tags(getTags())
                .serialRequired(getSerialRequired())
                .systemSerial(getSystemSerial())
                // Info Audit
                .companyId(getCompanyId())
                .version(getVersion())
                .createDate(getCreateDate())
                .createBy(getCreateBy())
                .modifiedDate(getModifiedDate())
                .updateBy(getUpdateBy())
                .status(getStatus())
                .build();
    }

    public ItemDTO toItemDto(List<ItemExchange> exchanges) {
        List<ItemExchangeDTO> itemExchangeDTOs = exchanges.stream().map(ItemExchange::toItemExchangeDTO).toList();
        return fromExchangeDTO(itemExchangeDTOs);
    }

    public ItemDTO fromExchangeDTO(List<ItemExchangeDTO> itemExchangeDTOs) {
        ItemDTO itemDto = toItemDto();
        itemDto.setExchanges(itemExchangeDTOs);
        return itemDto;
    }

    @Override
    public String getCouchId() {
        return id != null ? String.valueOf(id) : null;
    }

    public Boolean getSupplierSerialRequired() {
        return this.supplierSerialRequired != null ? supplierSerialRequired : false;
    }

    public Boolean getSerialRequired() {
        return this.serialRequired != null ? serialRequired : false;
    }

    private static boolean resolveSupplierSerial(Boolean supplierRequired, Boolean systemSerial) {
        if (supplierRequired != null) {
            return Boolean.TRUE.equals(supplierRequired);
        }
        return Boolean.FALSE.equals(systemSerial);
    }

}
