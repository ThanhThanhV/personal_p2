package com.xdp.inv.repository;

import com.xdp.inv.model.InvRequestLine;
import com.xdp.lib.repo.BaseRepo;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface InvRequestLineRepo extends BaseRepo<InvRequestLine, Long> {
    Optional<InvRequestLine> findByCompanyIdAndId(Long cid, Long id);
    List<InvRequestLine> findByCompanyIdAndRequestCode(Long cid, String requestCode);
    List<InvRequestLine> findByCompanyIdAndRequestCodeIn(Long cid, java.util.Collection<String> requestCodes);
}
