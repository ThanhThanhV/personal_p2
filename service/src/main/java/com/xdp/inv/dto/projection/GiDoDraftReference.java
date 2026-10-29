package com.xdp.inv.dto.projection;

import java.math.BigDecimal;

/** Dòng GI nháp/chờ duyệt khác gửi kèm sang SO khi kiểm ref_usage; quantity/unit giữ đúng đơn vị giao dịch. */
public record GiDoDraftReference(Long id, String headerCode, Long refId, String refHeaderCode,
                                 BigDecimal quantity, String unit) {
}
