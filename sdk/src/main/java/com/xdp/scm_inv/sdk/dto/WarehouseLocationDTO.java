package com.xdp.scm_inv.sdk.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import com.xdp.scm_inv.sdk.cache.CacheId;
import com.xdp.scm_inv.sdk.cache.CacheIndex;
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
public class WarehouseLocationDTO extends XDPBaseDTO implements CacheId<Long> {

    @Deprecated
    @Schema(description = "ID Kho cha / Kho tổng")
    Long warehouseId;

    @Schema(description = "Mã Kho cha / Kho tổng")
    String warehouseCode;

    @Builder.Default
    @Schema(description = "ID cấp cha (Vị trí cha)")
    Long parentId = 0L;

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

    public WarehouseLocationDTO(Long id, String code, String name, String type, String warehouseCode, Long parentId, Integer status) {
        this.id = id;
        this.code = code;
        this.name = name;
        this.type = type;
        this.warehouseId = null;
        this.warehouseCode = warehouseCode;
        this.parentId = parentId;
        this.status = status;
    }

    public WarehouseLocationDTO(Long id, String code, String name, String type, String warehouseCode, Long parentId,
                                String pathCode, String pathName, Integer level, String description,
                                Long companyId, Instant createDate, String createBy, Instant modifiedDate,
                                String updateBy, Long version, Integer status) {
        this.id = id;
        this.code = code;
        this.name = name;
        this.type = type;
        this.warehouseId = null;
        this.warehouseCode = warehouseCode;
        this.parentId = parentId;
        this.pathCode = pathCode;
        this.pathName = pathName;
        this.level = level;
        this.description = description;
        setAuditFields(companyId, createDate, createBy, modifiedDate, updateBy, version, status);
    }
}
