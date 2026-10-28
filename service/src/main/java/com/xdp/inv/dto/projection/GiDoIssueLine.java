package com.xdp.inv.dto.projection;

import java.math.BigDecimal;

/**
 * Ảnh cuối các dòng GI tham chiếu DO sau batch, gồm cả header mới chưa INSERT.
 * Item/Site/kho/vị trí là ID nội bộ Kho; refId/refCode trỏ dòng DO, quantity còn ở đơn vị nhập trên GI.
 */
public record GiDoIssueLine(Long id, Long itemId, Long siteId, Long warehouseId, Long locationId,
                            Long refId, String refCode, String refHeaderCode, String unit, BigDecimal quantity) {
}
