package com.xdp.inv.repository;

import com.xdp.inv.model.LogSyncData;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface LogSyncDataRepo extends JpaRepository<LogSyncData, Long> {

}
