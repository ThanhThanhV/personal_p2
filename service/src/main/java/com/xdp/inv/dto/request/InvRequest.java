package com.xdp.inv.dto.request;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.dto.SerialDTO;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;

@Setter
@Getter
@SuperBuilder
@NoArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
@FieldDefaults(level = AccessLevel.PRIVATE)
public class InvRequest extends BaseRequest<InvHeaderDTO, InvTransactionDTO> {

    /** Giữ tương thích với UI đang gửi serial ở cấp request thay vì trong header. */
    @Schema(description = "Danh sách serial gửi cùng chứng từ. GR/ADJ-IN chỉ gửi itemCode và supplierSerialCode: master có sẵn được tái sử dụng, mã mới được tạo và claim trong cùng transaction; item system không cần gửi danh sách. GI/ADJ-OUT dùng để giữ đúng serial đã chọn")
    java.util.List<SerialDTO> serials;

    /**
     * Tombstone để phát hiện payload V1 và từ chối rõ ràng. Không dùng để xử lý,
     * không hiển thị trong contract Swagger; nếu xóa field này thì
     * JsonIgnoreProperties sẽ âm thầm bỏ qua lotItem và có thể lưu header-only.
     */
    @Schema(hidden = true)
    Object lotItem;
}
