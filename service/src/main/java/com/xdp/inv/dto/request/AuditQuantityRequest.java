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
@Schema(description = "Sửa số lượng một chi tiết kiểm kê. Backend khóa phiếu và kiểm lại phạm vi/trùng dữ liệu DB "
        + "trước khi ghi cả batch; không chỉ kiểm các dòng gửi trong payload.")
public class AuditQuantityRequest {

    @Schema(description = "ID chi tiết kiểm kê đã lưu thuộc công ty hiện tại", example = "12345")
    Long id;

    @Schema(description = "Số lượng kiểm kê không âm; tối đa 6 chữ số thập phân và 32 chữ số nguyên, không tự làm tròn")
    BigDecimal quantity;

    @Schema(description = "Lý do điều chỉnh số lượng kiểm kê", example = "Đối chiếu thực tế tại vị trí")
    String reason;

}
