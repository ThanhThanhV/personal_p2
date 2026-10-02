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
}
