package com.xdp.inv.dto.response;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Response DTO cho Site
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SiteResponse {
    
    private Long id;
    private String code;
    private String name;
    private String address;
    private String description;
    private Integer status;
}
