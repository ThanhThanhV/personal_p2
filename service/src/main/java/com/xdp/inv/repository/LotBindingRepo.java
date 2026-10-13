package com.xdp.inv.repository;

import com.xdp.inv.model.LotBinding;
import com.xdp.lib.repo.BaseRepo;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Optional;
import java.util.Set;

@Repository
public interface LotBindingRepo extends BaseRepo<LotBinding, Long> {
    Optional<LotBinding> findByCompanyIdAndId(Long companyId, Long id);

    @Query("""
            SELECT b FROM LotBinding b
            WHERE b.companyId = :companyId AND b.lotCatalogId = :catalogId
              AND b.itemId = :itemId AND b.siteId = :siteId AND b.warehouseId = :warehouseId
              AND b.bindingLevel = :level AND b.status = 1 AND b.state = 'ACTIVE'
              AND ((:locationId IS NULL AND b.locationId IS NULL) OR b.locationId = :locationId)
            """)
    Optional<LotBinding> findExactActive(
            @Param("companyId") Long companyId, @Param("catalogId") Long catalogId,
            @Param("itemId") Long itemId, @Param("siteId") Long siteId,
            @Param("warehouseId") Long warehouseId, @Param("locationId") Long locationId,
            @Param("level") String level);

    /**
     * Catalog đã từng được bind thì danh tính lô phải bất biến, kể cả binding đã ngừng hoạt động.
     */
    boolean existsByCompanyIdAndLotCatalogId(Long companyId, Long lotCatalogId);

    /**
     * Tính cả binding đã ngừng hoạt động: lô từng dùng không được GR bổ sung lại ngày.
     */
    @Query("""
            SELECT DISTINCT b.lotCatalogId FROM LotBinding b
            WHERE b.companyId = :companyId AND b.lotCatalogId IN :catalogIds
            """)
    Set<Long> findUsedCatalogIds(@Param("companyId") Long companyId,
                                 @Param("catalogIds") Set<Long> catalogIds);

}
