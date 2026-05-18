package com.xdp.inv.model;


// import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.xdp.inv.dto.request.InvAuditRequest;
import com.xdp.lib.annotation.IdSnowflake;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.models.PersistableEntity;
import com.xdp.lib.utils.SnowflakeId;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.workflow.sdk.model.WorkflowProcess;
import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;

import java.time.Instant;
import java.util.Optional;

@Entity
@Data
@SuperBuilder
@AllArgsConstructor
@NoArgsConstructor
@EqualsAndHashCode(callSuper = false)
@Table(indexes = {
        @Index(name = "inv_audit_idx_company_code", columnList = "companyId, code"),
        @Index(name = "inv_audit_idx_company_status", columnList = "companyId, status"),
        @Index(name = "inv_audit_idx_company_period", columnList = "companyId, period"),
        @Index(name = "inv_audit_idx_warehouse_id", columnList = "companyId, warehouseId"),
        @Index(name = "inv_audit_idx_site_id", columnList = "companyId, siteId"),
        @Index(name = "inv_audit_idx_from_date", columnList = "companyId, fromDate"),
        @Index(name = "inv_audit_idx_to_date", columnList = "companyId, toDate"),
        @Index(name = "inv_audit_idx_responsible_id", columnList = "companyId, responsibleId"),
        @Index(name = "inv_audit_idx_state", columnList = "companyId, state"),
})
@JsonIgnoreProperties(ignoreUnknown = true)
@FieldDefaults(level = lombok.AccessLevel.PRIVATE)
public class InvAudit extends PersistableEntity<Long> implements WorkflowProcess {

    @Id
    @IdSnowflake
    Long id;

    String code;

    String name;

    // Ky kiem ke
    String period;

    // Kho kiem ke
    Long warehouseId;

    // Co so kiem ke
    Long siteId;

    // Tu ngay kiem ke
    /*@JsonFormat(
            shape = JsonFormat.Shape.STRING,
            pattern = "yyyy-MM-dd'T'HH:mm:ssZ",
            timezone = "Asia/Ho_Chi_Minh"
    )*/
    @Column(columnDefinition = "TIMESTAMP WITH TIME ZONE")
    Instant fromDate;

    // Den ngay kiem ke
    /*@JsonFormat(
            shape = JsonFormat.Shape.STRING,
            pattern = "yyyy-MM-dd'T'HH:mm:ssZ",
            timezone = "Asia/Ho_Chi_Minh"
    )*/
    @Column(columnDefinition = "TIMESTAMP WITH TIME ZONE")
    Instant toDate;

    // Trang thai cap nhap ket qua kiem ke
    Boolean updateAudit;

    // Muc dich
    @Column(columnDefinition = "text")
    String purpose;

    // Mo ta
    @Column(columnDefinition = "text")
    String description;

    // Nguoi phu trach
    @Column(name = "responsible_id")
    String responsibleId;

    @Column(name = "process_instance_id")
    Long processInstanceId;

    @Column(name = "state")
    String state;

    /**
     * Tạo mới InvStatistic từ RequestContext và InvStatisticRequest
     */
    public static InvAudit of(RequestContext context, InvAuditRequest request) {
        return InvAudit.builder()
                .id(SnowflakeId.getInstance().nextId())
                .code(request.getCode())
                .name(request.getName())
                .period(request.getPeriod())
                .fromDate(request.getFromDate())
                .toDate(request.getToDate())
                .warehouseId(request.getWarehouseId())
                .siteId(request.getSiteId())
                .purpose(request.getPurpose())
                .description(request.getDescription())
                .processInstanceId(request.getProcessInstanceId())
                .responsibleId(Optional.ofNullable(request.getResponsibleId()).orElse(context.getRequester()))
                .state(request.getState())
                .companyId(context.getCompanyId())
                .createBy(context.getRequester())
                .updateBy(context.getRequester())
                .createDate(context.getRequestTime())
                .modifiedDate(context.getRequestTime())
                .status(ApplicationConstants.ENTITY_DRAFT)
                .build();
    }

    /**
     * Cập nhật InvStatistic từ RequestContext và InvStatisticRequest
     */
    public void updateFromRequest(RequestContext context, InvAuditRequest request) {
        setName(request.getName());
        setPeriod(request.getPeriod());
        setFromDate(request.getFromDate());
        setToDate(request.getToDate());
        setWarehouseId(request.getWarehouseId());
        setSiteId(request.getSiteId());
        setPurpose(request.getPurpose());
        setDescription(request.getDescription());
        setStatus(request.getStatus());
        setUpdateBy(context.getRequester());
        setModifiedDate(context.getRequestTime());
    }

}
