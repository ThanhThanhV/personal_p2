package com.xdp.inv.wms.operation.repository;

import com.xdp.inv.wms.operation.model.WmsTask;
import com.xdp.lib.repo.BaseRepo;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface WmsTaskRepo extends BaseRepo<WmsTask, Long> {

    Optional<WmsTask> findByCompanyIdAndId(Long cid, Long id);

    Optional<WmsTask> findFirstByCompanyIdAndId(Long cid, Long id);

    Optional<WmsTask> findByCompanyIdAndCode(Long cid, String code);

    List<WmsTask> findAllByCompanyIdAndIdIn(Long companyId, java.util.Set<Long> ids);

    @Query("""
            SELECT t
            FROM WmsTask t
            WHERE t.companyId = :companyId
              AND (:taskType = '#' OR t.taskType = :taskType)
              AND (:state = '#' OR t.state = :state)
              AND (:keyword = '#' OR t.code LIKE CONCAT('%', :keyword, '%'))
            ORDER BY t.createDate DESC
            """)
    Page<WmsTask> searchTasks(
            @Param("companyId") Long companyId,
            @Param("taskType") String taskType,
            @Param("state") String state,
            @Param("keyword") String keyword,
            Pageable pageable
    );
}
