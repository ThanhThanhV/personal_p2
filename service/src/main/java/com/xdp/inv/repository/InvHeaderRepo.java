package com.xdp.inv.repository;

import com.xdp.lib.repo.BaseRepo;
import com.xdp.inv.model.InvHeader;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface InvHeaderRepo extends BaseRepo<InvHeader, Long> {
    Optional<InvHeader> findByCompanyIdAndTransCode(Long cid, String transCode);

    Optional<InvHeader> findByCompanyIdAndId(Long cid, Long id);

    List<InvHeader> findByCompanyIdAndRefType(Long cid, String refType);

    List<InvHeader> findByCompanyIdAndApplication(Long cid, String application);

    @Query("SELECT i FROM InvHeader i" +
            "    WHERE i.companyId = :companyId " +
            "       AND (LOWER(CONCAT( " +
            "               COALESCE(i.transCode, ''), " +
            "               COALESCE(i.refCode, ''), " +
            "               COALESCE(i.invoiceNo, ''))) " +
            "           LIKE CONCAT('%', LOWER(:keyword), '%') OR :keyword = '#')  AND (-1 = :status OR i.status = :status) " +
            "    ORDER BY i.transDate DESC, i.createDate DESC ")
    Page<InvHeader> findByCompanyId(
            @Param("companyId") Long companyId,
            @Param("keyword") String keyword,
            @Param("status") Integer status,
            Pageable pageable
    );

    @Query("SELECT i FROM InvHeader i" +
            "    WHERE i.companyId = :companyId " +
            "       AND i.refType = :refType " +
            "       AND (LOWER(CONCAT( " +
            "               COALESCE(i.transCode, ''), " +
            "               COALESCE(i.refCode, ''), " +
            "               COALESCE(i.invoiceNo, ''))) " +
            "           LIKE CONCAT('%', LOWER(:keyword), '%') OR :keyword = '#')  AND (-1 = :status OR i.status = :status) " +
            "    ORDER BY i.transDate DESC, i.createDate DESC ")
    Page<InvHeader> findByCompanyIdAndRefType(
            @Param("companyId") Long companyId,
            @Param("refType") String refType,
            @Param("keyword") String keyword,
            @Param("status") Integer status,
            Pageable pageable
    );

    @Query("SELECT i FROM InvHeader i" +
            "    WHERE i.companyId = :companyId " +
            "       AND i.application = :application " +
            "       AND (LOWER(CONCAT( " +
            "               COALESCE(i.transCode, ''), " +
            "               COALESCE(i.refCode, ''), " +
            "               COALESCE(i.invoiceNo, ''))) " +
            "           LIKE CONCAT('%', LOWER(:keyword), '%') OR :keyword = '#')  AND (-1 = :status OR i.status = :status) " +
            "    ORDER BY i.transDate DESC, i.createDate DESC ")
    Page<InvHeader> findByCompanyIdAndApplication(
            @Param("companyId") Long companyId,
            @Param("application") String application,
            @Param("keyword") String keyword,
            @Param("status") Integer status,
            Pageable pageable
    );
}
