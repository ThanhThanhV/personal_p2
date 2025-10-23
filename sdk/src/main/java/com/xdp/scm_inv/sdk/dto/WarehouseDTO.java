package com.xdp.scm_inv.sdk.dto;

import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;

import java.util.Map;

@Setter
@Getter
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
// Danh muc Kho
public class WarehouseDTO extends XDPBaseDTO {

    @Builder.Default
    Long parentId = 0L;

    Long siteId;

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

}