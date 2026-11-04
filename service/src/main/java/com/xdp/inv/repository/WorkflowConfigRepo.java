/*
package com.xdp.inv.repository;

import com.xdp.inv.model.WorkflowConfig;
import com.xdp.lib.repo.BaseRepo;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
@Deprecated
public interface WorkflowConfigRepo extends BaseRepo<WorkflowConfig, Long> {

    Optional<WorkflowConfig> findByCompanyIdAndEntityAndType(Long companyId, String entity, String type);

    Optional<WorkflowConfig> findByCompanyIdAndId(Long companyId, Long id);

    Optional<WorkflowConfig> findByCompanyIdAndEntityAndTypeAndStatus(
            Long cid, String entity, String type, Integer status
    );

    @Query("select w" +
            " from WorkflowConfig w " +
            " where (w.companyId = :companyId) " +
            " and w.status = :status or :status = -1 " +
            " order by w.entity")
    List<WorkflowConfig> list(@Param("companyId") Long companyId,
                              @Param("status") Integer status);
}
*/
