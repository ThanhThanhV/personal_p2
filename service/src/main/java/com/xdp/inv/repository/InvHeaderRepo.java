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
            "  AND (:search.keyword = '#' OR LOWER(CONCAT(COALESCE(i.code, ''), ' ', COALESCE(i.refCode, ''), ' ', COALESCE(i.invoiceNo, ''))) LIKE CONCAT('%', LOWER(:search.keyword), '%')) " +
            "  AND (:search.tranType = '#' OR i.type = :search.tranType) " +
            "  AND (:search.tranDate IS NULL OR DATE(i.transDate) = DATE(:search.tranDate)) " +
            "  AND (:search.invoiceDate IS NULL OR DATE(i.invoiceDate) = DATE(:search.invoiceDate)) " +
            "  AND (:search.status = -1 OR i.status = :search.status) " +
            "ORDER BY i.transDate DESC, i.createDate DESC")
    Page<InvHeader> findByCompanyId(
            @Param("companyId") Long companyId,
            @Param("search") InvHeaderSearch search,
            Pageable pageable
    );
    
    // Advanced search with additional filters
    @Query("SELECT i FROM InvHeader i " +
            "WHERE i.companyId = :companyId " +
            "  AND (:search.keyword = '#' OR LOWER(CONCAT(COALESCE(i.code, ''), ' ', COALESCE(i.refCode, ''), ' ', COALESCE(i.invoiceNo, ''), ' ', COALESCE(i.description, ''))) LIKE CONCAT('%', LOWER(:search.keyword), '%')) " +
            "  AND (:search.tranType = '#' OR i.type = :search.tranType) " +
            "  AND (:search.tranDate IS NULL OR DATE(i.transDate) = DATE(:search.tranDate)) " +
            "  AND (:search.invoiceDate IS NULL OR DATE(i.invoiceDate) = DATE(:search.invoiceDate)) " +
            "  AND (:search.status = -1 OR i.status = :search.status) " +
            "  AND (:refType IS NULL OR i.refType = :refType) " +
            "  AND (:application IS NULL OR i.application = :application) " +
            "  AND (:currency IS NULL OR i.currency = :currency) " +
            "  AND (:period IS NULL OR i.period = :period) " +
            "ORDER BY i.transDate DESC, i.createDate DESC")
    Page<InvHeader> findByCompanyIdAdvanced(
            @Param("companyId") Long companyId,
            @Param("search") InvHeaderSearch search,
            @Param("refType") String refType,
            @Param("application") String application,
            @Param("currency") String currency,
            @Param("period") String period,
            Pageable pageable
    );
    
    // Search by date range
    @Query("SELECT i FROM InvHeader i " +
            "WHERE i.companyId = :companyId " +
            "  AND i.transDate BETWEEN :fromDate AND :toDate " +
            "  AND (:search.status = -1 OR i.status = :search.status) " +
            "ORDER BY i.transDate DESC, i.createDate DESC")
    Page<InvHeader> findByCompanyIdAndDateRange(
            @Param("companyId") Long companyId,
            @Param("fromDate") Date fromDate,
            @Param("toDate") Date toDate,
            @Param("search") InvHeaderSearch search,
            Pageable pageable
    );
    
    // Search by amount range
    @Query("SELECT i FROM InvHeader i " +
            "WHERE i.companyId = :companyId " +
            "  AND i.totalAmount BETWEEN :minAmount AND :maxAmount " +
            "  AND (:search.status = -1 OR i.status = :search.status) " +
            "ORDER BY i.totalAmount DESC, i.transDate DESC")
    Page<InvHeader> findByCompanyIdAndAmountRange(
            @Param("companyId") Long companyId,
            @Param("minAmount") Double minAmount,
            @Param("maxAmount") Double maxAmount,
            @Param("search") InvHeaderSearch search,
            Pageable pageable
    );
    
    // Additional query methods
    Optional<InvHeader> findByCompanyIdAndCode(Long companyId, String code);

}
