package com.xdp.inv.repository;

import com.xdp.inv.model.ItemWareHouse;
import com.xdp.lib.repo.BaseRepo;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.Set;

@Repository
public interface ItemWarehouseRepo extends BaseRepo<ItemWareHouse, Long> {

    @Query("SELECT iw FROM ItemWareHouse iw WHERE iw.companyId = :companyId AND iw.siteId = :siteId AND iw.warehouseId = :warehouseId AND iw.itemId = :itemId AND iw.unit = :unit AND iw.type = :type")
    Optional<ItemWareHouse> findByCompanyIdAndSiteIdAndWarehouseIdAndItemIdAndUnitAndType(@Param("companyId") Long companyId,
                                                                                          @Param("siteId") Long siteId,
                                                                                          @Param("warehouseId") Long warehouseId,
                                                                                          @Param("itemId") Long itemId,
                                                                                          @Param("unit") String unit,
                                                                                          @Param("type") String type);

    @Query("SELECT iw FROM ItemWareHouse iw WHERE iw.companyId = :companyId AND iw.siteId = :siteId AND iw.warehouseId = :warehouseId AND iw.itemId = :itemId AND iw.unit = :unit")
    List<ItemWareHouse> findByCompanyIdAndSiteIdAndWarehouseIdAndItemIdAndUnit(@Param("companyId") Long companyId,
                                                                               @Param("siteId") Long siteId,
                                                                               @Param("warehouseId") Long warehouseId,
                                                                               @Param("itemId") Long itemId,
                                                                               @Param("unit") String unit);

    @Query("""
            SELECT iw
            FROM ItemWareHouse iw
            WHERE iw.companyId   = :companyId
              AND (iw.siteId IN :siteIds)
              AND (iw.warehouseId IN :warehouseIds)
              AND (iw.itemId IN :itemIds)
              AND (iw.unit IN :units)
              AND (iw.status = 1)
            """)
    List<ItemWareHouse> getItemWareHouseBy(
            @Param("companyId") Long companyId,
            @Param("siteIds") Set<Long> siteIds,
            @Param("warehouseIds") Set<Long> warehouseIds,
            @Param("itemIds") Set<Long> itemIds,
            @Param("units") Set<String> units
    );

}