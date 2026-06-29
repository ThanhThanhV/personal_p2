package com.xdp.inv.dto.response;

import lombok.*;
import lombok.experimental.FieldDefaults;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
public class WarehouseFlatNode {

    Long id;

    String code;

    String name;

    String type;

    String parentCode;

    String siteCode;

    String siteName;

    String maxLocationType;

    Integer status;

}
