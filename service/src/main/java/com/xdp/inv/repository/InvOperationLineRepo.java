package com.xdp.inv.repository;

import com.xdp.inv.model.InvOperationLine;
import com.xdp.lib.repo.BaseRepo;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface InvOperationLineRepo extends BaseRepo<InvOperationLine, Long> {
    Optional<InvOperationLine> findByCompanyIdAndId(Long cid, Long id);
    List<InvOperationLine> findByCompanyIdAndOperationCode(Long cid, String operationCode);
}
