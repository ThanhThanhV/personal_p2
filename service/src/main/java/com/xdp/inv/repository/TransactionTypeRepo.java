package com.xdp.inv.repository;

import com.xdp.lib.repo.BaseRepo;
import com.xdp.inv.model.TransactionType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface TransactionTypeRepo extends BaseRepo<TransactionType, Long> {
    Optional<TransactionType> findByCompanyIdAndCode(Long cid, String code);

    Optional<TransactionType> findByCompanyIdAndId(Long cid, Long id);

    List<TransactionType> findByCompanyIdAndModule(Long cid, String module);

    @Query("SELECT t FROM TransactionType t" +
            "    WHERE t.companyId = :companyId " +
            "       AND (LOWER(CONCAT( " +
            "               COALESCE(t.code, ''), " +
            "               COALESCE(t.name, ''))) " +
            "           LIKE CONCAT('%', LOWER(:keyword), '%') OR :keyword = '#')  AND (-1 = :status OR t.status = :status) " +
            "    ORDER BY t.createDate DESC ")
    Page<TransactionType> findByCompanyId(
            @Param("companyId") Long companyId,
            @Param("keyword") String keyword,
            @Param("status") Integer status,
            Pageable pageable
    );

    @Query("SELECT t FROM TransactionType t" +
            "    WHERE t.companyId = :companyId " +
            "       AND t.module = :module " +
            "       AND (LOWER(CONCAT( " +
            "               COALESCE(t.code, ''), " +
            "               COALESCE(t.name, ''))) " +
            "           LIKE CONCAT('%', LOWER(:keyword), '%') OR :keyword = '#')  AND (-1 = :status OR t.status = :status) " +
            "    ORDER BY t.createDate DESC ")
    Page<TransactionType> findByCompanyIdAndModule(
            @Param("companyId") Long companyId,
            @Param("module") String module,
            @Param("keyword") String keyword,
            @Param("status") Integer status,
            Pageable pageable
    );
}