package com.xdp.inv.repository;

import com.xdp.inv.model.InvOperationHeader;
import com.xdp.lib.repo.BaseRepo;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public interface InvOperationHeaderRepo extends BaseRepo<InvOperationHeader, Long> {
    Optional<InvOperationHeader> findByCompanyIdAndId(Long cid, Long id);
    Optional<InvOperationHeader> findByCompanyIdAndCode(Long cid, String code);
}
