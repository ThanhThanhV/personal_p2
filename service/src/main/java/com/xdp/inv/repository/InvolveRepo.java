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

}
