package com.xdp.inv.dto.request;

// import com.fasterxml.jackson.annotation.JsonFormat;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.experimental.FieldDefaults;

import java.math.BigDecimal;
import java.time.Instant;

@Data
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = lombok.AccessLevel.PRIVATE)
public class LotAdjustRequest {

    @Schema(description = "ID lô hàng")
    private Long lotId;
    @Schema(description = "Reason")
    private String reason;

    /*@JsonFormat(
            shape = JsonFormat.Shape.STRING,
            pattern = "yyyy-MM-dd'T'HH:mm:ssZ",
            timezone = "Asia/Ho_Chi_Minh"
    )*/
    @Schema(description = "Adjust ngày")
    Instant adjustDate;

    @Schema(description = "Số lượng Điều chỉnh")
    private BigDecimal quantityAdjustment;
    @Schema(description = "Đơn vị tính giao dịch")
    private String unit;
    @Schema(description = "Note")
    private String note;
    private String adjustmentType; // INCREASE, DECREASE, CORRECT
}
