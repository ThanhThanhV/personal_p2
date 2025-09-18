package com.xdp.inv.dto.response;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Response DTO cho Item
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class BasicItemResponse {
    
    private Long id;
    private String code;
    private String name;
    private String description;
    private String unit;
    private Integer status;
}
