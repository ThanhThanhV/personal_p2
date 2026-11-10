package com.xdp.inv.repository;

import com.xdp.inv.dto.response.WarehouseResponse;
import com.xdp.inv.dto.response.WarehouseSiteResponse;
import com.xdp.inv.model.Warehouse;
import com.xdp.lib.repo.BaseRepo;
import com.xdp.md.sdk.dto.WarehouseDTO;
import com.xdp.scm_inv.sdk.dto.WarehouseReferenceDTO;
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
// Danh mục do MD sở hữu; giữ query legacy cho đến khi hoàn tất chuyển luồng và báo cáo.
@Deprecated(forRemoval = true)
public interface WarehouseRepo extends BaseRepo<Warehouse, Long> {

    String WAREHOUSE_SITE_ROLE_PREDICATE = """
                      EXISTS (
                          SELECT 1 FROM Involve i
                          WHERE i.entity = 'Site' AND i.entityId = w.siteId
                            AND i.involveId = :uid AND i.role = 'admin'
                      )
                      OR (
                          EXISTS (
                              SELECT 1 FROM Involve i JOIN Site s ON s.id = i.entityId
                              WHERE i.entity = 'Site' AND i.entityId = w.siteId
                                AND i.involveId = :uid AND i.role = 'member'
                                AND s.permission = 'READ_GROUP'
                          )
                          AND EXISTS (
                              SELECT 1 FROM Involve i2
                              WHERE i2.entity = 'Site' AND i2.entityId = w.siteId
                                AND i2.role IN ('admin', 'member') AND i2.involveId = w.createBy
                          )
                      )
                      OR (
                          EXISTS (
                              SELECT 1 FROM Involve i JOIN Site s ON s.id = i.entityId
                              WHERE i.entity = 'Site' AND i.entityId = w.siteId
                                AND i.involveId = :uid AND i.role = 'member'
                                AND s.permission = 'READ_ONLY'
                          )
                          AND w.createBy = :uid
                      )
            """;

    @Query("""
            SELECT NEW com.xdp.scm_inv.sdk.dto.WarehouseReferenceDTO(
                s.id, s.code, s.name,
                w.id, w.code, w.name,
                location.id, location.code, location.name
            )
            FROM Warehouse w
            JOIN WarehouseLocation location ON location.warehouseId = w.id
            JOIN Site s ON s.id = w.siteId
            WHERE location.companyId = :cid
              AND w.companyId = :cid
              AND s.companyId = :cid
              AND (-1 IN :siteIds OR s.id IN :siteIds)
              AND (location.id IN :locationIds OR (location.code <> '#' AND location.code IN :locationCodes))
              AND (:isPermission = false OR (
              """ + WAREHOUSE_SITE_ROLE_PREDICATE + """
              ))
            ORDER BY s.code, w.code, location.code
            """)
    List<WarehouseReferenceDTO> findWarehouseSiteLocations(
            @Param("cid") Long cid,
            @Param("uid") String uid,
            @Param("siteIds") Set<Long> siteIds,
            @Param("locationIds") Set<Long> locationIds,
            @Param("locationCodes") Set<String> locationCodes,
            @Param("isPermission") boolean isPermission,
            Pageable pageable
    );

    @Query("""
            SELECT NEW com.xdp.scm_inv.sdk.dto.WarehouseReferenceDTO(
                s.id, s.code, s.name,
                w.id, w.code, w.name,
                w.id, w.code, w.name
            )
            FROM Warehouse w
            JOIN Site s ON s.id = w.siteId
            WHERE w.companyId = :cid
              AND s.companyId = :cid
              AND (-1 IN :siteIds OR s.id IN :siteIds)
              AND ((w.id IN :locationIds
                    AND NOT EXISTS (
                        SELECT 1 FROM WarehouseLocation actualById
                        WHERE actualById.companyId = :cid
                          AND actualById.id = w.id
                    ))
                   OR (w.code <> '#' AND w.code IN :locationCodes
                       AND NOT EXISTS (
                           SELECT 1 FROM WarehouseLocation actualByCode
                           WHERE actualByCode.companyId = :cid
                             AND actualByCode.code = w.code
                       )))
              AND (:isPermission = false OR (
              """ + WAREHOUSE_SITE_ROLE_PREDICATE + """
              ))
            ORDER BY s.code, w.code
            """)
    List<WarehouseReferenceDTO> findWarehouseReferences(
            @Param("cid") Long cid,
            @Param("uid") String uid,
            @Param("siteIds") Set<Long> siteIds,
            @Param("locationIds") Set<Long> locationIds,
            @Param("locationCodes") Set<String> locationCodes,
            @Param("isPermission") boolean isPermission,
            Pageable pageable
    );

    Optional<Warehouse> findByCompanyIdAndCode(Long cid, String code);

    Stream<Warehouse> findByCompanyIdAndCodeIn(Long cid, Set<String> codes);

    Optional<Warehouse> findByCompanyIdAndId(Long cid, Long id);

    Stream<Warehouse> findByCompanyIdAndIdIn(Long cid, Set<Long> ids);

    @Query("SELECT w FROM Warehouse w JOIN Site s ON s.id = w.siteId WHERE w.companyId = :cid AND s.code = :siteCode")
    List<Warehouse> findByCompanyIdAndSiteCode(@Param("cid") Long cid, @Param("siteCode") String siteCode);

    @Query("""
            SELECT w
            FROM Warehouse w
            WHERE w.companyId = :companyId
              AND (
                    LOWER(
                        CONCAT(
                            COALESCE(w.code, ''),
                            COALESCE(w.name, '')
                        )
                    ) LIKE CONCAT('%', LOWER(:keyword), '%')
                    OR :keyword = '#'
              )
              AND (-1 = :status OR w.status = :status)
            ORDER BY w.name, w.createDate DESC, w.status
            """)
    Page<Warehouse> findByCompanyId(
            @Param("companyId") Long companyId,
            @Param("keyword") String keyword,
            @Param("status") Integer status,
            Pageable pageable
    );

    @Query("""
            SELECT w
            FROM Warehouse w
            WHERE w.companyId = :companyId
              AND EXISTS (SELECT 1 FROM Site selectedSite WHERE selectedSite.id = w.siteId AND selectedSite.code = :siteCode)
              AND (
                    LOWER(
                        CONCAT(
                            COALESCE(w.code, ''),
                            COALESCE(w.name, '')
                        )
                    ) LIKE CONCAT('%', LOWER(:keyword), '%')
                    OR :keyword = '#'
              )
              AND (-1 = :status OR w.status = :status)
              AND (
                  :isPermission = FALSE
                  OR w.createBy = :uid
                  OR EXISTS (
                      SELECT 1
                      FROM Involve inv
                      JOIN Site s ON s.id = inv.entityId
                      WHERE inv.companyId = :companyId
                        AND inv.entity = 'Site'
                        AND inv.involveId = :uid
                        AND s.companyId = :companyId
                        AND s.id = w.siteId
                        AND (
                            inv.role = 'admin'
                            OR (
                                inv.role = 'member'
                                AND (
                                    s.permission = 'READ_GROUP'
                                    OR (s.permission = 'READ_ONLY' AND w.createBy = :uid)
                                )
                            )
                        )
                  )
              )
            ORDER BY w.createDate DESC
            """)
    Page<Warehouse> searchBySiteCode(
            @Param("companyId") Long companyId,
            @Param("uid") String uid,
            @Param("siteCode") String siteCode,
            @Param("keyword") String keyword,
            @Param("status") Integer status,
            @Param("isPermission") boolean isPermission,
            Pageable pageable
    );

    /*@Query("""
            SELECT
                w.name AS name,
                w.code AS code,
                w.id AS id,
                w.siteId AS siteId,
                s.name AS siteName
            FROM Warehouse w
            INNER JOIN Site s ON w.siteId = s.id
            WHERE w.companyId = :companyId
              AND w.type IN (:types)
              AND w.status = :status
              AND s.status = :status
            ORDER BY w.name, w.createDate DESC
            """)
    List<WarehouseSiteResponse> getAllWarehouseSite(
            @Param("companyId") Long companyId,
            @Param("types") Set<String> types,
            @Param("status") Integer status
    );*/

    @Query("""
            SELECT
                w.name      AS name,
                w.code      AS code,
                w.id        AS id,
                s.code      AS siteCode,
                s.name      AS siteName
            FROM Warehouse w
            JOIN Site s ON w.siteId = s.id
            WHERE w.companyId = :companyId
              AND w.id IN (:ids)
              AND w.status = :status
              AND s.status = :status
            ORDER BY w.name, w.createDate DESC
            """)
    Stream<WarehouseSiteResponse> getAllWarehouseByIds(
            @Param("companyId") Long companyId,
            @Param("ids") Set<Long> ids,
            @Param("status") Integer status
    );

    @Query("""
            SELECT w
            FROM Warehouse w
            WHERE w.companyId = :companyId
              AND EXISTS (SELECT 1 FROM Site s WHERE s.id = w.siteId AND s.code = :siteCode)
              AND (-1 = :status OR w.status = :status)
            ORDER BY w.name, w.createDate DESC
            """)
    Stream<Warehouse> findByCompanyIdAndSiteCodeAndStatus(
            @Param("companyId") Long companyId,
            @Param("siteCode") String siteCode,
            @Param("status") Integer status
    );

    @Query("""
            SELECT wh
            FROM Warehouse wh
            WHERE wh.companyId = :companyId
              AND (LOWER(CONCAT(COALESCE(wh.code, ''), COALESCE(wh.name, ''))) LIKE CONCAT('%', LOWER(:keyword), '%') OR :keyword = '#')
              AND wh.siteId = :siteId
              AND wh.type IN (:types)
              AND (-1 = :status OR wh.status = :status)
            ORDER BY wh.name, wh.createDate DESC
            """)
    Stream<Warehouse> getListBy(
            @Param("companyId") Long companyId,
            @Param("keyword") String keyword,
            @Param("siteId") Long siteId,
            @Param("types") Set<String> types,
            @Param("status") Integer status
    );

    @Query("""
                SELECT NEW com.xdp.md.sdk.dto.WarehouseDTO(
                    wh.id, wh.code, wh.name, wh.type, wh.siteId, s.code, wh.maxLocationType, wh.description,
                    wh.companyId, wh.createDate, wh.createBy, wh.modifiedDate,
                    wh.updateBy, wh.version, wh.status
                )
                FROM Warehouse wh JOIN Site s ON s.id = wh.siteId
                WHERE wh.companyId = :cid
                  AND (wh.id IN :ids)
                ORDER BY wh.createDate ASC
            """)
    Stream<WarehouseDTO> getByIds(
            @Param("cid") Long cid,
            @Param("ids") Set<Long> ids
    );

    @Query("""
                SELECT NEW com.xdp.md.sdk.dto.WarehouseDTO(
                    wh.id, wh.code, wh.name, wh.type, wh.siteId, s.code, wh.maxLocationType, wh.description,
                    wh.companyId, wh.createDate, wh.createBy, wh.modifiedDate,
                    wh.updateBy, wh.version, wh.status
                )
                FROM Warehouse wh JOIN Site s ON s.id = wh.siteId
                WHERE wh.companyId = :cid
                  AND (wh.code IN :codes)
                ORDER BY wh.createDate ASC
            """)
    Stream<WarehouseDTO> getByCodes(
            @Param("cid") Long cid,
            @Param("codes") Set<String> codes
    );

    @Query(value = """
            SELECT DISTINCT NEW com.xdp.md.sdk.dto.WarehouseDTO(
                wh.id, wh.code, wh.name, wh.type, wh.siteId, s.code, wh.maxLocationType, wh.description,
                wh.companyId, wh.createDate, wh.createBy, wh.modifiedDate,
                wh.updateBy, wh.version, wh.status
            )
            FROM Warehouse wh
            LEFT JOIN Site s ON s.id = wh.siteId
            WHERE wh.companyId = :companyId
              AND (-1 = :status OR wh.status = :status)
              AND (
                  ('#' IN :codes AND -1L IN :ids)
                  OR (wh.code IN :codes)
                  OR (wh.id IN :ids)
              )
            ORDER BY wh.createDate DESC
            """,
            countQuery = """
            SELECT COUNT(DISTINCT wh.id)
            FROM Warehouse wh
            WHERE wh.companyId = :companyId
              AND (-1 = :status OR wh.status = :status)
              AND (
                  ('#' IN :codes AND -1L IN :ids)
                  OR (wh.code IN :codes)
                  OR (wh.id IN :ids)
              )
            """)
    Page<WarehouseDTO> searchByCodesOrIds(
            @Param("companyId") Long companyId,
            @Param("codes") Set<String> codes,
            @Param("ids") Set<Long> ids,
            @Param("status") Integer status,
            Pageable pageable
    );

    @Query("""
                SELECT NEW com.xdp.md.sdk.dto.WarehouseDTO(
                    wh.id, wh.code, wh.name, wh.type, wh.siteId, s.code, wh.maxLocationType, wh.description,
                    wh.companyId, wh.createDate, wh.createBy, wh.modifiedDate,
                    wh.updateBy, wh.version, wh.status
                )
                FROM Warehouse wh
                INNER JOIN Site s ON wh.siteId = s.id
                WHERE wh.companyId = :cid
                  AND wh.siteId IN :siteIds
                ORDER BY wh.createDate ASC
            """)
    Stream<WarehouseDTO> getBySiteIds(
            @Param("cid") Long cid,
            @Param("siteIds") Set<Long> siteIds
    );

    @Query("""
                SELECT NEW com.xdp.md.sdk.dto.WarehouseDTO(
                    wh.id, wh.code, wh.name, wh.type, wh.siteId, s.code, wh.maxLocationType, wh.status
                )
                FROM Warehouse wh JOIN Site s ON s.id = wh.siteId
                WHERE wh.companyId = :cid
                  AND ('#' IN :types OR wh.type IN :types)
                  AND (-1 = :status OR wh.status = :status)
                ORDER BY wh.createDate ASC
            """)
    Stream<WarehouseDTO> getAll(
            @Param("cid") Long cid,
            @Param("types") Set<String> types,
            @Param("status") Integer status
    );

    @Query("""
                SELECT
                    w.name      AS name,
                    w.code      AS code,
                    w.id        AS id,
                    s.id        AS siteId,
                    s.code      AS siteCode,
                    s.name      AS siteName
                FROM Warehouse w
                INNER JOIN Site s ON w.siteId = s.id
                WHERE w.companyId = :cid
                    AND ('#' IN (:types) OR w.type IN (:types))
                ORDER BY w.name, w.createDate DESC
            """)
    Stream<WarehouseResponse> getAllWarehouse(
            @Param("cid") Long cid,
            @Param("types") Set<String> types
    );

    @Query("""
                SELECT NEW com.xdp.md.sdk.dto.WarehouseDTO(
                    w.id, w.code, w.name, w.type, w.siteId, s.code, s.name, w.maxLocationType, w.description,
                    w.companyId, w.createDate, w.createBy, w.modifiedDate,
                    w.updateBy, w.version, w.status
                )
                FROM Warehouse w
                JOIN Site s ON s.id = w.siteId
                WHERE w.companyId = :cid
                  AND s.companyId = :cid
                  AND (-1 = :status OR s.status = :status)
                  AND (
                      ('#' IN :siteCodes AND -1 IN :siteIds)
                      OR w.siteId IN :siteIds
                      OR s.code IN :siteCodes
                  )
                  AND (
                  """ + WAREHOUSE_SITE_ROLE_PREDICATE + """
                  )
                  AND (:keyword = '#' OR LOWER(CONCAT(COALESCE(w.code,''), COALESCE(w.name,'')))
                        LIKE CONCAT('%', LOWER(:keyword), '%'))
                  AND (-1 = :status OR w.status = :status)
                ORDER BY w.createDate DESC
            """)
    Page<WarehouseDTO> searchBySiteReferencesWithRole(
            @Param("cid") Long cid,
            @Param("uid") String uid,
            @Param("siteIds") Set<Long> siteIds,
            @Param("siteCodes") Set<String> siteCodes,
            @Param("keyword") String keyword,
            @Param("status") Integer status,
            Pageable pageable
    );

    @Query("""
                SELECT NEW com.xdp.md.sdk.dto.WarehouseDTO(
                    wh.id, wh.code, wh.name, wh.type, wh.siteId, s.code, wh.maxLocationType, wh.description,
                    wh.companyId, wh.createDate, wh.createBy, wh.modifiedDate,
                    wh.updateBy, wh.version, wh.status
                )
                FROM Warehouse wh JOIN Site s ON s.id = wh.siteId
                WHERE wh.companyId = :cid
                  AND wh.siteId IN :siteIds
                  AND wh.createBy IN :createBys
                ORDER BY wh.createDate ASC
            """)
    Stream<WarehouseDTO> getBySiteIdsAndCreateByIn(
            @Param("cid") Long cid,
            @Param("siteIds") Set<Long> siteIds,
            @Param("createBys") Set<String> createBys
    );

    List<Warehouse> findAllByIdInAndCompanyId(Set<Long> ids, Long companyId);

    List<Warehouse> findAllByCompanyIdAndIdIn(Long companyId, Set<Long> ids);

    Stream<Warehouse> streamAllByCompanyIdAndIdIn(Long companyId, Set<Long> ids);

    List<Warehouse> findByCompanyId(Long companyId);

    List<Warehouse> findByCompanyIdAndStatus(Long companyId, Integer status);

    @Query("""
            SELECT w
            FROM Warehouse w
            INNER JOIN Site s ON w.siteId = s.id
            WHERE w.companyId = :companyId
              AND (s.id IN :siteIds)
              AND (-1 = :status OR w.status = :status)
            ORDER BY w.name, w.createDate DESC
            """)
    Stream<Warehouse> findByCompanyIdAndSiteIdInAndStatus(
            @Param("companyId") Long companyId,
            @Param("siteIds") List<Long> siteIds,
            @Param("status") Integer status
    );

    @Query("""
            SELECT w
            FROM Warehouse w
            WHERE w.companyId = :companyId
              AND EXISTS (SELECT 1 FROM Site s WHERE s.id = w.siteId AND s.code IN :siteCodes)
              AND (-1 = :status OR w.status = :status)
            ORDER BY w.name, w.createDate DESC
            """)
    Stream<Warehouse> findByCompanyIdAndSiteCodeInAndStatus(
            @Param("companyId") Long companyId,
            @Param("siteCodes") List<String> siteCodes,
            @Param("status") Integer status
    );
}
