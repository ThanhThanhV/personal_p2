package com.xdp.scm_inv.sdk.dto;

import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;

@Setter
@Getter
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
// Danh muc Kho
public class WarehouseDTO extends XDPBaseDTO {

    Long parentId;

    Long siteId;

    String code;

    // warehouse/zone/rack
    String type;

    String parentCode;

    String parentName;

    String name;

    // import,export,import_export
    String policy;

    String capacityCode;

    String capacity;

    // Hierarchy fields
    Integer level;

    Boolean isLeaf;

    String description;

}