package com.xdp.scm_inv.sdk.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;

import java.util.Collections;
import java.util.List;
import java.util.Set;

@Setter
@Getter
@AllArgsConstructor
@NoArgsConstructor
@SuperBuilder
@FieldDefaults(level = lombok.AccessLevel.PRIVATE)
@Schema(description = "Nhóm dòng hàng của một phiếu kho. Khóa duy nhất là hàng hóa/nhà máy/kho/vị trí; "
        + "dòng cấp kho và từng vị trí được tính riêng. Kiểm cả payload và các dòng DB còn giữ khi cập nhật.")
public class TransactionRequest<H> {

    @Builder.Default
    @Schema(description = "true: thu thập lỗi theo checkId tại item.infoMessages; false: dừng bằng lỗi nghiệp vụ. "
            + "Nếu có lỗi, toàn bộ lần lưu phải rollback, không lưu riêng các dòng hợp lệ.", defaultValue = "false")
    boolean showError = false;

    @Builder.Default
    @Schema(description = "Cờ khôi phục theo luồng nghiệp vụ hiện hữu; không bỏ qua kiểm cấu hình/tồn/trùng dòng.",
            defaultValue = "false")
    boolean restore = false;

    @Schema(description = "Phân loại (IN/OUT/TRANSFER...)")
    String type;

    @Builder.Default
    @Schema(description = "Cấp lưu kho theo cấu hình hiện hữu; không dùng cờ này để bỏ qua kiểm trùng.",
            defaultValue = "WAREHOUSE")
    String configWarehouse = ApplicationConstants.WarehouseType.WAREHOUSE.getValue();

    @Builder.Default
    @Schema(description = "ID dòng DB cần xóa trong chính phiếu đang sửa. Dòng bị xóa không chiếm khóa kiểm trùng; "
            + "các dòng không gửi sửa/xóa vẫn được giữ và tham gia đối soát.", example = "[12345]")
    Set<Long> deleteIds = Set.of(-1L);

    @Builder.Default
    @Schema(description = "Dòng tạo/sửa của phiếu. Mỗi hàng/nhà máy/kho/vị trí chỉ một dòng; khác lô, đơn vị, "
            + "số lượng hoặc tham chiếu vẫn bị coi là trùng. locationId trống/0 là cấp kho, khác từng vị trí cụ thể.")
    List<H> transactions = Collections.emptyList();

    /** Snapshot tai khoan cap la ACTIVE cua request cha (neu da preload). */
    @Schema(hidden = true)
    Set<String> postableAccountCodes;

}
