package com.xdp.inv.repository;

import com.xdp.inv.model.ItemSite;
import com.xdp.lib.repo.BaseRepo;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.Set;

@Repository
public interface ItemSiteRepo extends BaseRepo<ItemSite, Long> {

    @Query("SELECT itemSite FROM ItemSite itemSite WHERE itemSite.companyId = :companyId AND itemSite.siteId = :siteId AND itemSite.itemId = :itemId")
    Optional<ItemSite> findByCompanyIdAndSiteIdAndItemId(@Param("companyId") Long companyId,
                                                         @Param("siteId") Long siteId,
                                                         @Param("itemId") Long itemId);

    @Query("SELECT itemSite FROM ItemSite itemSite WHERE itemSite.companyId = :companyId AND itemSite.siteId = :siteId AND itemSite.itemId = :itemId AND itemSite.unit = :unit")
    Optional<ItemSite> findByCompanyIdAndSiteIdAndItemIdAndUnit(@Param("companyId") Long companyId,
                                                                @Param("siteId") Long siteId,
                                                                @Param("itemId") Long itemId,
                                                                @Param("unit") String unit);

    @Query("SELECT itemSite FROM ItemSite itemSite WHERE itemSite.companyId = :companyId AND itemSite.siteId = :siteId")
    List<ItemSite> findByCompanyIdAndSiteId(@Param("companyId") Long companyId, @Param("siteId") Long siteId);

    @Query("""
            SELECT is
            FROM ItemSite is
            WHERE is.companyId   = :companyId
              AND (is.siteId IN :siteIds)
              AND (is.itemId IN :itemIds)
              AND (is.unit IN :units)
              AND is.status = 1
            """)
    List<ItemSite> getItemSiteBy(
            @Param("companyId") Long companyId,
            @Param("siteIds") Set<Long> siteIds,
            @Param("itemIds") Set<Long> itemIds,
            @Param("units") Set<String> units
    );

}
