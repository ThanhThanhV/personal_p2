package com.xdp.inv.dto.request;

// import com.fasterxml.jackson.annotation.JsonFormat;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.experimental.FieldDefaults;

import java.time.Instant;
import java.util.Map;
import java.util.Set;

@Setter
@Getter
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = lombok.AccessLevel.PRIVATE)
public class StatisticRequest {
    @Schema(description = "Mã định danh (ID)")
    private Long id;
    @Schema(description = "Mã đối tượng / Mã giao dịch")
    private String code;
    @Schema(description = "Tên đối tượng")
    private String name;
    //kỳ kiểm kê
    @Schema(description = "kỳ kiểm kê")
    private String period;

    //ngày kiểm kê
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
    private String description;
    @Schema(description = "Involves")
    private Map<String, Set<String>> involves;
}
