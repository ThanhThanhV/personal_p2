package com.xdp.inv.report.repository.base;

import java.util.List;

public record ReportPage<T>(List<T> records, long totalRecords) {
}
