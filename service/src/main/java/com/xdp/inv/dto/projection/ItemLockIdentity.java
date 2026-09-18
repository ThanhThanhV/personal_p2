package com.xdp.inv.dto.projection;

/** ID/code phục vụ dựng Redis key; không nạp entity Item trước khi lấy khóa. */
public interface ItemLockIdentity {

    Long getId();

    String getCode();
}