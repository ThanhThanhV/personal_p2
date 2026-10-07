package com.xdp.inv.report.shift_handover.record;

import com.xdp.inv.report.shift_handover.dto.ShiftHandoverReportRow;
import com.xdp.inv.report.shift_handover.dto.ShiftHandoverReportTotal;

// Kết quả ánh xạ một dòng SQL: dòng chi tiết đi kèm tổng toàn tập trước phân trang.
// row=null khi LEFT JOIN trang rỗng; totalElements và totals vẫn có dữ liệu.
public record ShiftHandoverReportMetadata(
        ShiftHandoverReportRow row,
        long totalElements,
        ShiftHandoverReportTotal totals
) {}
