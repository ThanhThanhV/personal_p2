package com.xdp.scm_inv.sdk.dto;

import com.xdp.scm_inv.sdk.cache.CacheId;
import com.xdp.scm_inv.sdk.cache.CacheIndex;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;

import java.time.Instant;

@Setter
@Getter
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
@Deprecated(forRemoval = true)
public class WarehouseLocationDTO extends XDPBaseDTO implements CacheId<Long> {

    @Schema(description = "ID kho dùng nội bộ")
    Long warehouseId;

    @Schema(description = "Mã Kho cha / Kho tổng")
    String warehouseCode;

    @Schema(description = "Tên Kho cha / Kho tổng")
    String warehouseName;

    @Schema(description = "ID nhà máy / chi nhánh dùng nội bộ")
    Long siteId;

    @Schema(description = "Mã nhà máy / chi nhánh")
    String siteCode;

    @Schema(description = "Tên nhà máy / chi nhánh")
    String siteName;

    @Schema(description = "Tên vị trí")
    String name;

    @Override
    @CacheIndex(name = "code", priority = 10)
    @Schema(description = "Mã vị trí")
    public String getCode() {
        return super.getCode();
    }

    @Schema(description = "Loại vị trí (ZONE, RACK, ROW, BIN, etc.)")
    String type;

    @Schema(description = "ID cấp cha dùng nội bộ")
    Long parentId;

    @Schema(description = "Mã cấp cha")
    String parentCode;

    @Schema(description = "Tên cấp cha")
    String parentName;

    @Schema(description = "Path mã")
    String pathCode;

    @Schema(description = "Path tên")
    String pathName;

    @Schema(description = "Policy")
    String policy;

    @Schema(description = "Capacity mã")
    String capacityCode;

    @Schema(description = "Capacity")
    String capacity;

    @Schema(description = "Cấp độ phân cấp")
    Integer level;

    @Schema(description = "Is leaf")
    Boolean isLeaf;

    // Dimension fields
    @Schema(description = "Length")
    Double length;
    @Schema(description = "Width")
    Double width;
    @Schema(description = "Height")
    Double height;
    @Schema(description = "Dimension unit")
    String dimensionUnit;

    // Capacity fields
    @Schema(description = "Max weight")
    Double maxWeight;
    @Schema(description = "Weight unit")
    String weightUnit;
    @Schema(description = "Max volume")
    Double maxVolume;
    @Schema(description = "Volume unit")
    String volumeUnit;
    @Schema(description = "Max items")
    Integer maxItems;

    @Schema(description = "Mô tả / Ghi chú")
    String description;

    public WarehouseLocationDTO(
            Long id,
            String code,
            String name,
            String type,
            Long warehouseId,
            String warehouseCode,
            Long siteId,
            Long parentId,
            String parentCode,
            Integer status
    ) {
        this.id = id;
        this.code = code;
        this.name = name;
        this.type = type;
        this.warehouseId = warehouseId;
        this.warehouseCode = warehouseCode;
        this.siteId = siteId;
        this.parentId = parentId;
        this.parentCode = parentCode;
        this.status = status;
    }

    public WarehouseLocationDTO(Long id, String code, String name, String type,
                                Long warehouseId, String warehouseCode,
                                Long siteId, String siteCode,
                                Long parentId, String parentCode,
                                String pathCode, String pathName, Integer level,
                                Boolean isLeaf, String description,
                                Long companyId, Instant createDate, String createBy, Instant modifiedDate,
                                String updateBy, Long version, Integer status) {
        this.id = id;
        this.code = code;
        this.name = name;
        this.type = type;
        this.warehouseId = warehouseId;
        this.warehouseCode = warehouseCode;
        this.siteId = siteId;
        this.siteCode = siteCode;
        this.parentId = parentId;
        this.parentCode = parentCode;
        this.pathCode = pathCode;
        this.pathName = pathName;
        this.level = level;
        this.isLeaf = isLeaf;
        this.description = description;
        // Info Audit
        setAuditFields(companyId, createDate, createBy, modifiedDate, updateBy, version, status);
    }
}
