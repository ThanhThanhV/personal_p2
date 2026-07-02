package com.xdp.inv.repository;

import com.xdp.inv.model.Involve;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;

public interface InvolveRepo extends JpaRepository<Involve, Long> {

    Set<Involve> findByEntityAndEntityId(String entity, Long entityId);

    Stream<Involve> findByEntityIdIn(List<Long> ids);

    Optional<Set<Involve>> findByEntityIdAndRoleIn(Long entityId, Set<String> role);

    @org.springframework.data.jpa.repository.Query("""
        SELECT i.entityCode
        FROM Involve i
        JOIN Site s ON s.code = i.entityCode
        WHERE i.companyId = :companyId
          AND i.entity = 'Site'
          AND i.involveId = :involveId
          AND s.companyId = :companyId
          AND (
              i.role = 'admin'
              OR (i.role = 'member' AND s.permission IN ('READ_ONLY', 'READ_GROUP'))
          )
    """)
    Set<String> findAllowedSiteCodes(
        @org.springframework.data.repository.query.Param("companyId") Long companyId,
        @org.springframework.data.repository.query.Param("involveId") String involveId
    );

}
