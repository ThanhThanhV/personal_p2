package com.xdp.inv.repository;

import com.xdp.inv.model.LogSyncData;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

@Repository
public interface LogSyncDataRepo extends JpaRepository<LogSyncData, Long> {
    Page<LogSyncData> findByCompanyIdAndCodeAndTypeOrderByStartDateDescIdDesc(
            Long companyId, String code, String type, Pageable pageable);


}
