package com.xdp.inv.repository;

import com.xdp.inv.dto.response.ItemWarehouseResponse;
import com.xdp.inv.model.ItemWarehouse;
import com.xdp.lib.repo.BaseRepo;
import com.xdp.scm_inv.sdk.dto.ItemWarehouseDTO;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;

@Repository
public interface ItemWarehouseRepo extends BaseRepo<ItemWarehouse, Long> {

    @Query("SELECT iw FROM ItemWarehouse iw WHERE iw.companyId = :companyId AND iw.siteId = :siteId AND " +
            "iw.warehouseId = :warehouseId AND iw.itemId = :itemId AND iw.unit = :unit")
    Optional<ItemWarehouse> findByCompanyIdAndSiteIdAndWarehouseIdAndItemIdAndUnit(@Param("companyId") Long companyId,
                                                                                   @Param("siteId") Long siteId,
                                                                                   @Param("warehouseId") Long warehouseId,
                                                                                   @Param("itemId") Long itemId,
                                                                                   @Param("unit") String unit);

    /*@Query("SELECT i.id as id, iw.available as available,i.unit as unit,i.code as code,i.name as name, i.pricingMethod as pricingMethod " +
            " FROM ItemWarehouse iw inner join Item i on i.id = iw.itemId " +
            " WHERE iw.companyId = :companyId AND iw.warehouseId = :warehouseId AND iw.itemId = :itemId ")
    Optional<ItemWarehouseResponse> getItemWareHouseBy(@Param("companyId") Long companyId,
                                                       @Param("warehouseId") Long warehouseId,
                                                       @Param("itemId") Long itemId);*/

    @Query(
            value = """
                    SELECT
                        i.id                 AS id,
                        SUM(iw.available)    AS available,
                        i.unit               AS unit,
                        i.code               AS code,
                        i.name               AS name,
                        i.pricing_method     AS pricingMethod
                    FROM {h-schema}item_warehouse iw
                    INNER JOIN {h-schema}item i ON i.id = iw.item_id
                    WHERE iw.company_id   = :cid
                      AND iw.warehouse_id = :warehouseId
                      AND iw.item_id      = :itemId
                    GROUP BY
                        i.id,
                        i.unit,
                        i.code,
                        i.name,
                        i.pricing_method
                    """,
            nativeQuery = true
    )
    Optional<ItemWarehouseResponse> getItemWareHouseBy(
            @Param("cid") Long cid,
            @Param("warehouseId") Long warehouseId,
            @Param("itemId") Long itemId
    );

    @Query(
            value = """
                    SELECT
                        i.id                 AS id,
                        SUM(iw.available)    AS available,
                        i.unit               AS unit,
                        i.code               AS code,
                        i.name               AS name,
                        i.pricing_method     AS pricingMethod
                    FROM {h-schema}item_warehouse iw
                    INNER JOIN {h-schema}item i ON i.id = iw.item_id
                    WHERE iw.company_id = :cid
                      AND (-1 = :warehouseId OR iw.warehouse_id = :warehouseId)
                      AND iw.location_id = :locationId
                      AND iw.item_id = :itemId
                    GROUP BY
                        i.id,
                        i.unit,
                        i.code,
                        i.name,
                        i.pricing_method
                    """,
            nativeQuery = true
    )
    Optional<ItemWarehouseResponse> getItemWareHouseBy(
            @Param("cid") Long cid,
            @Param("warehouseId") Long warehouseId,
            @Param("locationId") Long locationId,
            @Param("itemId") Long itemId
    );

    @Query("""
            SELECT iwh
            FROM ItemWarehouse iwh
            WHERE iwh.companyId   = :companyId
              AND (iwh.siteId IN :siteIds)
              AND (iwh.warehouseId IN :warehouseIds)
              AND (iwh.itemId IN :itemIds)
              AND (iwh.status = 1)
            """)
    Stream<ItemWarehouse> getItemWareHouseBy(
            @Param("companyId") Long companyId,
            @Param("siteIds") Set<Long> siteIds,
            @Param("warehouseIds") Set<Long> warehouseIds,
            @Param("itemIds") Set<Long> itemIds
    );

    @Query("""
            SELECT NEW com.xdp.scm_inv.sdk.dto.ItemWarehouseDTO(
                    iwh.id, iwh.warehouseId, iwh.locationId, iwh.locationType, iwh.siteId, iwh.itemId,
                    iwh.unit, iwh.available, iwh.onHand, iwh.allocated,
                    iwh.companyId, iwh.createDate, iwh.createBy, iwh.modifiedDate,
                    iwh.updateBy, iwh.version, iwh.status
                )
            FROM ItemWarehouse iwh
            WHERE iwh.companyId = :companyId
              AND (iwh.siteId IN :siteIds)
              AND (iwh.warehouseId IN :warehouseIds)
              AND (iwh.itemId IN :itemIds)
              AND (iwh.status = 1)
            """)
    Stream<ItemWarehouseDTO> getItemWareHouseDTOsBy(
            @Param("companyId") Long companyId,
            @Param("siteIds") Set<Long> siteIds,
            @Param("warehouseIds") Set<Long> warehouseIds,
            @Param("itemIds") Set<Long> itemIds
    );

    @Query("""
            SELECT NEW com.xdp.scm_inv.sdk.dto.ItemWarehouseDTO(
                    iwh.id, iwh.warehouseId, wh.code, wh.name,
                    iwh.locationId, lc.code, lc.type, lc.name,
                    iwh.siteId, st.code, st.name, iwh.itemId, it.code, it.name,
                    iwh.unit, iwh.available, iwh.onHand, it.minOnHand, it.maxOnHand, iwh.allocated,
                    iwh.companyId, iwh.createDate, iwh.createBy, iwh.modifiedDate,
                    iwh.updateBy, iwh.version, iwh.status
                )
            FROM ItemWarehouse iwh
                LEFT JOIN Item it ON it.id = iwh.itemId
                LEFT JOIN Site st ON st.id = iwh.siteId
                LEFT JOIN Warehouse wh ON wh.id = iwh.warehouseId
                LEFT JOIN Warehouse lc ON lc.id = iwh.locationId
            WHERE iwh.companyId = :companyId
              AND (iwh.itemId = :itemId)
              AND (-1 = :status OR iwh.status = :status)
            """)
    Stream<ItemWarehouseDTO> getItemWareHouseDTOsBy(
            @Param("companyId") Long companyId,
            @Param("itemId") Long itemId,
            @Param("status") Integer status
    );

    @Query("""
            SELECT NEW com.xdp.scm_inv.sdk.dto.ItemWarehouseDTO(
                    iwh.id, iwh.warehouseId, wh.code, wh.name,
                    iwh.locationId, lc.code, lc.type, lc.name,
                    iwh.siteId, st.code, st.name, iwh.itemId, it.code, it.name,
                    iwh.unit, iwh.available, iwh.onHand, it.minOnHand, it.maxOnHand, iwh.allocated,
                    iwh.companyId, iwh.createDate, iwh.createBy, iwh.modifiedDate,
                    iwh.updateBy, iwh.version, iwh.status
                )
            FROM ItemWarehouse iwh
                LEFT JOIN Item it ON it.id = iwh.itemId
                LEFT JOIN Site st ON st.id = iwh.siteId
                LEFT JOIN Warehouse wh ON wh.id = iwh.warehouseId
                LEFT JOIN Warehouse lc ON lc.id = iwh.locationId
            WHERE iwh.companyId = :companyId
              AND (iwh.itemId IN :itemIds)
              AND (iwh.status = 1)
            """)
    Stream<ItemWarehouseDTO> getItemWareHouseDTOsBy(
            @Param("companyId") Long companyId,
            @Param("itemIds") Set<Long> itemIds
    );

}