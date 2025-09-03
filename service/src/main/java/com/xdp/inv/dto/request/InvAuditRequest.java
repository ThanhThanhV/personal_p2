package com.xdp.inv.dto.request;

import com.fasterxml.jackson.annotation.JsonFormat;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.Date;
import java.util.Map;
import java.util.Set;

/**
 * Request DTO cho InvStatistic
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class InvAuditRequest {

    private Long id;
    private String code;
    private String name;
    private Long warehouseId;
    private Long siteId;
    //kỳ kiểm kê
    private String period;
    //ngày kiểm kê
    @JsonFormat(shape = JsonFormat.Shape.STRING, pattern = "yyyy-MM-dd'T'HH:mm:ssZ", timezone = "Asia/Ho_Chi_Minh")
    private Date fromDate;
    @JsonFormat(shape = JsonFormat.Shape.STRING, pattern = "yyyy-MM-dd'T'HH:mm:ssZ", timezone = "Asia/Ho_Chi_Minh")
    private Date toDate;
    private String description;
    private Integer status;
    //Structure : {role: ["uid":{"title":"","org":""}]
    private Map<String, Map<String,Map<String,Object>>> involves;
}
