package com.xdp.inv.repository;

import com.xdp.inv.model.ItemSite;
import com.xdp.lib.repo.BaseRepo;
import com.xdp.scm_inv.sdk.dto.ItemSiteDTO;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;

@Repository
public interface ItemSiteRepo extends BaseRepo<ItemSite, Long> {

    @Query("SELECT itemSite FROM ItemSite itemSite WHERE itemSite.companyId = :companyId AND itemSite.siteCode = :siteCode AND itemSite.itemCode = :itemCode")
    Optional<ItemSite> findByCompanyIdAndSiteCodeAndItemCode(@Param("companyId") Long companyId,
                                                             @Param("siteCode") String siteCode,
                                                             @Param("itemCode") String itemCode);

    @Query("SELECT itemSite FROM ItemSite itemSite WHERE itemSite.companyId = :companyId AND itemSite.siteCode = :siteCode AND itemSite.itemCode = :itemCode AND itemSite.unit = :unit")
    Optional<ItemSite> findByCompanyIdAndSiteCodeAndItemCodeAndUnit(@Param("companyId") Long companyId,
                                                                    @Param("siteCode") String siteCode,
                                                                    @Param("itemCode") String itemCode,
                                                                    @Param("unit") String unit);

    @Query("SELECT itemSite FROM ItemSite itemSite WHERE itemSite.companyId = :companyId AND itemSite.siteCode = :siteCode")
    List<ItemSite> findByCompanyIdAndSiteCode(@Param("companyId") Long companyId, @Param("siteCode") String siteCode);

    @Query("""
            SELECT is
            FROM ItemSite is
            WHERE is.companyId = :cid
              AND ('#' IN :siteCodes OR is.siteCode IN :siteCodes)
              AND (is.itemCode IN :itemCodes)
              AND is.status = 1
            """)
    Stream<ItemSite> getItemSitesBy(
            @Param("cid") Long cid,
            @Param("siteCodes") Set<String> siteCodes,
            @Param("itemCodes") Set<String> itemCodes
    );

    @Query("""
            SELECT NEW com.xdp.scm_inv.sdk.dto.ItemSiteDTO(
                    is.id, is.siteCode, is.itemCode, i.name, is.type, is.unit,
                    is.available, is.lastCost, is.averageCost, is.standardCost, is.unitCost, is.description,
                    i.goodsGroupId, i.goodsTypeId,
                    is.companyId, is.createDate, is.createBy, is.modifiedDate,
                    is.updateBy, is.version, is.status
                )
            FROM ItemSite is
            LEFT JOIN Item i ON i.code = is.itemCode AND i.companyId = is.companyId
            WHERE is.companyId   = :companyId
              AND ('#' IN :siteCodes       OR is.siteCode       IN :siteCodes)
              AND ('#' IN :itemCodes       OR is.itemCode       IN :itemCodes)
              AND (-1L IN :goodsGroupIds OR i.goodsGroupId  IN :goodsGroupIds)
              AND (-1L IN :goodsTypeIds  OR i.goodsTypeId   IN :goodsTypeIds)
              AND is.status = 1
            """)
    Stream<ItemSiteDTO> getItemSiteDTOsBy(
            @Param("companyId") Long companyId,
            @Param("siteCodes") Set<String> siteCodes,
            @Param("itemCodes") Set<String> itemCodes,
            @Param("goodsGroupIds") Set<Long> goodsGroupIds,
            @Param("goodsTypeIds") Set<Long> goodsTypeIds
    );

}
