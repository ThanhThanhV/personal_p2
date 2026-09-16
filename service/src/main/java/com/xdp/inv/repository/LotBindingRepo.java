package com.xdp.inv.repository;

import com.xdp.inv.model.LotBinding;
import com.xdp.lib.repo.BaseRepo;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public interface LotBindingRepo extends BaseRepo<LotBinding, Long> {
    Optional<LotBinding> findByCompanyIdAndId(Long companyId, Long id);

    Optional<LotBinding> findByCompanyIdAndLotCatalogIdAndItemIdAndSiteIdAndWarehouseIdAndBindingLevelAndStatus(
            Long companyId,
            Long lotCatalogId,
            Long itemId,
            Long siteId,
            Long warehouseId,
            String bindingLevel,
            Integer status);

    /** Catalog đã từng được bind thì danh tính lô phải bất biến, kể cả binding đã ngừng hoạt động. */
    boolean existsByCompanyIdAndLotCatalogId(Long companyId, Long lotCatalogId);

    Optional<LotBinding> findByCompanyIdAndParentBindingIdAndLocationIdAndBindingLevelAndStatus(
            Long companyId, Long parentBindingId, Long locationId, String bindingLevel, Integer status);
}
