package com.xdp.inv.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.xdp.scm_inv.sdk.dto.BaseTransactionDTO;
import com.xdp.scm_inv.sdk.dto.XDPBaseDTO;
import com.xdp.scm_inv.sdk.dto.request.TransactionRequest;

import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;

@Setter
@Getter
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
@FieldDefaults(level = AccessLevel.PROTECTED)
@Schema(description = "Đầu phiếu và nhóm dòng hàng được xử lý trong cùng một transaction.")
public class BaseRequest<H extends XDPBaseDTO, B extends BaseTransactionDTO> {

    @Schema(description = "Thông tin đầu phiếu, cấu hình nghiệp vụ và tham chiếu; "
            + "lỗi cấu hình cấp giá chặn toàn phiếu.")
    H header;

    @Schema(description = "Các dòng tạo/sửa/xóa. Backend kiểm cả payload và các dòng DB còn giữ; "
            + "một lỗi làm rollback toàn bộ lần lưu.")
    TransactionRequest<B> item;

}
