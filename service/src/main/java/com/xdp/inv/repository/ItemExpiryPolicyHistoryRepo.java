package com.xdp.inv.repository;

import com.xdp.inv.model.ItemExpiryPolicyHistory;
import com.xdp.lib.repo.BaseRepo;

/**
 * Persistence của lịch sử cấu hình HSD; writer nghiệp vụ chỉ thêm phiên bản mới.
 */
public interface ItemExpiryPolicyHistoryRepo extends BaseRepo<ItemExpiryPolicyHistory, Long> {
}
