package com.xdp.inv.repository;

import com.xdp.inv.dto.response.BaseCategory;
import com.xdp.inv.model.Category;
import com.xdp.lib.repo.BaseRepo;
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
public interface CategoryRepo extends BaseRepo<Category, Long> {

    Optional<Category> findByCompanyIdAndTypeAndCode(Long cid, String type, String code);

    @Query("select c.code from Category  c where c.companyId= :companyId and c.type= :type and c.code in :codes")
    List<String> getCode(@Param("companyId") Long companyId,@Param("type") String type, @Param("codes") Set<String> codes);

    @Query("select c from Category  c where c.companyId= :companyId and c.type= :type and c.code in :codes")
    Stream<Category> getCategoryByCodes(@Param("companyId") Long companyId,@Param("type") String type, @Param("codes") Set<String> codes);

    Optional<Category> findByCompanyIdAndId(Long cid, Long id);

    @Query("select NEW com.xdp.inv.dto.response.BaseCategory(c.id, c.code, c.name, c.type, c.parentId, c.itemType, c.props, c.status) " +
            " from Category c where  c.companyId = :cid and c.id in :ids ")
    Stream<BaseCategory> findByIds(@Param("cid") Long cid, @Param("ids") Set<Long> ids);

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
}