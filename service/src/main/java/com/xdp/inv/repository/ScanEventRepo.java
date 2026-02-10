package com.xdp.inv.repository;

import com.xdp.inv.model.ScanEvent;
import com.xdp.lib.repo.BaseRepo;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Optional;
import java.util.stream.Stream;

@Repository
public interface ScanEventRepo extends BaseRepo<ScanEvent, Long> {

    Optional<ScanEvent> findByCompanyIdAndId(Long cid, Long id);

    Stream<ScanEvent> getAllByCompanyIdAndHeaderIdAndState(
            @Param("cid") Long cid,
            @Param("headerId") Long headerId,
            @Param("state") String state
    );

}
