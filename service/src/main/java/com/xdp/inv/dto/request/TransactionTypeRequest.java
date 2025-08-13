package com.xdp.inv.dto.request;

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
public class TransactionTypeRequest {
    private Long id;
    private String code;
    private String name;
    private String description;
    private String module;
    private Integer direction;
    @Builder.Default
    private Boolean isSystem = false;
    @Builder.Default
    private Integer status = ApplicationConstants.ENTITY_ACTIVE;
}