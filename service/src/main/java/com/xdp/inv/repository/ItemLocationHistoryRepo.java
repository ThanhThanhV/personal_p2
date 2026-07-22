package com.xdp.inv.repository;

import com.xdp.inv.model.ItemLocationHistory;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface ItemLocationHistoryRepo extends JpaRepository<ItemLocationHistory, Long> {

    List<ItemLocationHistory> findByCompanyIdAndInvHeaderId(Long companyId, Long invHeaderId);

    List<ItemLocationHistory> findByCompanyIdAndLocationId(Long companyId, Long locationId);
}
