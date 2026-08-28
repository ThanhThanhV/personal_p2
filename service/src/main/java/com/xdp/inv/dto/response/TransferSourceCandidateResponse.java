package com.xdp.inv.dto.response;

/** Projection nhẹ dùng để tìm các tổ hợp nguồn trước khi dựng chi tiết tồn. */
public interface TransferSourceCandidateResponse {

    Long getItemId();

    Long getWarehouseId();

    Long getLocationId();
}
