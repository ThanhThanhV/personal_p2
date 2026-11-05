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
        description = """
                Cấu hình chính sách WMS theo tenant và khoảng hiệu lực.

                Ba nhóm cấu hình:
                1. Bật/tắt tầng nghiệp vụ: request planning, allocation và warehouse logistics.
                2. Cách vận hành task: tự động/thủ công tạo Put-away, Picking và cách xử lý vị trí khi Picking.
                3. Chính sách chênh lệch: xuất một phần, đóng phần còn lại và vượt yêu cầu.

                Mỗi yêu cầu/chứng từ sẽ chụp snapshot cấu hình khi bắt đầu quy trình. Vì vậy thay đổi
                profile sau này chỉ áp dụng cho nghiệp vụ mới, không làm đổi cách xử lý của chứng từ
                đang chạy. Profile có version phải có effectiveFrom; effectiveTo=null nghĩa là hiệu
                lực không thời hạn. Các khoảng hiệu lực trong cùng tenant không được chồng lấn.
                """
)
public class TenantWmsConfig {

    @Schema(
            title = "ID bản ghi cấu hình trong bảng config",
            description = "ID khóa chính của profile cấu hình trong bảng config",
            example = "123456789"
    )
    Long id;

    @Schema(
            title = "Tenant sở hữu cấu hình",
            description = "ID công ty/tenant sở hữu cấu hình. Giá trị thực tế được backend lấy từ header cid; client không được dùng field này để ghi cấu hình cho tenant khác.",
            example = "1",
            accessMode = Schema.AccessMode.READ_ONLY
    )
    Long companyId;

    @Schema(
            title = "Phiên bản cấu hình",
            description = """
                    Mã phiên bản nghiệp vụ duy nhất trong tenant, dùng để truy vết cấu hình nào đã
                    được snapshot trên yêu cầu/chứng từ. Khi quản lý cấu hình theo thời gian, version
                    và effectiveFrom bắt buộc truyền cùng nhau. Nên dùng mã có ý nghĩa như WMS-2027
                    thay vì số thứ tự khó truy vết.
                    """,
            example = "WMS-2027"
    )
    String version;

    @Schema(
            title = "Bắt đầu hiệu lực",
            description = """
                    Thời điểm cấu hình bắt đầu có hiệu lực, tính cả thời điểm này (inclusive).
                    Backend chọn profile thỏa effectiveFrom <= thời điểm nghiệp vụ và thời điểm
                    nghiệp vụ < effectiveTo nếu effectiveTo có giá trị.
                    """,
            example = "2027-01-01T00:00:00+07:00"
    )
    Instant effectiveFrom;

    @Schema(
            title = "Kết thúc hiệu lực",
            description = """
                    Thời điểm kết thúc hiệu lực, không tính thời điểm này (exclusive).
                    null nghĩa là profile có hiệu lực vĩnh viễn/không thời hạn. Muốn thêm profile
                    tương lai, cần đóng profile hiện tại bằng effectiveTo phù hợp để hai khoảng
                    không chồng lấn.
                    """,
            example = "2028-01-01T00:00:00+07:00",
            nullable = true
    )
    Instant effectiveTo;

    @Builder.Default
    @Schema(
            title = "Bật yêu cầu kho",
            description = """
                    Bật tầng lập kế hoạch REQ-GR/REQ-GI.
                    false: GR/GI có thể được tạo trực tiếp, không bắt buộc tham chiếu WMS Request.
                    true: cho phép dùng request để theo dõi requested, claimed, picked/issued và phần
                    còn lại. Phiếu có requestSourceType=WMS_REQUEST chỉ hợp lệ khi chính sách này bật.
                    Field này không tự động bắt mọi phiếu DIRECT phải sinh request.
                    """,
            defaultValue = "false",
            example = "true"
    )
    boolean enableRequestPlanning = false;

    @Builder.Default
    @Schema(
            title = "Bật giữ hàng",
            description = """
                    Bật giữ/phân bổ tồn cho yêu cầu xuất kho REQ-GI.
                    Khi bật, request có thể reserve tồn; GI tham chiếu sẽ claim phần đã giữ, không giữ
                    lần hai. Hủy/từ chối/đóng phần còn lại phải giải phóng allocation chưa sử dụng.
                    Allocation là cam kết tồn cấp nghiệp vụ, không thay thế bước Picking kiểm tra lô,
                    vị trí thực tế và số lượng khả dụng trong item_location.
                    """,
            defaultValue = "false",
            example = "true"
    )
    boolean enableAllocation = false;

    @Builder.Default
    @Schema(
            title = "Bật WMS theo vị trí",
            description = """
                    Bật tầng vận hành kho theo vị trí (Layer 2): Put-away, Picking, item_location và
                    item_location_history.
                    false: GR/GI xử lý tồn cấp kho theo luồng Inventory Core, không bắt buộc task vị trí.
                    true: chứng từ được execution policy xác định LOCAL_WMS phải hoàn thành task vị trí
                    tương ứng. Các field putAwayCreationMode, pickingCreationMode và pickingLocationMode
                    chỉ có ý nghĩa vận hành đầy đủ khi field này bật.
                    """,
            defaultValue = "false",
            example = "true"
    )
    boolean enableWarehouseLogistics = false;

    @Builder.Default
    @Schema(
            title = "Cách tạo Put-away",
            description = """
                    Quyết định ai tạo task cất hàng sau khi GR đủ điều kiện.
                    AUTO_CREATE: backend tự sinh Put-away từ các dòng GR cần cất.
                    MANUAL: GR chưa xử lý hết xuất hiện trong danh sách nguồn; người dùng chọn các dòng
                    và số lượng rồi tạo task trên màn hình Put-away.
                    Chế độ này không thay đổi nguyên tắc: Put-away cập nhật vị trí vật lý và không nhập
                    kho cấp warehouse lần thứ hai.
                    """,
            allowableValues = {"AUTO_CREATE", "MANUAL_CREATE"},
            defaultValue = "AUTO_CREATE",
            example = "AUTO_CREATE"
    )
    String putAwayCreationMode = ApplicationConstants.PutAwayCreationMode.AUTO_CREATE.getCode();

    @Builder.Default
    @Schema(
            title = "Cách tạo Picking",
            description = """
                    Quyết định ai tạo task lấy hàng từ yêu cầu xuất kho REQ-GI đã duyệt.
                    AUTO_CREATE: sau khi transaction duyệt REQ-GI commit thành công, backend tự sinh
                    Picking từ allocation của request và item_location; không chờ GI tồn tại.
                    MANUAL_CREATE: người dùng chủ động gọi API sinh Picking từ REQ-GI. Không body nghĩa
                    backend tự chia vị trí; lines[] nghĩa người dùng chọn vị trí/lô/số lượng.
                    GI được tạo sau Picking và chỉ claim lượng picked-not-issued; gửi duyệt, duyệt hoặc
                    post GI không tự sinh Picking ngược lại.
                    """,
            allowableValues = {"AUTO_CREATE", "MANUAL_CREATE"},
            defaultValue = "AUTO_CREATE",
            example = "MANUAL_CREATE"
    )
    String pickingCreationMode = ApplicationConstants.PutAwayCreationMode.AUTO_CREATE.getCode();

    @Builder.Default
    @Schema(
            title = "Cách tạo Transfer task",
            description = """
                    Quyết định cách sinh tác vụ điều chuyển sau khi chứng từ TRN được phê duyệt và release cho WMS.
                    AUTO_CREATE: backend tự sinh task từ từng cặp LotTransaction SOURCE/TARGET.
                    MANUAL: TRN đã release xuất hiện để người dùng chủ động gọi API tạo task.
                    Dù ở chế độ nào, TRN WMS chỉ được post khi toàn bộ số lượng task đã thực hiện đủ.
                    """,
            allowableValues = {"AUTO_CREATE", "MANUAL_CREATE"},
            defaultValue = "AUTO_CREATE",
            example = "AUTO_CREATE"
    )
    String transferCreationMode =
            ApplicationConstants.PutAwayCreationMode.AUTO_CREATE.getCode();

    @Builder.Default
    @Schema(
            title = "Cách xử lý vị trí khi Picking",
            description = """
                    Quyết định thời điểm và vị trí ghi giảm tồn vật lý.
                    CONFIRM_ONLY: nhân viên quét/xác nhận nguồn, lô và lượng thực lấy; task lưu execution
                    nhưng chưa chuyển hàng sang staging. Tồn nguồn được giảm theo bước ghi sổ GI.
                    MOVE_TO_STAGING: xác nhận Picking chuyển hàng từ nguồn sang staging/outbound ngay;
                    GI ghi sổ giảm tồn staging. Khi hủy theo luồng hỗ trợ, backend put-back hàng về nguồn.
                    MOVE_TO_STAGING yêu cầu cấu hình và dữ liệu vị trí đích hợp lệ; CONFIRM_ONLY có thể
                    để trống toLocationCode.
                    """,
            allowableValues = {"CONFIRM_ONLY", "MOVE_TO_STAGING"},
            defaultValue = "CONFIRM_ONLY",
            example = "CONFIRM_ONLY"
    )
    String pickingLocationMode = ApplicationConstants.PickingLocationMode.CONFIRM_ONLY.getCode();

    @Builder.Default
    @Schema(
            title = "Cho phép xuất một phần",
            description = """
                    Cho phép ghi nhận và xử lý trường hợp lượng thực lấy/xuất nhỏ hơn lượng kế hoạch.
                    true không có nghĩa workflow được tự bỏ qua phần thiếu: GI WMS chỉ tự post khi các
                    transaction thuộc chính GI đã đủ điều kiện Picking. Muốn kết thúc với lượng thực tế
                    thấp hơn phải đi qua quyết định partial/variance rõ ràng để giữ audit và điều chỉnh
                    phần còn lại.
                    """,
            defaultValue = "true",
            example = "true"
    )
    boolean allowPartialIssue = true;

    @Builder.Default
    @Schema(
            title = "Cho phép đóng phần còn lại",
            description = """
                    Cho phép đóng phần REQ-GI còn lại chưa claim/issue.
                    true: người có quyền có thể kết thúc request một phần; backend cập nhật lifecycle,
                    lưu lý do/audit và giải phóng allocation không còn sử dụng.
                    false: request chỉ kết thúc bình thường khi toàn bộ số lượng đã hoàn tất; không được
                    dùng thao tác đóng một phần để né kiểm tra fulfillment.
                    """,
            defaultValue = "true",
            example = "true"
    )
    boolean allowPartialRequestClose = true;

    @Builder.Default
    @Schema(
            title = "Chính sách xuất vượt yêu cầu",
            description = """
                    Chính sách khi GI muốn claim/issue vượt số lượng còn lại của request.
                    STRICT: từ chối ngay và yêu cầu người dùng điều chỉnh chứng từ.
                    ALLOW_WITH_APPROVAL: tạo/đi qua nhánh chênh lệch cần phê duyệt trước khi được tiếp tục.
                    Cả hai chế độ vẫn kiểm tra tồn cấp kho, lô và tồn vật lý theo vị trí; cấu hình này
                    không cho phép xuất âm hoặc tự bỏ qua kiểm tra tồn.
                    """,
            allowableValues = {"STRICT", "ALLOW_WITH_APPROVAL"},
            defaultValue = "STRICT",
            example = "STRICT"
    )
    String overIssuePolicy = ApplicationConstants.WmsOverIssuePolicy.STRICT.getCode();

}
