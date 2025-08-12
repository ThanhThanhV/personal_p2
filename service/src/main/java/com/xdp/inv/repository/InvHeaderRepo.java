package com.xdp.inv.repository;

import com.xdp.lib.repo.BaseRepo;
import com.xdp.inv.model.InvHeader;
import com.xdp.inv.dto.InvHeaderSearch;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.Date;

@Repository
public interface InvHeaderRepo extends BaseRepo<InvHeader, Long> {
    Optional<InvHeader> findByCompanyIdAndId(Long cid, Long id);

    List<InvHeader> findByCompanyIdAndRefType(Long cid, String refType);

    List<InvHeader> findByCompanyIdAndApplication(Long cid, String application);
    
    List<InvHeader> findByCompanyIdAndCode(Long cid, String code);

    @Query("SELECT i FROM InvHeader i" +
            "    WHERE i.companyId = :companyId " +
            "       AND i.refType = :refType " +
            "       AND (LOWER(CONCAT( " +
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
            "               COALESCE(i.code, ''), " +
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
    
    // Main search method using InvHeaderSearch DTO
    @Query("SELECT i FROM InvHeader i " +
            "WHERE i.companyId = :companyId " +
            "  AND (:keyword = '#' OR LOWER(CONCAT(COALESCE(i.code, ''), ' ', COALESCE(i.documentNo, ''), ' ', COALESCE(i.invoiceNo, ''))) LIKE CONCAT('%', :keyword, '%')) " +
            "  AND (:tranType = '#' OR i.type = :tranType) " +
            "  AND (:tranDate IS NULL OR DATE(i.transDate) = DATE(:tranDate)) " +
            "  AND (:invoiceDate IS NULL OR DATE(i.invoiceDate) = DATE(:invoiceDate)) " +
            "  AND (:status = -1 OR i.status = :status) " +
            "ORDER BY i.code, i.transDate DESC, i.createDate DESC")
    Page<InvHeader> search(
            @Param("companyId") Long companyId,
            @Param("keyword") String keyword,
            @Param("tranType") String tranType,
            @Param("tranDate") Date tranDate,
            @Param("invoiceDate") Date invoiceDate,
            @Param("status") Integer status,
            Pageable pageable
    );

}
