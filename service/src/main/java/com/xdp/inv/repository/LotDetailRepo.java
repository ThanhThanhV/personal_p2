package com.xdp.inv.repository;

import com.xdp.inv.model.LotDetail;
import com.xdp.lib.repo.BaseRepo;
import org.springframework.stereotype.Repository;

@Repository
public interface LotDetailRepo extends BaseRepo<LotDetail, Long> {
    org.springframework.data.domain.Page<LotDetail> findByCompanyIdAndLotMasterId(Long companyId, Long lotMasterId, org.springframework.data.domain.Pageable pageable);
}
