package com.xdp.inv.dto.response;

import com.xdp.inv.model.InvAudit;
import jakarta.persistence.Column;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.Date;
import java.util.Map;
import java.util.Optional;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class InvAuditInvolveResponse {
    private Long id;
    private String code;
    private String name;

    // Kỳ kiểm kê
    private String period;

    // Ngày kiểm kê
    private Date fromDate;
    private Date toDate;
    private String description;
    private Long warehouseId;
    private Long siteId;

    // Muc dich
    private String purpose;

    private Boolean updateAudit;

    // Thong tin ben Quy trinh
    String responsibleId;
    Long processInstanceId;
    String state;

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
                .updateAudit(inv.getUpdateAudit())
                .purpose(inv.getPurpose())
                .description(inv.getDescription())
                .involves(involves)
                .processInstanceId(inv.getProcessInstanceId())
                .responsibleId(inv.getResponsibleId())
                .state(inv.getState())
                .status(inv.getStatus())
                .createBy(inv.getCreateBy())
                .createDate(inv.getCreateDate())
                .updateBy(inv.getUpdateBy())
                .modifiedDate(inv.getModifiedDate())
                .build();
    }

}
