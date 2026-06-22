package com.xdp.scm_inv.sdk.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import com.xdp.scm_inv.sdk.cache.CacheId;
import com.xdp.scm_inv.sdk.cache.CacheIndex;
import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;

import java.time.Instant;
import java.util.Map;

@Setter
@Getter
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
// Danh muc Kho
public class WarehouseDTO extends XDPBaseDTO implements CacheId<Long> {

    @Builder.Default
    @Schema(description = "ID cấp cha")
    Long parentId = 0L;

    @Schema(description = "ID nhà máy / chi nhánh")
    Long siteId;

    @CacheIndex(name = "code", priority = 10)
    @Schema(description = "Mã đối tượng / Mã giao dịch")
    String code;

    // Loai: warehouse/zone/rack
    @Schema(description = "Phân loại (IN/OUT/TRANSFER...)")
    String type;

    @Schema(description = "Mã cấp cha")
    String parentCode;

    @Schema(description = "Parent tên")
    String parentName;

    @Schema(description = "Tên đối tượng")
    String name;

    @Schema(description = "Path mã")
    String pathCode;

    @Schema(description = "Path tên")
    String pathName;

    // import,export,import_export
    @Schema(description = "Policy")
    String policy;

    @Schema(description = "Capacity mã")
    String capacityCode;

    @Schema(description = "Capacity")
    String capacity;

    // Hierarchy fields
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

    // Location information
    @Schema(description = "Location")
    Map<String, Object> location;

    @Schema(description = "Mô tả / Ghi chú")
    String description;

    public WarehouseDTO(Long id, String code, String name, String type, Long siteId, Long parentId, Integer status) {
        this.id = id;
        this.code = code;
        this.name = name;
        this.type = type;
        this.siteId = siteId;
        this.parentId = parentId;
        this.status = status;
    }

    public WarehouseDTO(Long id, String code, String name, String type, Long siteId, Long parentId,
                        String pathCode, String pathName, Integer level, String description,
                        Long companyId, Instant createDate, String createBy, Instant modifiedDate,
                        String updateBy, Long version, Integer status) {
        this.id = id;
        this.code = code;
        this.name = name;
        this.type = type;
        this.siteId = siteId;
        this.parentId = parentId;
        this.pathCode = pathCode;
        this.pathName = pathName;
        this.level = level;
        this.description = description;
        setAuditFields(companyId, createDate, createBy, modifiedDate, updateBy, version, status);
    }

}