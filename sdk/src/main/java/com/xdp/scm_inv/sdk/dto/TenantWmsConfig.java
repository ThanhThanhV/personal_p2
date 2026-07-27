package com.xdp.scm_inv.sdk.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.Instant;

@Setter
@Getter
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
@JsonIgnoreProperties(ignoreUnknown = true)
@Schema(
        name = "TenantWmsConfig",
        description = "Cấu hình WMS theo tenant và khoảng hiệu lực. Mỗi chứng từ/yêu cầu sẽ chụp snapshot cấu hình khi bắt đầu quy trình để việc thay đổi cấu hình về sau không làm đổi nghiệp vụ của chứng từ đang chạy. Các khoảng hiệu lực không được chồng lấn."
)
public class TenantWmsConfig {

    @Schema(
            description = "ID công ty/tenant sở hữu cấu hình. Giá trị thực tế được backend lấy từ header cid; client không được dùng field này để ghi cấu hình cho tenant khác.",
            example = "1",
            accessMode = Schema.AccessMode.READ_ONLY
    )
    Long companyId;

    @Schema(
            description = "Mã phiên bản nghiệp vụ duy nhất trong tenant, dùng để truy vết snapshot trên yêu cầu và chứng từ. Khi sử dụng cấu hình theo thời gian, version và effectiveFrom phải được truyền cùng nhau.",
            example = "WMS-2027"
    )
    String version;

    @Schema(
            description = "Thời điểm cấu hình bắt đầu có hiệu lực, tính cả thời điểm này (inclusive). Backend chọn profile theo điều kiện effectiveFrom <= thời điểm nghiệp vụ.",
            example = "2027-01-01T00:00:00+07:00"
    )
    Instant effectiveFrom;

    @Schema(
            description = "Thời điểm kết thúc hiệu lực, không tính thời điểm này (exclusive). null nghĩa là có hiệu lực vĩnh viễn và sẽ chặn việc tạo profile tương lai bị chồng khoảng cho đến khi cấu hình được đóng effectiveTo.",
            example = "2028-01-01T00:00:00+07:00",
            nullable = true
    )
    Instant effectiveTo;

    @Builder.Default
    @Schema(
            description = "Bật tầng lập kế hoạch yêu cầu kho REQ-GR/REQ-GI. false: chứng từ GR/GI có thể chạy trực tiếp mà không bắt buộc tham chiếu yêu cầu kho. true: cho phép sử dụng luồng yêu cầu, theo dõi requested/claimed/issued và phần còn lại.",
            defaultValue = "false",
            example = "true"
    )
    boolean enableRequestPlanning = false;

    @Builder.Default
    @Schema(
            description = "Bật giữ/phân bổ tồn cho yêu cầu xuất kho. Khi bật, REQ-GI có thể reserve tồn và GI tham chiếu sẽ claim phần đã giữ; hủy hoặc đóng phần còn lại phải giải phóng allocation. Field này không thay thế kiểm tra tồn vật lý tại vị trí khi Picking.",
            defaultValue = "false",
            example = "true"
    )
    boolean enableAllocation = false;

    @Builder.Default
    @Schema(
            description = "Bật vận hành kho theo vị trí (Layer 2) gồm Put-away, Picking và tồn ItemLocation. false: GR/GI chỉ xử lý tồn cấp kho theo luồng truyền thống và không bắt buộc task WMS. true: chứng từ thuộc chính sách WMS phải đi qua task vị trí tương ứng.",
            defaultValue = "false",
            example = "true"
    )
    boolean enableWarehouseLogistics = false;

    @Builder.Default
    @Schema(
            description = "Cách tạo task Put-away sau khi GR đủ điều kiện. AUTO_CREATE: backend tự tạo task cất hàng. MANUAL: người dùng chọn GR và các dòng còn số lượng trên màn hình Put-away rồi lưu task thủ công.",
            allowableValues = {"AUTO_CREATE", "MANUAL"},
            defaultValue = "AUTO_CREATE",
            example = "AUTO_CREATE"
    )
    String putAwayCreationMode = ApplicationConstants.PutAwayCreationMode.AUTO_CREATE.getCode();

    @Builder.Default
    @Schema(
            description = "Cách tạo task Picking sau khi GI được workflow phê duyệt và chuyển sang RELEASED_FOR_PICKING. AUTO_CREATE: tạo task cho toàn bộ GI sau khi transaction phê duyệt đã commit. MANUAL: GI đã release xuất hiện trong danh sách available-picking để người dùng chọn một phần hoặc gom nhiều GI vào cùng task.",
            allowableValues = {"AUTO_CREATE", "MANUAL"},
            defaultValue = "AUTO_CREATE",
            example = "MANUAL"
    )
    String pickingCreationMode = ApplicationConstants.PutAwayCreationMode.AUTO_CREATE.getCode();

    @Builder.Default
    @Schema(
            description = "Cách ghi nhận tồn vị trí khi thực hiện Picking. CONFIRM_ONLY: xác nhận hàng tại vị trí nguồn, tồn vị trí chỉ giảm khi GI được post. MOVE_TO_STAGING: mỗi lần lấy sẽ chuyển tồn vật lý từ vị trí nguồn sang vị trí staging; khi GI post, tồn staging giảm, còn khi hủy GI thì hàng được put-back về nguồn.",
            allowableValues = {"CONFIRM_ONLY", "MOVE_TO_STAGING"},
            defaultValue = "CONFIRM_ONLY",
            example = "CONFIRM_ONLY"
    )
    String pickingLocationMode = ApplicationConstants.PickingLocationMode.CONFIRM_ONLY.getCode();

    @Builder.Default
    @Schema(
            description = "Cho phép xử lý chênh lệch thiếu/xuất một phần so với lượng GI hoặc yêu cầu đã lập. true không có nghĩa nút phê duyệt GI được âm thầm post phần thiếu: GI WMS vẫn chỉ tự post khi các transaction của chính GI được Picking đủ; trường hợp kết thúc phần đã lấy phải đi qua nghiệp vụ partial/variance rõ ràng.",
            defaultValue = "true",
            example = "true"
    )
    boolean allowPartialIssue = true;

    @Builder.Default
    @Schema(
            description = "Cho phép đóng phần chưa được claim/issue còn lại của REQ-GI. Khi đóng, backend cập nhật lifecycle yêu cầu và giải phóng phần allocation không còn sử dụng. false: yêu cầu chỉ được đóng khi toàn bộ số lượng đã hoàn tất.",
            defaultValue = "true",
            example = "true"
    )
    boolean allowPartialRequestClose = true;

    @Builder.Default
    @Schema(
            description = "Chính sách khi số lượng GI muốn claim/issue vượt phần còn lại của yêu cầu. STRICT: từ chối ngay. ALLOW_WITH_APPROVAL: chỉ cho phép đi tiếp qua nhánh chênh lệch có phê duyệt; không tự động bỏ qua kiểm tra tồn kho hoặc tồn vị trí.",
            allowableValues = {"STRICT", "ALLOW_WITH_APPROVAL"},
            defaultValue = "STRICT",
            example = "STRICT"
    )
    String overIssuePolicy = ApplicationConstants.WmsOverIssuePolicy.STRICT.getCode();

}
