package com.xdp.inv.wms.operation.repository;

import com.xdp.inv.dto.response.TaskCountResponse;
import com.xdp.inv.wms.operation.dto.projection.WmsTaskProjection;
import com.xdp.inv.wms.operation.model.WmsTask;
import com.xdp.lib.repo.BaseRepo;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Slice;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;

@Repository
public interface WmsTaskRepo extends BaseRepo<WmsTask, Long> {

    Optional<WmsTask> findByCompanyIdAndId(Long cid, Long id);

    Optional<WmsTask> findFirstByCompanyIdAndId(Long cid, Long id);

    Optional<WmsTask> findByCompanyIdAndCode(Long cid, String code);

    boolean existsByCompanyIdAndCodeIgnoreCase(Long companyId, String code);

    List<WmsTask> findAllByCompanyIdAndCodeIn(Long companyId, Collection<String> codes);

    @Query("""
            SELECT DISTINCT task
            FROM WmsTask task
            JOIN WmsTaskLine taskLine ON taskLine.taskId = task.id
            WHERE task.companyId = :companyId
              AND task.taskType = :taskType
              AND taskLine.refHeaderCode = :refHeaderCode
            ORDER BY task.createDate DESC
            """)
    Stream<WmsTask> streamAllByReference(
            @Param("companyId") Long companyId,
            @Param("taskType") String taskType,
            @Param("refHeaderCode") String refHeaderCode
    );

    List<WmsTask> findAllByCompanyIdAndIdIn(Long companyId, Collection<Long> ids);

    Stream<WmsTask> streamAllByCompanyIdAndIdIn(Long companyId, Collection<Long> ids);

    @Query("""
            SELECT task
            FROM WmsTask task
            WHERE task.companyId = :companyId
              AND task.taskType = :taskType
              AND task.status NOT IN :excludedStatuses
              AND task.state <> :cancelledState
              AND (
                  :keyword = '#'
                  OR LOWER(task.code) LIKE LOWER(CONCAT('%', :keyword, '%'))
                  OR EXISTS (
                      SELECT execution.id
                      FROM WmsPickingExecution execution, WmsRequestHeader request
                      WHERE execution.companyId = :companyId
                        AND execution.taskId = task.id
                        AND request.companyId = :companyId
                        AND request.id = execution.requestHeaderId
                        AND LOWER(request.code) LIKE LOWER(CONCAT('%', :keyword, '%'))
                  )
                  OR EXISTS (
                      SELECT line.id
                      FROM WmsTaskLine line
                      WHERE line.companyId = :companyId
                        AND line.taskId = task.id
                        AND LOWER(line.refHeaderCode) LIKE LOWER(CONCAT('%', :keyword, '%'))
                  )
              )
              AND EXISTS (
                  SELECT execution.id
                  FROM WmsPickingExecution execution
                  WHERE execution.companyId = :companyId
                    AND execution.taskId = task.id
                    AND execution.status = 1
                    AND execution.state IN :executionStates
                    AND execution.quantity > COALESCE((
                        SELECT SUM(link.quantity)
                        FROM WmsPickingIssueLink link
                        WHERE link.companyId = :companyId
                          AND link.pickingExecutionId = execution.id
                          AND link.status = 1
                    ), 0)
              )
            ORDER BY task.createDate DESC
            """)
    Slice<WmsTask> searchAvailableOutboundPickingTasks(
            @Param("companyId") Long companyId,
            @Param("keyword") String keyword,
            @Param("taskType") String taskType,
            @Param("excludedStatuses") Collection<Integer> excludedStatuses,
            @Param("cancelledState") String cancelledState,
            @Param("executionStates") Collection<String> executionStates,
            Pageable pageable
    );

    @Query(value = """
            SELECT
                t.id AS id,
                t.company_id AS companyId,
                t.code AS code,
                t.task_type AS taskType,
                t.org_id AS orgId,
                t.operator_id AS operatorId,
                t.state AS state,
                t.description AS description,
                t.status AS status,
                t.create_by AS createBy,
                t.create_date AS createDate,
                t.update_by AS updateBy,
                t.modified_date AS modifiedDate
            FROM {h-schema}wms_task t
            WHERE t.company_id = :cid
              AND (
                  LOWER(COALESCE(t.code, '')) LIKE CONCAT('%', LOWER(:keyword), '%')
                  OR LOWER(COALESCE(t.operator_id, '')) LIKE CONCAT('%', LOWER(:keyword), '%')
                  OR LOWER(COALESCE(t.description, '')) LIKE CONCAT('%', LOWER(:keyword), '%')
                  OR :keyword = '#'
              )
              AND ('#' IN (:taskTypes) OR t.task_type IN (:taskTypes))
              AND ('#' IN (:states) OR t.state IN (:states))
              AND (-1 IN (:statuses) OR t.status IN (:statuses))
            ORDER BY t.create_date DESC
            """, nativeQuery = true)
    Page<WmsTaskProjection> searchAll(
            @Param("cid") Long cid,
            @Param("uid") String uid,
            @Param("keyword") String keyword,
            @Param("taskTypes") Set<String> taskTypes,
            @Param("states") Set<String> states,
            @Param("statuses") Set<Integer> statuses,
            Pageable pageable
    );

    @Query(value = """
            SELECT
                t.id AS id,
                t.company_id AS companyId,
                t.code AS code,
                t.task_type AS taskType,
                t.org_id AS orgId,
                t.operator_id AS operatorId,
                t.state AS state,
                t.description AS description,
                t.status AS status,
                t.create_by AS createBy,
                t.create_date AS createDate,
                t.update_by AS updateBy,
                t.modified_date AS modifiedDate
            FROM {h-schema}wms_task t
            WHERE t.company_id = :cid
              AND (
                  LOWER(COALESCE(t.code, '')) LIKE CONCAT('%', LOWER(:keyword), '%')
                  OR LOWER(COALESCE(t.operator_id, '')) LIKE CONCAT('%', LOWER(:keyword), '%')
                  OR LOWER(COALESCE(t.description, '')) LIKE CONCAT('%', LOWER(:keyword), '%')
                  OR :keyword = '#'
              )
              AND ('#' IN (:taskTypes) OR t.task_type IN (:taskTypes))
              AND ('#' IN (:states) OR t.state IN (:states))
              AND (-1 IN (:statuses) OR t.status IN (:statuses))
              AND (
                  (:statusWork = 0 AND t.create_by = :uid)
                   OR (:statusWork IN (1, 2)
                    AND (
                        EXISTS (
                            SELECT 1
                            FROM {h-schema}workflow_task wt
                            INNER JOIN {h-schema}workflow_task_involve wi ON wt.id = wi.task_id
                            WHERE wt.root_id = t.id
                                AND wi.involve_type = 'user'
                                AND wi.role = 'responsible'
                                AND wi.involve_id = :uid
                                AND (
                                    (:statusWork = 1 AND wt.status IN (0, 1))
                                    OR (:statusWork = 2 AND wt.status IN (2, 3))
                                )
                        )
                        OR EXISTS (
                            SELECT 1
                            FROM {h-schema}workflow_task wt
                            INNER JOIN {h-schema}workflow_task_involve wi ON wt.id = wi.task_id
                            INNER JOIN {h-schema}workflow_group wg ON wi.involve_id = wg.code AND wg.company_id = :cid
                            WHERE wt.root_id = t.id
                                AND wi.involve_type = 'group'
                                AND wi.role = 'responsible'
                                AND array_position(wg.involve_ids, :uid) IS NOT NULL
                                AND (
                                    (:statusWork = 1 AND wt.status IN (0, 1))
                                    OR (:statusWork = 2 AND wt.status IN (2, 3))
                                )
                        )
                    )
                  )
              )
            ORDER BY t.create_date DESC
            """, nativeQuery = true)
    Page<WmsTaskProjection> searchWithTask(
            @Param("cid") Long cid,
            @Param("uid") String uid,
            @Param("keyword") String keyword,
            @Param("taskTypes") Set<String> taskTypes,
            @Param("states") Set<String> states,
            @Param("statuses") Set<Integer> statuses,
            @Param("statusWork") Integer statusWork,
            Pageable pageable
    );

    @Query(value = """
            SELECT
                t.id AS id,
                t.company_id AS companyId,
                t.code AS code,
                t.task_type AS taskType,
                t.org_id AS orgId,
                t.operator_id AS operatorId,
                t.state AS state,
                t.description AS description,
                t.status AS status,
                t.create_by AS createBy,
                t.create_date AS createDate,
                t.update_by AS updateBy,
                t.modified_date AS modifiedDate
            FROM {h-schema}wms_task t
            WHERE t.company_id = :cid
              AND (
                  LOWER(COALESCE(t.code, '')) LIKE CONCAT('%', LOWER(:keyword), '%')
                  OR LOWER(COALESCE(t.operator_id, '')) LIKE CONCAT('%', LOWER(:keyword), '%')
                  OR LOWER(COALESCE(t.description, '')) LIKE CONCAT('%', LOWER(:keyword), '%')
                  OR :keyword = '#'
              )
              AND ('#' IN (:taskTypes) OR t.task_type IN (:taskTypes))
              AND ('#' IN (:states) OR t.state IN (:states))
              AND (-1 IN (:statuses) OR t.status IN (:statuses))
            ORDER BY t.create_date DESC
            """, nativeQuery = true)
    List<WmsTaskProjection> searchAll(
            @Param("cid") Long cid,
            @Param("uid") String uid,
            @Param("keyword") String keyword,
            @Param("taskTypes") Set<String> taskTypes,
            @Param("states") Set<String> states,
            @Param("statuses") Set<Integer> statuses
    );

    @Query(value = """
            SELECT
                t.id AS id,
                t.company_id AS companyId,
                t.code AS code,
                t.task_type AS taskType,
                t.org_id AS orgId,
                t.operator_id AS operatorId,
                t.state AS state,
                t.description AS description,
                t.status AS status,
                t.create_by AS createBy,
                t.create_date AS createDate,
                t.update_by AS updateBy,
                t.modified_date AS modifiedDate
            FROM {h-schema}wms_task t
            WHERE t.company_id = :cid
              AND (
                  LOWER(COALESCE(t.code, '')) LIKE CONCAT('%', LOWER(:keyword), '%')
                  OR LOWER(COALESCE(t.operator_id, '')) LIKE CONCAT('%', LOWER(:keyword), '%')
                  OR LOWER(COALESCE(t.description, '')) LIKE CONCAT('%', LOWER(:keyword), '%')
                  OR :keyword = '#'
              )
              AND ('#' IN (:taskTypes) OR t.task_type IN (:taskTypes))
              AND ('#' IN (:states) OR t.state IN (:states))
              AND (-1 IN (:statuses) OR t.status IN (:statuses))
              AND (
                  (:statusWork = 0 AND t.create_by = :uid)
                   OR (:statusWork IN (1, 2)
                    AND (
                        EXISTS (
                            SELECT 1
                            FROM {h-schema}workflow_task wt
                            INNER JOIN {h-schema}workflow_task_involve wi ON wt.id = wi.task_id
                            WHERE wt.root_id = t.id
                                AND wi.involve_type = 'user'
                                AND wi.role = 'responsible'
                                AND wi.involve_id = :uid
                                AND (
                                    (:statusWork = 1 AND wt.status IN (0, 1))
                                    OR (:statusWork = 2 AND wt.status IN (2, 3))
                                )
                        )
                        OR EXISTS (
                            SELECT 1
                            FROM {h-schema}workflow_task wt
                            INNER JOIN {h-schema}workflow_task_involve wi ON wt.id = wi.task_id
                            INNER JOIN {h-schema}workflow_group wg ON wi.involve_id = wg.code AND wg.company_id = :cid
                            WHERE wt.root_id = t.id
                                AND wi.involve_type = 'group'
                                AND wi.role = 'responsible'
                                AND array_position(wg.involve_ids, :uid) IS NOT NULL
                                AND (
                                    (:statusWork = 1 AND wt.status IN (0, 1))
                                    OR (:statusWork = 2 AND wt.status IN (2, 3))
                                )
                        )
                    )
                  )
              )
            ORDER BY t.create_date DESC
            """, nativeQuery = true)
    List<WmsTaskProjection> searchWithTask(
            @Param("cid") Long cid,
            @Param("uid") String uid,
            @Param("keyword") String keyword,
            @Param("taskTypes") Set<String> taskTypes,
            @Param("states") Set<String> states,
            @Param("statuses") Set<Integer> statuses,
            @Param("statusWork") Integer statusWork
    );

    @Query(value = """
            SELECT
                COUNT(t.id) AS countAll,
                COALESCE(SUM(
                    CASE WHEN (EXISTS (
                        SELECT 1
                        FROM {h-schema}workflow_task wt
                        INNER JOIN {h-schema}workflow_task_involve wi ON wt.id = wi.task_id
                        WHERE wt.root_id = t.id
                            AND wi.involve_type = 'user'
                            AND wi.role = 'responsible'
                            AND wi.involve_id = :uid
                            AND wt.status IN (0, 1)
                    ) OR EXISTS (
                        SELECT 1
                        FROM {h-schema}workflow_task wt
                        INNER JOIN {h-schema}workflow_task_involve wi ON wt.id = wi.task_id
                        INNER JOIN {h-schema}workflow_group wg ON wi.involve_id = wg.code AND wg.company_id = :cid
                        WHERE wt.root_id = t.id
                          AND wi.involve_type = 'group'
                          AND wi.role = 'responsible'
                          AND array_position(wg.involve_ids, :uid) IS NOT NULL
                          AND wt.status IN (0, 1)
                    )) THEN 1 ELSE 0 END
                ), 0) AS countPending,
                COALESCE(SUM(
                    CASE WHEN (EXISTS (
                        SELECT 1
                        FROM {h-schema}workflow_task wt
                        INNER JOIN {h-schema}workflow_task_involve wi ON wt.id = wi.task_id
                        WHERE wt.root_id = t.id
                            AND wi.involve_type = 'user'
                            AND wi.role = 'responsible'
                            AND wi.involve_id = :uid
                            AND wt.status IN (2, 3)
                    ) OR EXISTS (
                        SELECT 1
                        FROM {h-schema}workflow_task wt
                        INNER JOIN {h-schema}workflow_task_involve wi ON wt.id = wi.task_id
                        INNER JOIN {h-schema}workflow_group wg ON wi.involve_id = wg.code AND wg.company_id = :cid
                        WHERE wt.root_id = t.id
                          AND wi.involve_type = 'group'
                          AND wi.role = 'responsible'
                          AND array_position(wg.involve_ids, :uid) IS NOT NULL
                          AND wt.status IN (2, 3)
                    )) THEN 1 ELSE 0 END
                ), 0) AS countApproved,
                COALESCE(SUM(
                    CASE WHEN t.create_by = :uid THEN 1 ELSE 0 END
                ), 0) AS countRequest
            FROM {h-schema}wms_task t
            WHERE t.company_id = :cid
              AND ('#' IN (:taskTypes) OR t.task_type IN (:taskTypes))
              AND (
                   (t.create_by = :uid)
                   OR (EXISTS (
                        SELECT 1
                        FROM {h-schema}workflow_task wt
                        INNER JOIN {h-schema}workflow_task_involve wi ON wt.id = wi.task_id
                        WHERE wt.root_id = t.id
                            AND wi.involve_type = 'user'
                            AND wi.role = 'responsible'
                            AND wi.involve_id = :uid)
                   )
                   OR EXISTS (
                        SELECT 1
                        FROM {h-schema}workflow_task wt
                        INNER JOIN {h-schema}workflow_task_involve wi ON wt.id = wi.task_id
                        INNER JOIN {h-schema}workflow_group wg ON wi.involve_id = wg.code AND wg.company_id = :cid
                        WHERE wt.root_id = t.id
                          AND wi.involve_type = 'group'
                          AND wi.role = 'responsible'
                          AND array_position(wg.involve_ids, :uid) IS NOT NULL
                   )
              )
            """, nativeQuery = true)
    TaskCountResponse countTaskSummary(
            @Param("cid") Long cid,
            @Param("uid") String uid,
            @Param("taskTypes") Set<String> taskTypes
    );
}
