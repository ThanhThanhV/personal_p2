package com.xdp.inv.repository;

import com.xdp.inv.model.Category;
import com.xdp.lib.repo.BaseRepo;
import com.xdp.md.sdk.dto.CategoryDetailsDTO;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;

@Repository
// Danh mục do MD sở hữu; giữ query legacy cho đến khi hoàn tất chuyển luồng và báo cáo.
@Deprecated(forRemoval = true)
public interface CategoryRepo extends BaseRepo<Category, Long> {

    @Query(value = "SELECT pg_advisory_xact_lock(hashtextextended(:lockKey, 0))", nativeQuery = true)
    void acquireSyncLock(@Param("lockKey") String lockKey);

    @Query("""
            SELECT NEW com.xdp.md.sdk.dto.CategoryDetailsDTO(
                c.id, c.code, c.type, c.name, c.parentId, c.itemType, c.accountId,
                c.revenueAccount, c.cogsAccount, c.locale, c.props, c.description, c.prefix,
                c.companyId, c.createDate, c.createBy, c.modifiedDate,
                c.updateBy, c.version, c.status
            )
            FROM Category c
            WHERE c.companyId = :cid
              AND (c.id IN :ids)
              AND (c.status = 1)
            ORDER BY c.createDate DESC
            """)
    Stream<CategoryDetailsDTO> getCategoriesByIDs(
            @Param("cid") Long cid,
            @Param("ids") Set<Long> ids
    );

    @Query("""
            SELECT NEW com.xdp.md.sdk.dto.CategoryDetailsDTO(
                c.id, c.code, c.type, c.name, c.parentId, c.itemType, c.accountId,
                c.revenueAccount, c.cogsAccount, c.locale, c.props, c.description, c.prefix,
                c.companyId, c.createDate, c.createBy, c.modifiedDate,
                c.updateBy, c.version, c.status
            )
            FROM Category c
            WHERE c.companyId = :cid
              AND (c.code IN :codes)
              AND (c.status = 1)
            ORDER BY c.createDate DESC
            """)
    Stream<CategoryDetailsDTO> getCategoriesByCodes(
            @Param("cid") Long cid,
            @Param("codes") Set<String> codes
    );

    @Query("""
            SELECT NEW com.xdp.md.sdk.dto.CategoryDetailsDTO(
                c.id, c.code, c.type, c.name, c.parentId, c.itemType, c.accountId,
                c.revenueAccount, c.cogsAccount, c.locale, c.props, c.description, c.prefix,
                c.companyId, c.createDate, c.createBy, c.modifiedDate,
                c.updateBy, c.version, c.status
            )
            FROM Category c
            WHERE c.companyId = :cid
              AND (c.type = :type)
              AND (c.code IN :codes)
              AND (c.status = 1)
            ORDER BY c.createDate DESC
            """)
    Stream<CategoryDetailsDTO> getCategoriesByTypeAndCodes(
            @Param("cid") Long cid,
            @Param("type") String type,
            @Param("codes") Set<String> codes
    );

    @Query("""
                SELECT COUNT(c) > 0
                FROM Category c
                WHERE c.companyId = :companyId
                    AND c.type = :type
                    AND c.code = :code
                    AND (:id IS NULL OR c.id <> :id)
            """)
    boolean isCheckDuplicate(Long companyId, String type, String code, Long id);

    Optional<Category> findByCompanyIdAndTypeAndCode(Long cid, String type, String code);

    List<Category> findByCompanyIdAndCode(Long cid, String code);

    @Query("select c.code from Category  c where c.companyId= :companyId and c.type= :type and c.code in :codes")
    List<String> getCode(@Param("companyId") Long companyId, @Param("type") String type, @Param("codes") Set<String> codes);

    @Query("select c from Category  c where c.companyId= :companyId and c.type= :type and c.code in :codes")
    Stream<Category> getCategoryByCodes(@Param("companyId") Long companyId, @Param("type") String type, @Param("codes") Set<String> codes);

    Optional<Category> findByCompanyIdAndId(Long cid, Long id);

    @Query("SELECT c FROM Category c" +
            "    WHERE c.companyId = :companyId " +
            "       AND c.type = :type " +
            "       AND ((:keyword = '#') or LOWER(CONCAT( " +
            "               COALESCE(c.code, ''), " +
            "               COALESCE(c.name, ''))) " +
            "           LIKE CONCAT('%', LOWER(:keyword), '%'))  " +
            "       AND ((-1 = :status) OR (c.status = :status)) " +
            "    ORDER BY c.code, c.createDate DESC ")
    Page<Category> findByCompanyIdAndType(
            @Param("companyId") Long companyId,
            @Param("type") String type,
            @Param("keyword") String keyword,
            @Param("status") Integer status,
            Pageable pageable
    );

    @Query(value = """
            SELECT c FROM Category c
            WHERE c.companyId = :companyId
              AND c.type = :type
              AND (-1 = :status OR c.status = :status)
              AND (
                  ('#' IN :codes AND -1L IN :ids)
                  OR (c.code IN :codes)
                  OR (c.id IN :ids)
              )
            ORDER BY c.createDate DESC
            """)
    List<Category> searchByCodesOrIdsAndType(
            @Param("companyId") Long companyId,
            @Param("type") String type,
            @Param("codes") Set<String> codes,
            @Param("ids") Set<Long> ids,
            @Param("status") Integer status
    );

    Stream<Category> findByCompanyIdAndIdIn(Long cid, Set<Long> ids);

    List<Category> findByCompanyIdAndType(Long cid, String type);

    @Query("SELECT c FROM Category c" +
            "    WHERE c.companyId = :companyId " +
            "       AND (c.type = :type) " +
            "       AND (-1 = :status OR c.status = :status)" +
            "    ORDER BY c.createDate DESC ")
    List<Category> getByType(
            @Param("companyId") Long companyId,
            @Param("type") String type,
            @Param("status") Integer status
    );


    @Query(value = """
            WITH RECURSIVE selected_category(id, parent_id) AS (
                SELECT c.id, c.parent_id
                FROM {h-schema}category c
                WHERE c.company_id = :companyId
                  AND c.type = :type
                  AND (:status = -1 OR c.status = :status)
                  AND (:keyword = '#' OR LOWER(COALESCE(c.code, '')) LIKE CONCAT('%', LOWER(:keyword), '%')
                       OR LOWER(COALESCE(c.name, '')) LIKE CONCAT('%', LOWER(:keyword), '%'))
                UNION
                SELECT parent.id, parent.parent_id
                FROM {h-schema}category parent
                JOIN selected_category child ON child.parent_id = parent.id
                WHERE parent.company_id = :companyId AND parent.type = :type
            )
            SELECT c.*
            FROM {h-schema}category c
            WHERE c.id IN (SELECT id FROM selected_category)
              AND c.company_id = :companyId AND c.type = :type
            ORDER BY c.code, c.id
            """, nativeQuery = true)
    List<Category> findTreeRowsByType(@Param("companyId") Long companyId,
                                      @Param("type") String type,
                                      @Param("keyword") String keyword,
                                      @Param("status") Integer status);

    @Query("SELECT c FROM Category c" +
            "    WHERE c.companyId = :companyId " +
            "       AND (LOWER(CONCAT( " +
            "               COALESCE(c.code, ''), " +
            "               COALESCE(c.name, ''))) " +
            "           LIKE CONCAT('%', LOWER(:keyword), '%') OR :keyword = '#')  AND (-1 = :status OR c.status = :status) " +
            "    ORDER BY c.createDate DESC ")
    Page<Category> findByCompanyId(
            @Param("companyId") Long companyId,
            @Param("keyword") String keyword,
            @Param("status") Integer status,
            Pageable pageable
    );

    @Transactional
    @Modifying
    @Query("update Item item set item.stock = :stock  where item.companyId = :companyId and  item.goodsTypeId = :goodsTypeId ")
    void updateItemStock(@Param("companyId") Long companyId, @Param("goodsTypeId") Long goodsTypeId, @Param("stock") Boolean stock);

    @Query(value = """
                WITH RECURSIVE item_hierarchy AS (
                    SELECT i.id, i.company_id, i.type, i.parent_id, 1 AS level
                    FROM {h-schema}category i
                    WHERE i.company_id = :companyId 
                       AND (i.type = :type)
                       AND (i.parent_id IS NULL)
                       AND (i.status = 1)
                    UNION ALL
            
                    SELECT child.id, child.company_id, child.type, child.parent_id, ih.level + 1
                    FROM {h-schema}category child
                    JOIN item_hierarchy ih ON child.parent_id = ih.id
                )
                SELECT i.*
                FROM {h-schema}category i
                JOIN item_hierarchy ih ON ih.id = i.id
                WHERE ih.level = :level
            """, nativeQuery = true)
    List<Category> findItemsByLevel(@Param("companyId") Long companyId,
                                    @Param("type") String type,
                                    @Param("level") Integer level);

    List<Category> findAllByIdInAndCompanyIdAndTypeIn(Set<Long> ids, Long companyId, List<String> types);

    List<Category> findByCompanyId(Long companyId);

    @Query("SELECT c FROM Category c" +
            "    WHERE c.companyId = :companyId " +
            "       AND (-1 = :status OR c.status = :status) " +
            "    ORDER BY c.createDate DESC ")
    List<Category> getList(
            @Param("companyId") Long companyId,
            @Param("status") Integer status
    );
}