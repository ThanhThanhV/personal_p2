package com.xdp.inv.repository;

import com.xdp.inv.model.ItemSite;
import com.xdp.lib.repo.BaseRepo;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;

@Repository
public interface ItemSiteRepo extends BaseRepo<ItemSite, Long> {

    /** Giai đoạn 2: bản cũ JOIN danh mục, lưu để đối chiếu khi chuyển sang MD.
    @Query("SELECT itemSite FROM ItemSite itemSite JOIN Site site ON site.id = itemSite.siteId JOIN Item item ON item.id = itemSite.itemId WHERE itemSite.companyId = :companyId AND site.code = :siteCode AND item.code = :itemCode")
    Optional<ItemSite> findByCompanyIdAndSiteCodeAndItemCode(@Param("companyId") Long companyId,
                                                             @Param("siteCode") String siteCode,
                                                             @Param("itemCode") String itemCode);
     */


    /** Giai đoạn 2: bản cũ JOIN danh mục, lưu để đối chiếu khi chuyển sang MD.
    @Query("SELECT itemSite FROM ItemSite itemSite JOIN Site site ON site.id = itemSite.siteId JOIN Item item ON item.id = itemSite.itemId WHERE itemSite.companyId = :companyId AND site.code = :siteCode AND item.code = :itemCode AND itemSite.unit = :unit")
    Optional<ItemSite> findByCompanyIdAndSiteCodeAndItemCodeAndUnit(@Param("companyId") Long companyId,
                                                                    @Param("siteCode") String siteCode,
                                                                    @Param("itemCode") String itemCode,
                                                                    @Param("unit") String unit);
     */


    Optional<ItemSite> findByCompanyIdAndSiteIdAndItemIdAndUnit(
            Long companyId, Long siteId, Long itemId, String unit);

    /** Giai đoạn 2: bản cũ JOIN danh mục, lưu để đối chiếu khi chuyển sang MD.
    @Query("SELECT itemSite FROM ItemSite itemSite JOIN Site site ON site.id = itemSite.siteId WHERE itemSite.companyId = :companyId AND site.code = :siteCode")
    List<ItemSite> findByCompanyIdAndSiteCode(@Param("companyId") Long companyId, @Param("siteCode") String siteCode);
     */


    /** Giai đoạn 2: bản cũ JOIN danh mục, lưu để đối chiếu khi chuyển sang MD.
    @Query("""
            SELECT is
            FROM ItemSite is
            JOIN Site site ON site.id = is.siteId
            JOIN Item item ON item.id = is.itemId
            WHERE is.companyId = :cid
              AND ('#' IN :siteCodes OR site.code IN :siteCodes)
              AND (item.code IN :itemCodes)
              AND is.status = 1
            """)
    Stream<ItemSite> getItemSitesBy(
            @Param("cid") Long cid,
            @Param("siteCodes") Set<String> siteCodes,
            @Param("itemCodes") Set<String> itemCodes
    );
     */


    Stream<ItemSite> findByCompanyIdAndItemIdInAndSiteIdIn(
            Long companyId, Set<Long> itemIds, Set<Long> siteIds
    );

    /** Giai đoạn 2: bản cũ JOIN danh mục, lưu để đối chiếu khi chuyển sang MD.
    @Query("""
            SELECT NEW com.xdp.scm_inv.sdk.dto.ItemSiteDTO(
                    is.id, is.siteId, is.itemId, site.code, i.code, i.name, is.type, is.unit,
                    is.available, is.lastCost, is.averageCost, is.standardCost, is.unitCost, is.description,
                    i.goodsGroupId, i.goodsTypeId,
                    is.companyId, is.createDate, is.createBy, is.modifiedDate,
                    is.updateBy, is.version, is.status
                )
            FROM ItemSite is
            LEFT JOIN Item i ON i.id = is.itemId AND i.companyId = is.companyId
            LEFT JOIN Site site ON site.id = is.siteId AND site.companyId = is.companyId
            WHERE is.companyId   = :companyId
              AND ('#' IN :siteCodes       OR site.code IN :siteCodes)
              AND ('#' IN :itemCodes       OR i.code IN :itemCodes)
              AND (-1L IN :siteIds         OR is.siteId IN :siteIds)
              AND (-1L IN :itemIds         OR is.itemId IN :itemIds)
              AND (-1L IN :goodsGroupIds OR i.goodsGroupId  IN :goodsGroupIds)
              AND (-1L IN :goodsTypeIds  OR i.goodsTypeId   IN :goodsTypeIds)
              AND is.status = 1
            """)
    Stream<ItemSiteDTO> getItemSiteDTOsBy(
            @Param("companyId") Long companyId,
            @Param("siteCodes") Set<String> siteCodes,
            @Param("itemCodes") Set<String> itemCodes,
            @Param("siteIds") Set<Long> siteIds,
            @Param("itemIds") Set<Long> itemIds,
            @Param("goodsGroupIds") Set<Long> goodsGroupIds,
            @Param("goodsTypeIds") Set<Long> goodsTypeIds
    );
     */



    // Danh mục được resolve ở service; repo chỉ đọc số dư theo khóa ID của Kho.
    Optional<ItemSite> findByCompanyIdAndSiteIdAndItemId(Long companyId, Long siteId, Long itemId);

    List<ItemSite> findByCompanyIdAndSiteId(Long companyId, Long siteId);

    @Query("""
            SELECT stock
            FROM ItemSite stock
            WHERE stock.companyId = :companyId AND stock.status = 1
              AND (:filterSites = false OR stock.siteId IN :siteIds)
              AND (:filterItems = false OR stock.itemId IN :itemIds)
            """)
    Stream<ItemSite> streamByCatalogIds(
            @Param("companyId") Long companyId,
            @Param("filterSites") boolean filterSites, @Param("siteIds") Set<Long> siteIds,
            @Param("filterItems") boolean filterItems, @Param("itemIds") Set<Long> itemIds);
}
