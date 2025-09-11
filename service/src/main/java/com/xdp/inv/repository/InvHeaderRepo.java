package com.xdp.inv.repository;

import com.xdp.inv.model.InvHeader;
import com.xdp.lib.repo.BaseRepo;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Date;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;

@Repository
public interface InvHeaderRepo extends BaseRepo<InvHeader, Long> {
    Optional<InvHeader> findByCompanyIdAndId(Long cid, Long id);

    List<InvHeader> findByCompanyIdAndCode(Long cid, String code);

    List<InvHeader> findByCompanyIdAndIdIn(Long cid, Set<Long> ids);

    // Main search method using InvHeaderSearch DTO
    @Query("SELECT i FROM InvHeader i " +
            "WHERE i.companyId = :companyId " +
            "  AND (:keyword = '#' OR LOWER(CONCAT(COALESCE(i.code, ''), ' ', COALESCE(i.documentNo, ''), ' ', COALESCE(i.invoiceNo, ''))) LIKE CONCAT('%', :keyword, '%')) " +
            "  AND (:transCode = '#' OR  i.transCode = :transCode) " +
            "  AND (:transaction = '#' OR  i.transaction = :transaction) " +
            "  AND (cast(:tranDate as timestamp) is null OR i.transDate = :tranDate) " +
            "  AND (cast(:invoiceDate as timestamp) IS NULL OR i.invoiceDate = :invoiceDate) " +
            "  AND (:status = -1 OR i.status = :status) " +
            " ORDER BY i.code, i.transDate DESC, i.createDate DESC")
    Page<InvHeader> search(
            @Param("companyId") Long companyId,
            @Param("keyword") String keyword,
            @Param("transCode") String transCode,
            @Param("transaction") String transaction,
            @Param("tranDate") Date tranDate,
            @Param("invoiceDate") Date invoiceDate,
            @Param("status") Integer status,
            Pageable pageable
    );


    @Query("SELECT i FROM InvHeader i " +
            "WHERE i.companyId = :companyId " +
            "  AND (:keyword = '#' OR LOWER(CONCAT(COALESCE(i.code, ''), ' ', COALESCE(i.documentNo, ''), ' ', COALESCE(i.invoiceNo, ''))) LIKE CONCAT('%', :keyword, '%')) " +
            "  AND (:transCode = '#' OR i.transCode = :transCode) " +
            "  AND (cast(:tranDate as timestamp) is null OR i.transDate = :tranDate) " +
            "  AND (cast(:invoiceDate as timestamp) IS NULL OR i.invoiceDate = :invoiceDate) " +
            "  AND (:status = -1 OR i.status = :status) " +
            " ORDER BY i.code, i.transDate DESC, i.createDate DESC")
    List<InvHeader> search(
            @Param("companyId") Long companyId,
            @Param("keyword") String keyword,
            @Param("transCode") String transCode,
            @Param("tranDate") Date tranDate,
            @Param("invoiceDate") Date invoiceDate,
            @Param("status") Integer status
    );


    @Query("SELECT i FROM InvHeader i WHERE i.companyId = :companyId   AND i.code in :codes")
    Stream<InvHeader> getByCodes(@Param("companyId") Long companyId, @Param("codes") Set<String> codes);


}
