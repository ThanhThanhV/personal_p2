package com.xdp.inv.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.dto.response.InfoResponse;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;

@Setter
@Getter
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
@FieldDefaults(level = AccessLevel.PRIVATE)
@Schema(description = "Kết quả tạo/sửa/chạy thử chứng từ V2. item.error=true trả lỗi theo dòng và không lưu dữ liệu; "
        + "header chỉ có khi thành công. API chạy thử luôn rollback kể cả khi kiểm tra hợp lệ.")
public class InvResponse extends BaseResponse<InvHeaderDTO, InfoResponse> {
    @Schema(description = "Kết quả kiểm tra ngưỡng tồn kho Min/Max")
    StockLimitResult stockLimit;
}
