package com.xdp.inv.dto.request;

// import com.fasterxml.jackson.annotation.JsonFormat;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.*;
import lombok.experimental.FieldDefaults;

import java.time.Instant;
import java.util.Map;
import java.util.Set;

/**
 * Đầu phiếu kiểm kê; phạm vi nhà máy/kho/vị trí được đối chiếu lại khi lưu và gửi duyệt.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
@Schema(description = "Đầu phiếu kiểm kê. Chi tiết chỉ một hàng/nhà máy/kho/vị trí, kể cả khác lô. "
        + "Cấu hình cấp giá phải hợp lệ và khớp dữ liệu tồn trước lưu/gửi duyệt.")
public class InvAuditRequest {

    @Schema(description = "Mã định danh (ID)")
    Long id;

    @Schema(description = "Mã đối tượng / Mã giao dịch")
    String code;

    @Schema(description = "Tên đối tượng")
    String name;

    @Schema(description = "ID kho hàng; ưu tiên ID, nếu gửi thêm mã thì phải khớp")
    Long warehouseId;

    @Schema(description = "ID vị trí kiểm kê; bắt buộc khi nhà máy dùng vị trí, phải là vị trí lá đúng kho và cấp kho")
    Long locationId;

    @Schema(description = "Mã vị trí kiểm kê; dùng khi thiếu ID, nếu gửi cả hai thì phải khớp")
    String locationCode;

    @Schema(description = "Mã kho hàng")
    String warehouseCode;

    @Schema(description = "ID nhà máy / chi nhánh; ưu tiên ID, nếu gửi thêm mã thì phải khớp")
    Long siteId;

    @Schema(description = "Mã nhà máy / chi nhánh")
    String siteCode;

    // Kỳ kiểm kê
    @Schema(description = "Kỳ kiểm kê")
    String period;

    // Ngày kiểm kê
    /*@JsonFormat(
            shape = JsonFormat.Shape.STRING,
            pattern = "yyyy-MM-dd'T'HH:mm:ssZ",
            timezone = "Asia/Ho_Chi_Minh"
    )*/
    @Schema(description = "Thời điểm bắt đầu phạm vi kiểm kê", format = "date-time")
    Instant fromDate;

    /*@JsonFormat(
            shape = JsonFormat.Shape.STRING,
            pattern = "yyyy-MM-dd'T'HH:mm:ssZ",
            timezone = "Asia/Ho_Chi_Minh"
    )*/
    @Schema(description = "Thời điểm kết thúc phạm vi kiểm kê", format = "date-time")
    Instant toDate;

    @Schema(description = "Mô tả / Ghi chú")
    String description;

    // Muc dich
    @Schema(description = "Mục đích kiểm kê", example = "Kiểm kê cuối tháng")
    String purpose;

    @Schema(description = "Trạng thái hoạt động (1: Hoạt động, 0: Ngừng hoạt động)")
    Integer status;

    // Nguoi phu trach
    @Schema(description = "ID người chịu trách nhiệm")
    String responsibleId;

    @Schema(description = "ID process instance")
    Long processInstanceId;

    @Schema(description = "Trạng thái xử lý")
    String state;

    // Structure : {role: ["uid":{"title":"","org":""}]
    @Schema(description = "Người tham gia theo vai trò, UID và metadata chức danh/đơn vị của workflow")
    Map<String, Map<String, Map<String, Object>>> involves;

}
