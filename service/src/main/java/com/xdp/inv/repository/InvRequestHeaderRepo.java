package com.xdp.inv.repository;

import com.xdp.inv.model.InvRequestHeader;
import com.xdp.lib.repo.BaseRepo;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public interface InvRequestHeaderRepo extends BaseRepo<InvRequestHeader, Long> {
    Optional<InvRequestHeader> findByCompanyIdAndId(Long cid, Long id);
    Optional<InvRequestHeader> findByCompanyIdAndCode(Long cid, String code);
}
