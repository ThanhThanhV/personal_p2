package com.xdp.inv.dto.response;

import com.xdp.inv.model.InvAudit;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.Date;
import java.util.Map;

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
    private Long warehouseId;
    private Long siteId;

    private Integer status;
    private String createBy;
    private Date createDate;
    private String updateBy;
    private Date modifiedDate;
    //Structure: {"role":{uid:{"title":"","org":""}}}
    private Map<String, Map<String, Object>> involves;

    public static InvAuditInvolveResponse of(InvAudit inv, Map<String, Map<String, Object>> involves) {
        return InvAuditInvolveResponse.builder()
                .id(inv.getId())
                .code(inv.getCode())
                .name(inv.getName())
                .warehouseId(inv.getWarehouseId())
                .siteId(inv.getSiteId())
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
