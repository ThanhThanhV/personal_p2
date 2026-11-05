package com.xdp.inv.repository;

import com.xdp.inv.dto.response.PathResponse;
import com.xdp.inv.dto.response.WarehouseResponse;
import com.xdp.inv.model.WarehouseLocation;
import com.xdp.lib.repo.BaseRepo;
import com.xdp.md.sdk.dto.WarehouseLocationDTO;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;

@Repository
@Deprecated(forRemoval = true)
public interface WarehouseLocationRepo extends BaseRepo<WarehouseLocation, Long> {

    Optional<WarehouseLocation> findByCompanyIdAndCode(Long cid, String code);

    Optional<WarehouseLocation> findByCompanyIdAndId(Long cid, Long id);

    Stream<WarehouseLocation> findByCompanyIdAndIdIn(Long cid, Set<Long> ids);

    Stream<WarehouseLocation> findByCompanyIdAndCodeIn(Long companyId, Set<String> codes);

    Stream<WarehouseLocation> streamAllByCompanyIdAndIdIn(Long companyId, Set<Long> ids);

    List<WarehouseLocation> findAllByCompanyIdAndCodeIn(Long companyId, Set<String> codes);

    List<WarehouseLocation> findAllByIdInAndCompanyId(Set<Long> ids, Long companyId);

    // List<WarehouseLocation> findByCompanyIdAndCodeIn(Long companyId, Set<String> codes);

    List<WarehouseLocation> findByCompanyId(Long companyId);

    @Query("SELECT location FROM WarehouseLocation location JOIN Warehouse warehouse ON warehouse.id = location.warehouseId WHERE location.companyId = :cid AND warehouse.code = :warehouseCode")
    List<WarehouseLocation> findByCompanyIdAndWarehouseCode(@Param("cid") Long cid, @Param("warehouseCode") String warehouseCode);

    @Query("SELECT location FROM WarehouseLocation location JOIN Warehouse warehouse ON warehouse.id = location.warehouseId WHERE location.companyId = :companyId AND warehouse.code IN :warehouseCodes")
    List<WarehouseLocation> findByCompanyIdAndWarehouseCodeIn(@Param("companyId") Long companyId, @Param("warehouseCodes") Set<String> warehouseCodes);

    List<WarehouseLocation> findByCompanyIdAndWarehouseIdIn(Long companyId, Set<Long> warehouseIds);

    List<WarehouseLocation> findByCompanyIdAndParentId(Long companyId, Long parentId);

    boolean existsByCompanyIdAndParentId(Long companyId, Long parentId);

    List<WarehouseLocation> findByCompanyIdAndParentIdIsNull(Long companyId);

    List<WarehouseLocation> findByCompanyIdAndIsLeafTrue(Long companyId);

    @Query("""
            SELECT wl
            FROM WarehouseLocation wl
            JOIN Warehouse warehouse ON warehouse.id = wl.warehouseId
            WHERE wl.companyId = :companyId
              AND warehouse.code = :warehouseCode
              AND (
                    LOWER(
                        CONCAT(
                            COALESCE(wl.code, ''),
                            COALESCE(wl.name, '')
                        )
                    ) LIKE CONCAT('%', LOWER(:keyword), '%')
                    OR :keyword = '#'
              )
              AND (-1 = :status OR wl.status = :status)
            ORDER BY wl.createDate DESC
            """)
    Page<WarehouseLocation> findByCompanyIdAndWarehouseId(
            @Param("companyId") Long companyId,
            @Param("warehouseCode") String warehouseCode,
            @Param("keyword") String keyword,
            @Param("status") Integer status,
            Pageable pageable
    );

    @Query("""
                SELECT NEW com.xdp.md.sdk.dto.WarehouseLocationDTO(
                    wl.id, wl.code, wl.name, wl.type,
                    warehouse.id, warehouse.code, site.id, site.code, wl.parentId, parent.code,
                    wl.pathCode, wl.pathName, wl.level, wl.isLeaf, wl.description,
                    wl.companyId, wl.createDate, wl.createBy, wl.modifiedDate,
                    wl.updateBy, wl.version, wl.status
                )
                FROM WarehouseLocation wl
                JOIN Warehouse warehouse ON warehouse.id = wl.warehouseId
                JOIN Site site ON site.id = warehouse.siteId
                LEFT JOIN WarehouseLocation parent ON parent.id = wl.parentId
                WHERE wl.companyId = :cid
                  AND (wl.id IN :ids)
                ORDER BY wl.createDate ASC
            """)
    Stream<WarehouseLocationDTO> getByIds(
            @Param("cid") Long cid,
            @Param("ids") Set<Long> ids
    );

    @Query("""
                SELECT NEW com.xdp.md.sdk.dto.WarehouseLocationDTO(
                    wl.id, wl.code, wl.name, wl.type,
                    warehouse.id, warehouse.code, site.id, site.code, wl.parentId, parent.code,
                    wl.pathCode, wl.pathName, wl.level, wl.isLeaf, wl.description,
                    wl.companyId, wl.createDate, wl.createBy, wl.modifiedDate,
                    wl.updateBy, wl.version, wl.status
                )
                FROM WarehouseLocation wl
                JOIN Warehouse warehouse ON warehouse.id = wl.warehouseId
                JOIN Site site ON site.id = warehouse.siteId
                LEFT JOIN WarehouseLocation parent ON parent.id = wl.parentId
                WHERE wl.companyId = :cid
                  AND (wl.code IN :codes)
                ORDER BY wl.createDate ASC
            """)
    Stream<WarehouseLocationDTO> getByCodes(
            @Param("cid") Long cid,
            @Param("codes") Set<String> codes
    );

    @Query(value = """
             WITH RECURSIVE location_tree AS (
                SELECT 
                    wl1.id,
                    wl1.code,
                    wl1.parent_id,
                    wl1.code::TEXT AS full_path_code,
                    wl1.name::TEXT AS full_path_name,
                    wl1.id AS root_id
                FROM {h-schema}warehouse_location wl1
                WHERE wl1.company_id = :cid
                  AND wl1.id IN (:ids)
            
                UNION ALL
            
                SELECT 
                    wl2.id,
                    wl2.code,
                    wl2.parent_id,
                    (wl2.code || '||' || wt.full_path_code) AS full_path_code,
                    (wl2.name || '||' || wt.full_path_name) AS full_path_name,
                    wt.root_id
                FROM {h-schema}warehouse_location wl2
                JOIN location_tree wt ON wt.parent_id = wl2.id
            )
            SELECT DISTINCT ON (root_id)
                root_id AS id,
                full_path_code AS path_code,
                full_path_name AS path_name
            FROM location_tree
            ORDER BY root_id, LENGTH(full_path_code) DESC
            """, nativeQuery = true)
    List<PathResponse> findRecursiveByIds(@Param("cid") Long cid, @Param("ids") Set<Long> ids);

    @Deprecated
    @Query(value = """
            SELECT 
                w.id AS id,
                w.code AS code,
                w.name AS name,
                site.code AS site_code,
                wl.code AS location_code,
                wl.path_code AS path_code,
                wl.path_name AS path_name,
                wl.status AS status
            FROM {h-schema}warehouse_location wl
            INNER JOIN {h-schema}warehouse w ON w.id = wl.warehouse_id
            INNER JOIN {h-schema}site site ON site.id = w.site_id
            WHERE wl.company_id = :cid AND wl.id IN (:ids)
            
            UNION ALL
            
            SELECT 
                w.id AS id,
                w.code AS code,
                w.name AS name,
                site.code AS site_code,
                w.code AS location_code,
                NULL AS path_code,
                NULL AS path_name,
                w.status AS status
            FROM {h-schema}warehouse w
            INNER JOIN {h-schema}site site ON site.id = w.site_id
            WHERE w.company_id = :cid 
              AND w.id IN (:ids)
              AND NOT EXISTS (
                  SELECT 1 
                  FROM {h-schema}warehouse_location wl2 
                  WHERE wl2.company_id = :cid AND wl2.id = w.id
              )
            """, nativeQuery = true)
    Stream<WarehouseResponse> findWarehouseByIds(@Param("cid") Long cid, @Param("ids") Set<Long> ids);

    @Query(value = """
            SELECT 
                w.id AS id,
                w.code AS code,
                w.name AS name,
                site.code AS site_code,
                wl.code AS location_code,
                wl.path_code AS path_code,
                wl.path_name AS path_name,
                wl.status AS status
            FROM {h-schema}warehouse_location wl
            INNER JOIN {h-schema}warehouse w ON w.id = wl.warehouse_id
            INNER JOIN {h-schema}site site ON site.id = w.site_id
            WHERE wl.company_id = :cid AND wl.code IN (:codes)
            
            UNION ALL
            
            SELECT 
                w.id AS id,
                w.code AS code,
                w.name AS name,
                site.code AS site_code,
                w.code AS location_code,
                NULL AS path_code,
                NULL AS path_name,
                w.status AS status
            FROM {h-schema}warehouse w
            INNER JOIN {h-schema}site site ON site.id = w.site_id
            WHERE w.company_id = :cid 
              AND w.code IN (:codes)
              AND NOT EXISTS (
                  SELECT 1 
                  FROM {h-schema}warehouse_location wl2 
                  WHERE wl2.company_id = :cid AND wl2.code = w.code
              )
            """, nativeQuery = true)
    @Deprecated(forRemoval = true)
    Stream<WarehouseResponse> findWarehouseByCodes(@Param("cid") Long cid, @Param("codes") Set<String> codes);

    @Deprecated
    @Query(
            value = """
                     SELECT
                         wl.id   AS id,
                         wl.path_code AS path_code,
                         wl.path_name AS path_name
                     FROM {h-schema}warehouse_location wl
                     WHERE wl.company_id = :cid AND wl.id IN (:ids)
                    
                     UNION ALL
                    
                     SELECT
                         w.id   AS id,
                         w.code AS path_code,
                         w.name AS path_name
                     FROM {h-schema}warehouse w
                     WHERE w.company_id = :cid 
                       AND w.id IN (:ids)
                       AND NOT EXISTS (
                           SELECT 1 
                           FROM {h-schema}warehouse_location wl2 
                           WHERE wl2.company_id = :cid AND wl2.id = w.id
                       )
                    """,
            nativeQuery = true
    )
    Stream<WarehouseResponse> findPathNameByIds(
            @Param("cid") Long cid,
            @Param("ids") Set<Long> ids
    );

    @Query(
            value = """
                     SELECT
                         wl.id   AS id,
                         wl.path_code AS path_code,
                         wl.path_name AS path_name
                     FROM {h-schema}warehouse_location wl
                     WHERE wl.company_id = :cid AND wl.code IN (:codes)
                    
                     UNION ALL
                    
                     SELECT
                         w.id   AS id,
                         w.code AS path_code,
                         w.name AS path_name
                     FROM {h-schema}warehouse w
                     WHERE w.company_id = :cid 
                       AND w.code IN (:codes)
                       AND NOT EXISTS (
                           SELECT 1 
                           FROM {h-schema}warehouse_location wl2 
                           WHERE wl2.company_id = :cid AND wl2.code = w.code
                       )
                    """,
            nativeQuery = true
    )
    Stream<WarehouseResponse> findPathNameByCodes(
            @Param("cid") Long cid,
            @Param("codes") Set<String> codes
    );

    List<WarehouseLocation> findAllByCompanyIdAndIdIn(Long cid, Set<Long> ids);

    @Query("""
            SELECT wl
            FROM WarehouseLocation wl
            JOIN Warehouse warehouse ON warehouse.id = wl.warehouseId
            WHERE wl.companyId = :companyId
              AND (:hasWarehouseIds = false OR wl.warehouseId IN :warehouseIds)
              AND wl.status = 1
              AND ('#' = :keyword
                  OR (
                        LOWER(wl.code) LIKE LOWER(CONCAT('%', :keyword, '%'))
                        OR LOWER(wl.name) LIKE LOWER(CONCAT('%', :keyword, '%'))
                  )
              )
            """)
    List<WarehouseLocation> findMatchedLocations(
            @Param("companyId") Long companyId,
            @Param("warehouseIds") Set<Long> warehouseIds,
            @Param("hasWarehouseIds") boolean hasWarehouseIds,
            @Param("keyword") String keyword
    );

    @Query("""
            SELECT wl
            FROM WarehouseLocation wl
            JOIN Warehouse warehouse ON warehouse.id = wl.warehouseId
            WHERE wl.companyId = :companyId
              AND warehouse.code = :warehouseCode
              AND (wl.parentId IS NULL OR wl.parentId = 0)
              AND wl.status = :status
            ORDER BY wl.code ASC
            """)
    List<WarehouseLocation> findRootLocationsByWarehouse(
            @Param("companyId") Long companyId,
            @Param("warehouseCode") String warehouseCode,
            @Param("status") Integer status
    );

    List<WarehouseLocation> findByCompanyIdAndParentIdAndStatusOrderByCodeAsc(Long companyId, Long parentId, Integer status);
}
