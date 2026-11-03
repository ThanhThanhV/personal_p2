package com.xdp.scm_inv.sdk.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;

@Setter
@Getter
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
@Schema(description = "Ngữ cảnh hoàn tất workflow chứng từ. Backend đọc lại phiếu và dữ liệu DB để kiểm tra; "
        + "payload không thay thế cấu hình cấp giá, tồn hoặc chi tiết hàng đã lưu.")
public class WorkflowRequest {

    @Schema(description = "Người khởi tạo yêu cầu workflow theo contract hiện hữu")
    String requestedBy;

    @Schema(description = "ID đầu phiếu gốc của workflow đang xử lý", example = "12345")
    Long rootId;

    @Schema(description = "Trạng thái bước workflow do hệ thống quy trình trả về; không dùng để bỏ qua kiểm nghiệp vụ")
    String state;

}
