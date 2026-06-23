package com.xdp.inv.dto.request;

// import com.fasterxml.jackson.annotation.JsonFormat;
import io.swagger.v3.oas.annotations.media.Schema;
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

    @Schema(description = "Mã định danh (ID)")
    Long id;

    @Schema(description = "Mã đối tượng / Mã giao dịch")
    String code;

    @Schema(description = "Tên đối tượng")
    String name;

    @Deprecated
    @Schema(description = "ID kho hàng")
    Long warehouseId;

    @Schema(description = "Mã kho hàng")
    String warehouseCode;

    @Deprecated
    @Schema(description = "ID nhà máy / chi nhánh")
    Long siteId;

    @Schema(description = "Mã nhà máy / chi nhánh")
    String siteCode;

    // Kỳ kiểm kê
    @Schema(description = "Kỳ kiểm kê")
    String period;

    // Ngày kiểm kê
    /*@JsonFormat(
            shape = JsonFormat.Shape.STRING,
            pattern = "yyyy-MM-dd'T'HH:mm:ssZ",
            timezone = "Asia/Ho_Chi_Minh"
    )*/
    @Schema(description = "From ngày")
    Instant fromDate;

    /*@JsonFormat(
            shape = JsonFormat.Shape.STRING,
            pattern = "yyyy-MM-dd'T'HH:mm:ssZ",
            timezone = "Asia/Ho_Chi_Minh"
    )*/
    @Schema(description = "To ngày")
    Instant toDate;

    @Schema(description = "Mô tả / Ghi chú")
    String description;

    // Muc dich
    @Schema(description = "Purpose")
    String purpose;

    @Schema(description = "Trạng thái hoạt động (1: Hoạt động, 0: Ngừng hoạt động)")
    Integer status;

    // Nguoi phu trach
    @Schema(description = "ID người chịu trách nhiệm")
    String responsibleId;

    @Schema(description = "ID process instance")
    Long processInstanceId;

    @Schema(description = "Trạng thái xử lý")
    String state;

    // Structure : {role: ["uid":{"title":"","org":""}]
    @Schema(description = "Involves")
    Map<String, Map<String, Map<String, Object>>> involves;

}
