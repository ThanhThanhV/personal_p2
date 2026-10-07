package com.xdp.inv.model;


// import com.fasterxml.jackson.annotation.JsonFormat;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.xdp.inv.dto.request.InvAuditRequest;
import com.xdp.inv.mobile.dto.request.InvAuditMobileRequest;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.models.PersistableEntity;
import com.xdp.lib.utils.SnowflakeId;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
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
        @Index(name = "inv_audit_idx_adjustment_picker", columnList = "companyId, status, id"),
        @Index(name = "inv_audit_idx_company_period", columnList = "companyId, period"),
        @Index(name = "inv_audit_idx_warehouse_id", columnList = "companyId, warehouseId"),
        @Index(name = "inv_audit_idx_storage", columnList = "companyId, siteId, warehouseId, locationId"),
        @Index(name = "inv_audit_idx_site_id", columnList = "companyId, siteId"),
        @Index(name = "inv_audit_idx_from_date", columnList = "companyId, fromDate"),
        @Index(name = "inv_audit_idx_to_date", columnList = "companyId, toDate"),
        @Index(name = "inv_audit_idx_responsible_id", columnList = "companyId, responsibleId"),
        @Index(name = "inv_audit_idx_state", columnList = "companyId, state"),
})
@JsonIgnoreProperties(ignoreUnknown = true)
@FieldDefaults(level = lombok.AccessLevel.PRIVATE)
public class InvAudit extends PersistableEntity<Long> {

    @Id
    // @IdSnowflake
    Long id;

    String code;

    String name;

    // Ky kiem ke
    String period;

    @Column(nullable = false)
    Long warehouseId;

    // Null cho kiem ke cap kho hoac phieu cu chua chon vi tri.
    @Column(name = "location_id")
    Long locationId;

    @Column(nullable = false)
    Long siteId;

    // Tu ngay kiem ke
    @Column(columnDefinition = "TIMESTAMP WITH TIME ZONE")
    Instant fromDate;

    // Den ngay kiem ke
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
                .locationId(request.getLocationId())
                .siteId(request.getSiteId())
                .purpose(request.getPurpose())
                .description(request.getDescription())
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

    public static InvAudit of(RequestContext context, InvAuditMobileRequest request) {
        return InvAudit.builder()
                .id(SnowflakeId.getInstance().nextId())
                .code(request.getCode())
                .name(null)
                .period(request.getPeriod())
                .fromDate(request.getFromDate())
                .toDate(request.getToDate())
                .warehouseId(request.getWarehouseId())
                .locationId(request.getLocationId())
                .siteId(request.getSiteId())
                .purpose(request.getPurpose())
                .description(request.getDescription())
                .responsibleId(context.getRequester())
                .state(null)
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
    public void update(RequestContext context, InvAuditRequest request) {
        setName(request.getName());
        setPeriod(request.getPeriod());
        setFromDate(request.getFromDate());
        setToDate(request.getToDate());
        setWarehouseId(request.getWarehouseId());
        setLocationId(request.getLocationId());
        setSiteId(request.getSiteId());
        setPurpose(request.getPurpose());
        setDescription(request.getDescription());
        // Info Audit
        // Trang thai chi duoc doi boi workflow, khong lay tu payload sua header.
        setUpdateBy(context.getRequester());
        setModifiedDate(context.getRequestTime());
    }

    public void update(RequestContext context, InvAuditMobileRequest request) {
        setName(null);
        setPeriod(request.getPeriod());
        setFromDate(request.getFromDate());
        setToDate(request.getToDate());
        setWarehouseId(request.getWarehouseId());
        setLocationId(request.getLocationId());
        setSiteId(request.getSiteId());
        setPurpose(request.getPurpose());
        setDescription(request.getDescription());
        // Info Audit
        setUpdateBy(context.getRequester());
        setModifiedDate(context.getRequestTime());
    }

}
