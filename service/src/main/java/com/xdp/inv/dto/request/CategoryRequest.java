package com.xdp.inv.dto.request;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.xdp.inv.utils.ApplicationConstants;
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
public class CategoryRequest {
    private Long id;
    private Long parentId;
    private String name;
    private String code;
    private String type;
    private Map<String, Object> locale;
    private Map<String,Object> props;
    private String description;
    @Builder.Default
    private Integer status = ApplicationConstants.ENTITY_ACTIVE;

}