package com.xdp.inv.repository;

import com.xdp.inv.model.LotHistory;
import com.xdp.lib.repo.BaseRepo;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Repository;

@Repository
public interface LotHistoryRepo extends BaseRepo<LotHistory, Long> {

    Page<LotHistory> findByCompanyIdAndLotMasterId(Long companyId, Long lotMasterId, Pageable pageable);

    Page<LotHistory> findByCompanyIdAndLotCode(Long companyId, String lotCode, Pageable pageable);

    /**
     * Tìm tất cả LotDetail theo lotMasterId, sắp xếp theo ngày giao dịch tăng dần
     *
     * @param lotMasterId ID của lot master
     * @return Danh sách LotDetail theo thứ tự thời gian
     */
    Page<LotHistory> findByLotMasterIdOrderByCreateDateDesc(Long lotMasterId, Pageable pageable);

    Page<LotHistory> findByLotCodeOrderByCreateDateDesc(String lotCode, Pageable pageable);

}
