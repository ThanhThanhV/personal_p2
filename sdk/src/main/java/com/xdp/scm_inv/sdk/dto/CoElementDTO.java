package com.xdp.scm_inv.sdk.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.Date;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class CoElementDTO {
    private Long id;
    private Long companyId;
    private String createBy;
    private String updateBy;
    private Date createDate;
    private Date modifiedDate;
    private Integer status;

    private Long invAccountId;
    private Long segmentId;
    private Long segmentValueId;

    private String action;
}
