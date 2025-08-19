package com.xdp.inv.repository;

import com.xdp.lib.repo.BaseRepo;
import com.xdp.inv.model.Category;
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
public interface CategoryRepo extends BaseRepo<Category, Long> {
    Optional<Category> findByCompanyIdAndTypeAndCode(Long cid, String type, String code);

    Optional<Category> findByCompanyIdAndId(Long cid, Long id);


    Stream<Category> findByCompanyIdAndIdIn(Long cid, Set<Long> id);

    @Query("SELECT c FROM Category c" +
            "    WHERE c.companyId = :companyId " +
            "       AND c.type = :type " +
            "       AND (LOWER(CONCAT( " +
            "               COALESCE(c.code, ''), " +
            "               COALESCE(c.name, ''))) " +
            "           LIKE CONCAT('%', LOWER(:keyword), '%') OR :keyword = '#')  AND (-1 = :status OR c.status = :status) " +
            "    ORDER BY c.createDate DESC ")
    Page<Category> findByCompanyIdAndType(
            @Param("companyId") Long companyId,
            @Param("type") String type,
            @Param("keyword") String keyword,
            @Param("status") Integer status,
            Pageable pageable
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

    boolean existsByCompanyIdAndTypeAndCodeAndStatus(Long cid, String type, String code, Integer status);
} 