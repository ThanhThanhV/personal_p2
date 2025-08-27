package com.xdp.inv.model;


import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.xdp.inv.dto.RequestContext;
import com.xdp.inv.dto.request.InvStatisticRequest;
import com.xdp.inv.utils.ApplicationConstants;
import com.xdp.lib.models.PersistableEntity;
import com.xdp.lib.utils.SnowflakeId;
import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;
import lombok.experimental.SuperBuilder;
import org.hibernate.annotations.GenericGenerator;

import java.util.Date;

@Entity
@Data
@SuperBuilder
@AllArgsConstructor
@NoArgsConstructor
@EqualsAndHashCode(callSuper = false)
@Table(indexes = {
        @Index(name = "inv_statistic_company_code_idx", columnList = "companyId, code"),
        @Index(name = "inv_statistic_company_status_idx", columnList = "companyId, status"),
        @Index(name = "inv_statistic_company_period_idx", columnList = "companyId, period")
})
@JsonIgnoreProperties(ignoreUnknown = true)
public class InvStatistic extends PersistableEntity<Long> {
    @Id
    private Long id;
    private String code;
    private String name;
    //kỳ kiểm kê
    private String period;
    //ngày kiểm kê
    private Date fromDate;
    private Date toDate;
    private String description;

    /**
     * Tạo mới InvStatistic từ RequestContext và InvStatisticRequest
     */
    public static InvStatistic of(RequestContext context, InvStatisticRequest request) {
        return InvStatistic.builder()
                .id(SnowflakeId.getInstance().nextId())
                .code(request.getCode())
                .name(request.getName())
                .period(request.getPeriod())
                .fromDate(request.getFromDate())
                .toDate(request.getToDate())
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
    public void updateFromRequest(RequestContext context, InvStatisticRequest request) {
        setName(request.getName());
        setPeriod(request.getPeriod());
        setFromDate(request.getFromDate());
        setToDate(request.getToDate());
        setDescription(request.getDescription());
        setStatus(request.getStatus());
        setUpdateBy(context.getRequester());
        setModifiedDate(context.getRequestTime());
    }


}
