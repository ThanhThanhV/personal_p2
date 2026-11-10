package com.xdp.inv.repository;

import com.xdp.inv.model.RefUsage;
import com.xdp.lib.repo.BaseRepo;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

@Repository
public interface RefUsageRepo extends BaseRepo<RefUsage, Long> {
    Optional<RefUsage> findByCompanyIdAndId(Long cid, Long id);

    List<RefUsage> findByCompanyIdAndSourceLineId(Long cid, Long sourceLineId);

    List<RefUsage> findByCompanyIdAndSourceHeaderCode(Long cid, String sourceHeaderCode);

    List<RefUsage> findByCompanyIdAndTargetHeaderCode(Long cid, String targetHeaderCode);

    List<RefUsage> findByCompanyIdAndTargetLineId(Long cid, Long targetLineId);

    List<RefUsage> findByCompanyIdAndTargetTypeAndTargetHeaderCodeAndStateNot(
            Long cid, String targetType, String targetHeaderCode, String state);

    List<RefUsage> findByCompanyIdAndSourceLineIdInAndStateNot(
            Long cid, Collection<Long> sourceLineIds, String state);

    List<RefUsage> findByCompanyIdAndSourceTypeAndSourceLineIdInAndStateNot(
            Long cid, String sourceType, Collection<Long> sourceLineIds, String state);

    List<RefUsage> findByCompanyIdAndSourceTypeAndSourceHeaderCodeInAndStateNot(
            Long cid, String sourceType, Collection<String> sourceHeaderCodes, String state);

    List<RefUsage> findByCompanyIdAndTargetTypeAndTargetHeaderCode(
            Long cid, String targetType, String targetHeaderCode);

    @org.springframework.data.jpa.repository.Query("""
            SELECT u FROM RefUsage u
            WHERE u.companyId = :cid
              AND u.targetType = :targetType
              AND u.sourceHeaderCode IN :sourceHeaderCodes
              AND u.state <> :notState
            """)
    List<RefUsage> findInvoicesBySourceHeaderCodes(
            @org.springframework.data.repository.query.Param("cid") Long cid,
            @org.springframework.data.repository.query.Param("targetType") String targetType,
            @org.springframework.data.repository.query.Param("sourceHeaderCodes") Collection<String> sourceHeaderCodes,
            @org.springframework.data.repository.query.Param("notState") String notState
    );

    @org.springframework.data.jpa.repository.Query("""
            SELECT u FROM RefUsage u
            WHERE u.companyId = :cid
              AND u.targetType = :targetType
              AND u.targetHeaderCode IN :targetHeaderCodes
              AND u.state <> :notState
            """)
    List<RefUsage> findInvCodesByInvoiceCodes(
            @org.springframework.data.repository.query.Param("cid") Long cid,
            @org.springframework.data.repository.query.Param("targetType") String targetType,
            @org.springframework.data.repository.query.Param("targetHeaderCodes") Collection<String> targetHeaderCodes,
            @org.springframework.data.repository.query.Param("notState") String notState
    );
}
