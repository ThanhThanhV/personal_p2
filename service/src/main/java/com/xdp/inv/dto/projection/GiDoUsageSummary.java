package com.xdp.inv.dto.projection;

import java.math.BigDecimal;

/** Tổng lượng các GI khác đã kéo cùng dòng DO, quy về đơn vị gốc để không cộng lẫn đơn vị nhập. */
public record GiDoUsageSummary(Long refId, String refCode, BigDecimal quantity) {
}
