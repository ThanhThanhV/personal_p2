package com.xdp.inv.dto.response;

// import com.fasterxml.jackson.annotation.JsonFormat;
import com.xdp.inv.model.InvAudit;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import lombok.*;

import java.time.Instant;
import java.util.HashMap;
import java.util.Map;

@Setter
@Getter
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
    /*@JsonFormat(
            shape = JsonFormat.Shape.STRING,
            pattern = "yyyy-MM-dd'T'HH:mm:ssZ",
            timezone = "Asia/Ho_Chi_Minh"
    )*/
    Instant fromDate;

    /*@JsonFormat(
            shape = JsonFormat.Shape.STRING,
            pattern = "yyyy-MM-dd'T'HH:mm:ssZ",
            timezone = "Asia/Ho_Chi_Minh"
    )*/
    Instant toDate;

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
    private Instant createDate;
    private String updateBy;
    private Instant modifiedDate;

    //Structure: {"role":{uid:{"title":"","org":""}}}
    private Map<String, Map<String, Object>> involves;

    @Builder.Default
    private Map<String, Object> workflowConfig = new HashMap<>();

    public void buildConfigWorkflow() {
        if (workflowConfig == null) {
            workflowConfig = new HashMap<>();
        }
        workflowConfig.put("refApp", ApplicationConstants.Application.scm_inv_service.getValue());
        workflowConfig.put("refEntity", ApplicationConstants.EntityType.inv_audit.getValue());
        workflowConfig.put("refType", ApplicationConstants.WorkflowRootType.AUDIT.name());
        workflowConfig.put("refId", getId());
    }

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
