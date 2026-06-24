package com.xdp.scm_inv.sdk.dto;

// import com.fasterxml.jackson.annotation.JsonFormat;
import io.swagger.v3.oas.annotations.media.Schema;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.*;
import lombok.experimental.FieldDefaults;

import java.time.Instant;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
@FieldDefaults(level = AccessLevel.PRIVATE)
public class CoElementDTO {

    @Schema(description = "Mã định danh (ID)")
    private Long id;
    @Schema(description = "ID công ty / Tenant ID")
    private Long companyId;
    @Schema(description = "Người tạo bản ghi")
    private String createBy;
    @Schema(description = "Người cập nhật bản ghi")
    private String updateBy;

    /*@JsonFormat(
            shape = JsonFormat.Shape.STRING,
            pattern = "yyyy-MM-dd'T'HH:mm:ssZ",
            timezone = "Asia/Ho_Chi_Minh"
    )*/
    @Schema(description = "Ngày tạo bản ghi")
    Instant createDate;

    /*@JsonFormat(
            shape = JsonFormat.Shape.STRING,
            pattern = "yyyy-MM-dd'T'HH:mm:ssZ",
            timezone = "Asia/Ho_Chi_Minh"
    )*/
    @Schema(description = "Ngày cập nhật bản ghi")
    Instant modifiedDate;

    @Schema(description = "Trạng thái hoạt động (1: Hoạt động, 0: Ngừng hoạt động)")
    private Integer status;

    @Schema(description = "ID inv tài khoản")
    private Long invAccountId;
    @Schema(description = "ID segment")
    private Long segmentId;
    @Schema(description = "ID segment value")
    private Long segmentValueId;

    @Schema(description = "Action")
    private String action;
}
