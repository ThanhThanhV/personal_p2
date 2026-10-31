package com.xdp.inv.migrate.dto.syncaudit;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDate;
import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "Tra soát log đa nghiệp vụ. Không lọc status vì log lỗi thường có status=0.")
public class SyncAuditSearchRequest {

    @Schema(description = "Tối đa 500 mã log hoặc mã phiếu; kiểm kê nhận cả ID và mã phiếu. Bắt buộc ở history.")
    private List<String> codes;

    @Schema(description = "Loại log bất kỳ, tối đa 50; GR_PO được quy về GR-PO. Bỏ trống để xem mọi loại.",
            example = "[\"GR-PO\",\"AUDIT\",\"SYNC_ERP_GL\"]")
    private List<String> types;

    @Schema(description = "Tìm chứa chuỗi nguyên văn trong mã log hoặc mã phiếu; không phải mẫu LIKE.")
    private String keyword;

    @Schema(description = "SUCCESS, APPROVED, ERROR, FAILED, INIT, UNKNOWN. Lọc sau khi chọn lượt mới nhất.")
    private List<String> states;

    @Schema(description = "Từ ngày tạo log, múi giờ Asia/Ho_Chi_Minh, bao gồm ngày này.", example = "2026-10-01")
    private LocalDate fromDate;

    @Schema(description = "Đến hết ngày tạo log. Search không lấy lại log cũ khi lượt mới nhất ngoài khoảng ngày.",
            example = "2026-10-31")
    private LocalDate toDate;

    @Builder.Default
    @Schema(description = "Trang bắt đầu từ 0.", defaultValue = "0", minimum = "0")
    private Integer page = 0;

    @Builder.Default
    @Schema(description = "Số dòng mỗi trang, 1–500.", defaultValue = "50", minimum = "1", maximum = "500")
    private Integer size = 50;
}
