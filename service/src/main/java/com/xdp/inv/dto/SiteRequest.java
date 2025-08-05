package com.xdp.inv.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.xdp.inv.utils.ApplicationConstants;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class SiteRequest {
    private Long id;
    private String code;
    private String name;
    private String address;
    private String phone;
    private String email;
    private String description;
    @Builder.Default
    private Integer status = ApplicationConstants.ENTITY_ACTIVE;
}