package com.xdp.inv.report.shift_handover.record;

import com.xdp.inv.report.shift_handover.dto.ShiftHandoverReportRow;
import com.xdp.inv.report.shift_handover.dto.ShiftHandoverReportTotal;

import java.util.List;

// Dữ liệu repository chuyển cho service, chưa bổ sung tên danh mục hoặc làm tròn.
// Ví dụ trang vượt kết quả: rows rỗng nhưng tổng và số dòng toàn tập vẫn giữ nguyên.
public record ShiftHandoverReportDataset(
        List<ShiftHandoverReportRow> rows,
        long totalElements,
        ShiftHandoverReportTotal totals
) {}
