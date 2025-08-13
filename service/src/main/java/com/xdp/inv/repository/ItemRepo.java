package com.xdp.inv.repository;

import com.xdp.inv.dto.respons.ItemSuggestResponse;
import com.xdp.inv.model.Item;
import com.xdp.lib.repo.BaseRepo;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface ItemRepo extends BaseRepo<Item, Long> {
    Optional<Item> findByCompanyIdAndCode(Long cid, String code);

    Optional<Item> findByCompanyIdAndId(Long cid, Long id);

    List<Item> findByCompanyIdAndCategoryId(Long cid, Long categoryId);

    @Query("SELECT i FROM Item i" +
            "    WHERE i.companyId = :companyId " +
            "       AND (LOWER(CONCAT( " +
            "               COALESCE(i.code, ''), " +
            "               COALESCE(i.name, ''))) " +
            "           LIKE CONCAT('%', LOWER(:keyword), '%') OR :keyword = '#')  AND (-1 = :status OR i.status = :status) " +
            "    ORDER BY i.createDate DESC ")
    Page<Item> findByCompanyId(
            @Param("companyId") Long companyId,
            @Param("keyword") String keyword,
            @Param("status") Integer status,
            Pageable pageable
    );

    @Query("SELECT i.id as id, i.code as code, i.name as name, i.unit as unit FROM Item i" +
            "    WHERE i.companyId = :companyId " +
            "       AND (LOWER(CONCAT( " +
            "               COALESCE(i.code, ''), " +
            "               COALESCE(i.name, ''))) " +
            "           LIKE CONCAT('%', LOWER(:keyword), '%') OR :keyword = '#')  AND i.status = 1  " +
            "    ORDER BY i.createDate DESC ")
    Page<ItemSuggestResponse> getSuggest(
            @Param("companyId") Long companyId,
            @Param("keyword") String keyword,
            Pageable pageable
    );


    @Query("SELECT i FROM Item i" +
            "    WHERE i.companyId = :companyId " +
            "       AND i.categoryId = :categoryId " +
            "       AND (LOWER(CONCAT( " +
            "               COALESCE(i.code, ''), " +
            "               COALESCE(i.name, ''))) " +
            "           LIKE CONCAT('%', LOWER(:keyword), '%') OR :keyword = '#')  AND (-1 = :status OR i.status = :status) " +
            "    ORDER BY i.createDate DESC ")
    Page<Item> findByCompanyIdAndCategoryId(
            @Param("companyId") Long companyId,
            @Param("categoryId") Long categoryId,
            @Param("keyword") String keyword,
            @Param("status") Integer status,
            Pageable pageable
    );
}