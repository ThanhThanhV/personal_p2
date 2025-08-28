package com.xdp.inv.dto.response;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.Date;
import java.util.Map;
import java.util.Set;

import com.xdp.inv.model.InvAudit;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class InvAuditInvolveResponse {
    private Long id;
    private String code;
    private String name;
    //kỳ kiểm kê
    private String period;
    //ngày kiểm kê
    private Date fromDate;
    private Date toDate;
    private String description;
    private Integer status;
    private String createBy;
    private Date createDate;
    private String updateBy;
    private Date modifiedDate;

    private Map<String,Set<String >> involves;

    public static InvAuditInvolveResponse of(InvAudit inv, Map<String,Set<String>> involves) {
        return InvAuditInvolveResponse.builder()
                .id(inv.getId())
                .code(inv.getCode())
                .name(inv.getName())
                .period(inv.getPeriod())
                .fromDate(inv.getFromDate())
                .toDate(inv.getToDate())
                .description(inv.getDescription())
                .involves(involves)
                .status(inv.getStatus())
                .createBy(inv.getCreateBy())
                .createDate(inv.getCreateDate())
                .updateBy(inv.getUpdateBy())
                .modifiedDate(inv.getModifiedDate())
                .build();
    }

}
