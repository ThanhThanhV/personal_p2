package com.xdp.inv.dto.response;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.Date;
import java.util.Map;
import java.util.Set;

import com.xdp.inv.model.InvStatistic;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class InvStatisticInvolveResponse {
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

    public static InvStatisticInvolveResponse of(InvStatistic inv,Map<String,Set<String>> involves) {
        return InvStatisticInvolveResponse.builder()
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
