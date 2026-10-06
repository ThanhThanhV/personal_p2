package com.xdp.inv.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.*;
import lombok.experimental.FieldDefaults;

import java.math.BigDecimal;

@Setter
@Getter
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
public class AuditQuantityRequest {

    @Schema(description = "Mã định danh (ID)")
    Long id;

    @Schema(description = "Số lượng kiểm kê không âm; tối đa 6 chữ số thập phân và 32 chữ số nguyên, không tự làm tròn")
    BigDecimal quantity;

    @Schema(description = "Reason")
    String reason;

}
