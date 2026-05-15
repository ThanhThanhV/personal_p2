package com.xdp.inv.dto.request;

// import com.fasterxml.jackson.annotation.JsonFormat;
import lombok.*;
import lombok.experimental.FieldDefaults;

import java.time.Instant;
import java.util.Map;
import java.util.Set;

/**
 * Request DTO cho InvStatistic
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
public class InvAuditRequest {

    Long id;

    String code;

    String name;

    Long warehouseId;

    Long siteId;

    // Kỳ kiểm kê
    String period;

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

    String description;

    // Muc dich
    String purpose;

    Integer status;

    // Nguoi phu trach
    String responsibleId;

    Long processInstanceId;

    String state;

    // Structure : {role: ["uid":{"title":"","org":""}]
    Map<String, Map<String, Map<String, Object>>> involves;

}
