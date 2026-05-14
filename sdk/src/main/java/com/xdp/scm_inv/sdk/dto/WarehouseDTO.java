package com.xdp.scm_inv.sdk.dto;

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
    Long parentId = 0L;

    Long siteId;

    @CacheIndex(name = "code", priority = 10)
    String code;

    // Loai: warehouse/zone/rack
    String type;

    String parentCode;

    String parentName;

    String name;

    String pathCode;

    String pathName;

    // import,export,import_export
    String policy;

    String capacityCode;

    String capacity;

    // Hierarchy fields
    Integer level;

    Boolean isLeaf;

    // Dimension fields
    Double length;
    Double width;
    Double height;
    String dimensionUnit;

    // Capacity fields
    Double maxWeight;
    String weightUnit;
    Double maxVolume;
    String volumeUnit;
    Integer maxItems;

    // Location information
    Map<String, Object> location;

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