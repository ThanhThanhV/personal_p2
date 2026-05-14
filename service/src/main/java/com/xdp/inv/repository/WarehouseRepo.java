package com.xdp.inv.repository;

import com.xdp.inv.dto.response.PathResponse;
import com.xdp.inv.dto.response.WarehouseResponse;
import com.xdp.inv.dto.response.WarehouseSiteResponse;
import com.xdp.inv.model.Warehouse;
import com.xdp.lib.repo.BaseRepo;
import com.xdp.scm_inv.sdk.dto.WarehouseDTO;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.*;
import java.util.stream.Stream;

@Repository
public interface WarehouseRepo extends BaseRepo<Warehouse, Long> {

    Optional<Warehouse> findByCompanyIdAndCode(Long cid, String code);

    Optional<Warehouse> findByCompanyIdAndId(Long cid, Long id);

    Stream<Warehouse> findByCompanyIdAndIdIn(Long cid, Set<Long> ids);

    List<Warehouse> findByCompanyIdAndSiteId(Long cid, Long siteId);

    @Query("SELECT w FROM Warehouse w" +
            "    WHERE w.companyId = :companyId " +
            "       AND (LOWER(CONCAT( " +
            "               COALESCE(w.code, ''), " +
            "               COALESCE(w.name, ''))) " +
            "           LIKE CONCAT('%', LOWER(:keyword), '%') OR :keyword = '#')  AND (-1 = :status OR w.status = :status) " +
            "    ORDER BY w.name,w.createDate DESC,w.status  ")
    Page<Warehouse> findByCompanyId(
            @Param("companyId") Long companyId,
            @Param("keyword") String keyword,
            @Param("status") Integer status,
            Pageable pageable
    );

    @Query("SELECT w FROM Warehouse w" +
            "    WHERE w.companyId = :companyId " +
            "       AND w.siteId = :siteId " +
            "       AND (LOWER(CONCAT( " +
            "               COALESCE(w.code, ''), " +
            "               COALESCE(w.name, ''))) " +
            "           LIKE CONCAT('%', LOWER(:keyword), '%') OR :keyword = '#')  AND (-1 = :status OR w.status = :status) " +
            "    ORDER BY w.createDate DESC ")
    Page<Warehouse> findByCompanyIdAndSiteId(
            @Param("companyId") Long companyId,
            @Param("siteId") Long siteId,
            @Param("keyword") String keyword,
            @Param("status") Integer status,
            Pageable pageable
    );

    @Query("SELECT w.name as name, w.code as code, w.id as id, w.siteId as siteId,s.name as siteName FROM Warehouse w inner join Site s on w.siteId=s.id " +
            "    WHERE w.companyId = :companyId " +
            "    AND w.type in (:types) and w.status = :status and s.status = :status " +
            "    ORDER BY w.name,w.createDate DESC ")
    List<WarehouseSiteResponse> getAllWarehouseSite(
            @Param("companyId") Long companyId,
            @Param("types") Set<String> types,
            @Param("status") Integer status
    );


    @Query("SELECT w.name as name, w.code as code, w.id as id, w.siteId as siteId,s.name as siteName FROM Warehouse w inner join Site s on w.siteId=s.id " +
            "    WHERE w.companyId = :companyId " +
            "    AND w.id in (:ids) and w.status = :status and s.status = :status " +
            "    ORDER BY w.name,w.createDate DESC ")
    Stream<WarehouseSiteResponse> getAllWarehouseByIds(
            @Param("companyId") Long companyId,
            @Param("ids") Set<Long> ids,
            @Param("status") Integer status
    );

    @Query("""
            SELECT w
            FROM Warehouse w
            WHERE w.companyId = :companyId
              AND w.siteId = :siteId
              AND (-1 = :status OR w.status = :status)
            ORDER BY w.name, w.createDate DESC
            """)
    Stream<Warehouse> findByCompanyIdAndSiteIdAndStatus(
            @Param("companyId") Long companyId,
            @Param("siteId") Long siteId,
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

    // Hierarchy related queries
    List<Warehouse> findByCompanyIdAndParentId(Long companyId, Long parentId);

    List<Warehouse> findByCompanyIdAndParentIdIsNull(Long companyId);

    List<Warehouse> findByCompanyIdAndType(Long companyId, String type);

    List<Warehouse> findByCompanyIdAndIsLeafTrue(Long companyId);

    @Query("""
                SELECT MAX(wh.modifiedDate)
                FROM Warehouse wh
                WHERE wh.companyId = :cid
            """)
    Instant getMaxLastModifiedDate(@Param("cid") Long cid);

    @Query("""
                SELECT NEW com.xdp.scm_inv.sdk.dto.WarehouseDTO(
                    wh.id, wh.code, wh.name, wh.type, wh.siteId, wh.parentId,
                    wh.pathCode, wh.pathName, wh.level, wh.description,
                    wh.companyId, wh.createDate, wh.createBy, wh.modifiedDate,
                    wh.updateBy, wh.version, wh.status
                )
                FROM Warehouse wh
                WHERE wh.companyId = :cid
                  AND (wh.id IN :ids)
                ORDER BY wh.createDate ASC
            """)
    Stream<WarehouseDTO> getByIds(
            @Param("cid") Long cid,
            @Param("ids") Set<Long> ids
    );

    @Query("""
                SELECT NEW com.xdp.scm_inv.sdk.dto.WarehouseDTO(
                    wh.id, wh.code, wh.name, wh.type, wh.siteId, wh.parentId,
                    wh.pathCode, wh.pathName, wh.level, wh.description,
                    wh.companyId, wh.createDate, wh.createBy, wh.modifiedDate,
                    wh.updateBy, wh.version, wh.status
                )
                FROM Warehouse wh
                WHERE wh.companyId = :cid
                  AND (wh.code IN :codes)
                ORDER BY wh.createDate ASC
            """)
    Stream<WarehouseDTO> getByCodes(
            @Param("cid") Long cid,
            @Param("codes") Set<String> codes
    );

    @Query("""
                SELECT NEW com.xdp.scm_inv.sdk.dto.WarehouseDTO(
                    wh.id, wh.code, wh.name, wh.type, wh.siteId, wh.parentId,
                    wh.pathCode, wh.pathName, wh.level, wh.description,
                    wh.companyId, wh.createDate, wh.createBy, wh.modifiedDate,
                    wh.updateBy, wh.version, wh.status
                )
                FROM Warehouse wh
                WHERE wh.companyId = :cid
                  AND (wh.siteId IN :siteIds)
                ORDER BY wh.createDate ASC
            """)
    Stream<WarehouseDTO> getBySiteIds(
            @Param("cid") Long cid,
            @Param("siteIds") Set<Long> siteIds
    );

    @Query("""
                SELECT NEW com.xdp.scm_inv.sdk.dto.WarehouseDTO(
                    wh.id, wh.code, wh.name, wh.type, wh.siteId, wh.parentId, wh.status
                )
                FROM Warehouse wh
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
                    w.parentId  AS parentId,
                    w.siteId    AS siteId,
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

    @Query(value = """
             WITH RECURSIVE warehouse_tree AS (
                -- Bắt đầu từ các node con được truyền vào
                SELECT \s
                    wh1.id,
                    wh1.code,
                    wh1.parent_id,
                    wh1.code::TEXT AS full_path_code,
                    wh1.name::TEXT AS full_path_name,
                    wh1.id AS root_id
                FROM {h-schema}warehouse wh1
                WHERE wh1.company_id = :cid
                  AND wh1.id IN (:ids)
                       
                UNION ALL
                       
                -- Đệ quy tìm cha và nối code
                SELECT \s
                    wh2.id,
                    wh2.code,
                    wh2.parent_id,
                    (wh2.code || '||' || wt.full_path_code) AS full_path_code,
                    (wh2.name || '||' || wt.full_path_name) AS full_path_name,
                    wt.root_id
                FROM {h-schema}warehouse wh2
                JOIN warehouse_tree wt ON wt.parent_id = wh2.id
            )
            SELECT DISTINCT ON (root_id)
                root_id AS id,
                full_path_code AS path_code,
                full_path_name AS path_name
            FROM warehouse_tree
            ORDER BY root_id, LENGTH(full_path_code) DESC
             """, nativeQuery = true)
    List<PathResponse> findRecursiveByIds(@Param("cid") Long cid, @Param("ids") Set<Long> ids);

    @Query(value = """
            WITH RECURSIVE warehouse_path AS (
                -- Bắt đầu từ node hiện tại
                SELECT\s
                    wh1.id,
                    wh1.name,
                    wh1.parent_id,
                    wh1.type,
                    wh1.id AS location_id
                FROM {h-schema}warehouse wh1
                WHERE wh1.company_id = :cid AND wh1.id in (:ids)
                        
                UNION ALL
                        
                -- Đi ngược lên theo parent_id
                SELECT\s
                    wh2.id,
                    wh2.name,
                    wh2.parent_id,
                    wh2.type,
                    wp.location_id
                FROM {h-schema}warehouse wh2
                INNER JOIN warehouse_path wp ON wh2.id = wp.parent_id
            )
            SELECT *
                FROM warehouse_path
                WHERE type = 'warehouse'
             """, nativeQuery = true)
    Stream<WarehouseResponse> findWarehouseByIds(@Param("cid") Long cid, @Param("ids") Set<Long> ids);

    @Query(
            value = """
                    WITH RECURSIVE tree AS (
                         SELECT
                             c.id              AS leaf_id,
                             c.parent_id,
                             c.code,
                             c.name,
                             c.code::text      AS path_code,
                             c.name::text      AS path_name
                         FROM {h-schema}warehouse c
                         WHERE c.id IN (:ids)
                           AND c.company_id = :cid
                     
                         UNION ALL
                     
                         SELECT
                             t.leaf_id,
                             p.parent_id,
                             p.code,
                             p.name,
                             p.code || ' >> ' || t.path_code AS path_code,
                             p.name || ' >> ' || t.path_name AS path_name
                         FROM {h-schema}warehouse p
                         JOIN tree t
                             ON p.id = t.parent_id
                            AND p.company_id = :cid
                     )
                     SELECT
                         leaf_id   AS id,
                         path_code,
                         path_name
                     FROM tree
                     WHERE parent_id = 0;
                    """,
            nativeQuery = true
    )
    Stream<WarehouseResponse> findPathNameByIds(
            @Param("cid") Long cid,
            @Param("ids") Set<Long> ids
    );

    List<Warehouse> findAllByIdInAndCompanyId(Set<Long> ids, Long companyId);

    List<Warehouse> findAllByCompanyIdAndIdIn(Long companyId, Set<Long> ids);

    List<Warehouse> findByCompanyId(Long companyId);

    @Query("""
            SELECT w
            FROM Warehouse w
            WHERE w.companyId = :companyId
              AND (w.siteId in :siteId)
              AND (-1 = :status OR w.status = :status)
            ORDER BY w.name, w.createDate DESC
            """)
    Stream<Warehouse> findByCompanyIdAndSiteIdInAndStatus(
            @Param("companyId") Long companyId,
            @Param("siteId") List<Long> siteId,
            @Param("status") Integer status
    );
}