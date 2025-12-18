package com.xdp.inv.dto.request;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.Map;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class WarehouseRequest {
    private Long id;
    private String code;
    private String name;
    private Long siteId;
    private String description;
    private String type;
    @Builder.Default
    private Long parentId=0L;
    
    // Dimension fields
    private Double length;
    private Double width;
    private Double height;
    private String dimensionUnit;
    
    // Capacity fields
    private Double maxWeight;
    private String weightUnit;
    private Double maxVolume;
    private String volumeUnit;
    private Integer maxItems;
    
    // Location information
    private Map<String, Object> location;
    
    @Builder.Default
    private Integer status = ApplicationConstants.ENTITY_ACTIVE;
}