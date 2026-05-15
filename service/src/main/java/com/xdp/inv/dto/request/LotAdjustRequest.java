package com.xdp.inv.dto.request;

// import com.fasterxml.jackson.annotation.JsonFormat;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.experimental.FieldDefaults;

import java.time.Instant;

@Data
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = lombok.AccessLevel.PRIVATE)
public class LotAdjustRequest {

    private Long lotId;
    private String reason;

    /*@JsonFormat(
            shape = JsonFormat.Shape.STRING,
            pattern = "yyyy-MM-dd'T'HH:mm:ssZ",
            timezone = "Asia/Ho_Chi_Minh"
    )*/
    Instant adjustDate;

    private Double quantityAdjustment;
    private String unit;
    private String note;
    private String adjustmentType; // INCREASE, DECREASE, CORRECT
}
