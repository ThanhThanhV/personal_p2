package com.xdp.inv.dto.projection;

import java.math.BigDecimal;

/** Phiếu đang giữ bucket để giải thích lỗi thiếu tồn; tên SO/DO được nạp batch theo headerId, không query từng dòng. */
public record GiDoHoldDetail(Long itemWarehouseId, String type, Long headerId, BigDecimal remainingQuantity,
                             String issueCode, String requestCode) {
}
