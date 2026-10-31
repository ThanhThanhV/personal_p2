package com.xdp.scm_inv.sdk.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;
import com.xdp.scm_inv.sdk.dto.InfoMessageDTO;
import lombok.*;
import lombok.experimental.FieldDefaults;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

@Setter
@Getter
@AllArgsConstructor
@NoArgsConstructor
@Builder
@FieldDefaults(level = lombok.AccessLevel.PRIVATE)
@Schema(description = "Kết quả kiểm tra nhóm dòng. Với API lưu chứng từ kho, error=true nghĩa là lần lưu bị từ chối "
        + "và rollback toàn bộ.")
public class InfoResponse {

    @Builder.Default
    @Schema(description = "Có lỗi nghiệp vụ theo dòng hay không; với API chứng từ kho, "
            + "không coi HTTP thành công là đã lưu khi cờ này bằng true.", defaultValue = "false")
    boolean error = false;

    @Builder.Default
    @Schema(description = "Map checkId đầu vào -> danh sách lỗi. Với trùng hàng/site/kho/vị trí, field=item. "
            + "Client sửa dữ liệu rồi gửi lại toàn bộ phần thay đổi; không có dòng nào được lưu riêng khi có lỗi.")
    Map<Long, List<InfoMessageDTO>> infoMessages = new ConcurrentHashMap<>();

}
