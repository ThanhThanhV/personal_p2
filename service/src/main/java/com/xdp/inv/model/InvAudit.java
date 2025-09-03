package com.xdp.inv.model;


import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.xdp.inv.dto.RequestContext;
import com.xdp.inv.dto.request.InvAuditRequest;
import com.xdp.inv.utils.ApplicationConstants;
import com.xdp.lib.models.PersistableEntity;
import com.xdp.lib.utils.SnowflakeId;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;
import lombok.experimental.SuperBuilder;

import java.util.Date;

@Entity
@Data
@SuperBuilder
@AllArgsConstructor
@NoArgsConstructor
@EqualsAndHashCode(callSuper = false)
@Table(indexes = {
        @Index(name = "inv_audit_company_code_idx", columnList = "companyId, code"),
        @Index(name = "inv_audit_company_status_idx", columnList = "companyId, status"),
        @Index(name = "inv_audit_company_period_idx", columnList = "companyId, period")
})
@JsonIgnoreProperties(ignoreUnknown = true)
public class InvAudit extends PersistableEntity<Long> {
    @Id
    private Long id;
    private String code;
    private String name;
    //kỳ kiểm kê
    private String period;
    private Long warehouseId;
    private Long siteId;
    //ngày kiểm kê
    private Date fromDate;
    private Date toDate;
    private String description;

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
                .description(request.getDescription())
                .companyId(context.getCompanyId())
                .createBy(context.getRequester())
                .updateBy(context.getRequester())
                .createDate(context.getRequestTime())
                .modifiedDate(context.getRequestTime())
                .status(ApplicationConstants.ENTITY_ACTIVE)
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
        setDescription(request.getDescription());
        setStatus(request.getStatus());
        setUpdateBy(context.getRequester());
        setModifiedDate(context.getRequestTime());
    }


}
