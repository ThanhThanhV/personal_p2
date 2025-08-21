package com.xdp.inv.dto.response;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Response DTO cho Warehouse
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class WarehouseResponse {
    
    private Long id;
    private String code;
    private String name;
    private Long siteId;
    private String type;
    private Integer status;
}
