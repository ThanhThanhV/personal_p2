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

import java.util.List;

@Setter
@Getter
@SuperBuilder
@NoArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
@FieldDefaults(level = AccessLevel.PRIVATE)
@Schema(description = "Payload tạo/sửa/chạy thử chứng từ V2. Gửi dòng hàng tại item.transactions, "
        + "xóa tại item.deleteIds và chọn cách nhận lỗi bằng item.showError. Cùng hàng/site/kho/vị trí chỉ một dòng; "
        + "kho trống vị trí và từng vị trí thực được kiểm riêng.")
public class InvRequest extends BaseRequest<InvHeaderDTO, InvTransactionDTO> {

    /** Giữ tương thích với UI đang gửi serial ở cấp request thay vì trong header. */
    @Schema(description = "Danh sách serial gửi cùng chứng từ. GR/ADJ-IN gửi itemCode và supplierSerialCode: "
            + "tái sử dụng master có sẵn, mã mới được tạo và claim trong cùng transaction; "
            + "item system không cần gửi danh sách. GI/ADJ-OUT dùng để giữ đúng serial đã chọn")
    List<SerialDTO> serials;

    /**
     * Tombstone để phát hiện payload V1 và từ chối rõ ràng. Không dùng để xử lý,
     * không hiển thị trong contract Swagger; nếu xóa field này thì
     * JsonIgnoreProperties sẽ âm thầm bỏ qua lotItem và có thể lưu header-only.
     */
    @Schema(hidden = true)
    Object lotItem;
}
