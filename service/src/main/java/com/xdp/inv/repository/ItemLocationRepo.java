package com.xdp.inv.repository;

import com.xdp.inv.model.ItemLocation;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.Collection;
import java.util.stream.Stream;

@Repository
public interface ItemLocationRepo extends JpaRepository<ItemLocation, Long> {

    Optional<ItemLocation> findByCompanyIdAndSiteIdAndWarehouseIdAndLocationIdAndItemIdAndLotId(
            Long companyId, Long siteId, Long warehouseId, Long locationId, Long itemId, Long lotId
    );

    Optional<ItemLocation> findByCompanyIdAndSiteIdAndWarehouseIdAndLocationIdAndItemId(
            Long companyId, Long siteId, Long warehouseId, Long locationId, Long itemId
    );

    List<ItemLocation> findByCompanyIdAndLocationId(Long companyId, Long locationId);
    
    List<ItemLocation> findByCompanyIdAndWarehouseIdAndLocationIdIn(Long companyId, Long warehouseId, List<Long> locationIds);

    List<ItemLocation> findAllByCompanyIdAndSiteIdInAndWarehouseIdInAndLocationIdInAndItemIdIn(
            Long companyId, Collection<Long> siteIds, Collection<Long> warehouseIds,
            Collection<Long> locationIds, Collection<Long> itemIds
    );

    Stream<ItemLocation> streamAllByCompanyIdAndSiteIdInAndWarehouseIdInAndLocationIdInAndItemIdIn(
            Long companyId, Collection<Long> siteIds, Collection<Long> warehouseIds,
            Collection<Long> locationIds, Collection<Long> itemIds
    );

    /**
     * Load physical picking candidates without constraining the location.
     * The current location in {@code item_location} is authoritative after put-away;
     * the location carried by the original GR/GI transaction may be stale.
     */
    Stream<ItemLocation> streamAllByCompanyIdAndSiteIdInAndWarehouseIdInAndItemIdIn(
            Long companyId, Collection<Long> siteIds, Collection<Long> warehouseIds,
            Collection<Long> itemIds
    );
}
