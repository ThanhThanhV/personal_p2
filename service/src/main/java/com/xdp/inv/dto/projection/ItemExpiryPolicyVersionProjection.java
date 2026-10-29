package com.xdp.inv.dto.projection;

/** Phiên bản HSD cuối cùng theo Item; phục hồi dữ liệu thiếu phiên bản mà không nạp toàn bộ history. */
public interface ItemExpiryPolicyVersionProjection {

    Long getItemId();

    Long getPolicyVersion();
}
