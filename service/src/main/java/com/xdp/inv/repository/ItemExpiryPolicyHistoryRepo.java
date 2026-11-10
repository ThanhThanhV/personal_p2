package com.xdp.inv.repository;

import com.xdp.inv.dto.projection.ItemExpiryPolicyVersionProjection;
import com.xdp.inv.model.ItemExpiryPolicyHistory;
import com.xdp.lib.repo.BaseRepo;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Set;

// Persistence của lịch sử cấu hình HSD; writer nghiệp vụ chỉ thêm phiên bản mới.
// Danh mục do MD sở hữu; giữ query legacy cho đến khi hoàn tất chuyển luồng và báo cáo.
@Deprecated(forRemoval = true)
public interface ItemExpiryPolicyHistoryRepo extends BaseRepo<ItemExpiryPolicyHistory, Long> {

    // Xác minh snapshot GR-PO bằng lịch sử Inventory; caller chia chunk trước khi query.
    @Query("""
            SELECT h
            FROM ItemExpiryPolicyHistory h
            WHERE h.companyId = :companyId
              AND h.itemId IN :itemIds
              AND h.policyVersion IN :versions
            """)
    List<ItemExpiryPolicyHistory> findPolicies(
            @Param("companyId") Long companyId,
            @Param("itemIds") Set<Long> itemIds,
            @Param("versions") Set<Long> versions
    );

    // Nạp bản cuối theo company và tập Item; giữ cả inactive để không tái sử dụng số phiên bản.
    @Query("""
            SELECT h
            FROM ItemExpiryPolicyHistory h
            WHERE h.companyId = :companyId
              AND h.itemId IN :itemIds
              AND h.policyVersion = (
                  SELECT MAX(previous.policyVersion)
                  FROM ItemExpiryPolicyHistory previous
                  WHERE previous.companyId = h.companyId
                    AND previous.itemId = h.itemId
              )
            """)
    List<ItemExpiryPolicyHistory> findLatestPolicies(
            @Param("companyId") Long companyId,
            @Param("itemIds") Set<Long> itemIds
    );

    // Đọc phiên bản cuối theo batch và company; không bỏ history inactive khi khôi phục số phiên bản.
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
