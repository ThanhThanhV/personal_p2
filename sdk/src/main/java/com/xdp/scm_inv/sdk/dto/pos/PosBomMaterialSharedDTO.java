package com.xdp.scm_inv.sdk.dto.pos;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class PosBomMaterialSharedDTO {
    private Long id;
    private Long bomId;
    private Long materialId;
    private String materialCode;
    private String materialName;
    private BigDecimal quantity;
    private BigDecimal lossRate;
    private BigDecimal scrapRate;
    private String note;
    private Long refBomId;
    private Long unitId;
    private String type;
}