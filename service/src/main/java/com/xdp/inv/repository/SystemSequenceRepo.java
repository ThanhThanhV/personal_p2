package com.xdp.inv.repository;

import com.xdp.inv.model.SystemSequence;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public interface SystemSequenceRepo extends JpaRepository<SystemSequence, Long> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            select s
            from SystemSequence s
            where s.cid = :cid
            and s.code = :code
            """)
    Optional<SystemSequence> findByCidAndCodeForUpdate(@Param("cid") Long cid, @Param("code") String code);

}