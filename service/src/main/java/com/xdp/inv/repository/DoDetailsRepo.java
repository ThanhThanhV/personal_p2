package com.xdp.inv.repository;

import com.xdp.inv.model.pos.DoDetails;
import com.xdp.lib.repo.BaseRepo;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface DoDetailsRepo extends BaseRepo<DoDetails, Long> {

    List<DoDetails> findByCompanyIdAndDoIdInAndItemId(Long companyId, Collection<Long> doIds, Long itemId);

    List<DoDetails> findByCompanyIdAndDoId(Long companyId, Long doId);
    List<DoDetails> findByCompanyIdAndDoIdIn(Long companyId, Collection<Long> doIds);

    Optional<DoDetails> findByCompanyIdAndId(Long cid, Long id);
    List<DoDetails> findByCompanyIdAndStatusAndDoIdOrderByCreateDateAsc(Long cid, Integer status, Long doId);
    List<DoDetails> findByCompanyIdAndStatusAndDoIdIn(Long cid, Integer status, List<Long> doIds);
    List<DoDetails> findByCompanyIdAndStatus(Long cid, Integer status);

}
