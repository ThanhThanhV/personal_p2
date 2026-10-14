package com.xdp.inv.repository;

import com.xdp.inv.dto.projection.ItemExpiryPolicyVersionProjection;
import com.xdp.inv.model.ItemExpiryPolicyHistory;
import com.xdp.lib.repo.BaseRepo;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Set;

/**
 * Persistence của lịch sử cấu hình HSD; writer nghiệp vụ chỉ thêm phiên bản mới.
 */
public interface ItemExpiryPolicyHistoryRepo extends BaseRepo<ItemExpiryPolicyHistory, Long> {

    /** Đọc phiên bản cuối theo batch và company; không bỏ history inactive khi khôi phục số phiên bản. */
    @Query("""
            SELECT h.itemId AS itemId,
                   MAX(h.policyVersion) AS policyVersion
            FROM ItemExpiryPolicyHistory h
            WHERE h.companyId = :companyId
              AND h.itemId IN :itemIds
            GROUP BY h.itemId
            """)
    List<ItemExpiryPolicyVersionProjection> findLatestVersions(
            @Param("companyId") Long companyId,
            @Param("itemIds") Set<Long> itemIds
    );
}
