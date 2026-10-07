package com.xdp.scm_inv.sdk.dto.pos;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class PosBomSharedDTO {
    private Long id;
    private String bomCode;
    private String bomName;
    private String itemCode;
    private String itemName;
    private String description;
    private Long parentBomId;
    private Long itemId;
    private String itemType;
    private Long itemTypeId;
    private Long bomTypeId;
    private String bomTypeCode;
    private Long siteId;
    private Long orgId;
    private Long unitId;
    private Long companyId;
    private Integer status;

    private List<PosBomMaterialSharedDTO> materials;
}