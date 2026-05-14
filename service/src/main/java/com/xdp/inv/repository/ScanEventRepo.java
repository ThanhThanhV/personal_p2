package com.xdp.inv.repository;

import com.xdp.inv.model.ScanEvent;
import com.xdp.lib.repo.BaseRepo;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

@Repository
public interface ScanEventRepo extends BaseRepo<ScanEvent, Long> {

    Optional<ScanEvent> findByCompanyIdAndId(Long cid, Long id);

    Optional<ScanEvent> findByCompanyIdAndIdAndState(Long cid, Long id, String state);

    Stream<ScanEvent> getAllByCompanyIdAndHeaderIdAndState(
            @Param("cid") Long cid,
            @Param("headerId") Long headerId,
            @Param("state") String state
    );

    // Query tat ca events theo state (de sync cache)
    @Query("SELECT e FROM ScanEvent e WHERE e.companyId = :cid AND e.state = :state")
    List<ScanEvent> findAllByCompanyIdAndState(
            @Param("cid") Long cid,
            @Param("state") String state
    );

    @Modifying
    @Query("DELETE FROM ScanEvent e WHERE e.state = :state AND e.createDate < :expiryDate")
    int deleteExpiredEvents(
            @Param("state") String state,
            @Param("expiryDate") Instant expiryDate
    );

    @Query("SELECT COUNT(e) FROM ScanEvent e WHERE e.companyId = :cid AND e.headerId = :headerId AND e.state = :state")
    long countByCompanyIdAndHeaderIdAndState(
            @Param("cid") Long cid,
            @Param("headerId") Long headerId,
            @Param("state") String state
    );

}