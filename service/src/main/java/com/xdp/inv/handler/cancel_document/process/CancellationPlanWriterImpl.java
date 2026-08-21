package com.xdp.inv.handler.cancel_document.process;

import com.xdp.inv.handler.cancel_document.DocumentResult;
import com.xdp.inv.repository.custom.*;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.tenant.TenantManager;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.namedparam.SqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import javax.sql.DataSource;
import java.sql.Connection;
import java.util.*;
import java.util.stream.Collectors;

/**
 * Bộ ghi duy nhất của luồng V2. Mỗi nhóm master/history được batch-save đúng một lần,
 * các lịch sử phía sau được batch-update từ kế hoạch đã tính sẵn trên cùng connection.
 */
@Service
@RequiredArgsConstructor
public class CancellationPlanWriterImpl implements CancellationPlanWriter {

    private static final int BATCH_SIZE = 3_500;
    private final TenantManager tenantManager;
    private final DataSource springDataSource;
    private final InventoryCancellationPlanner planner;
    private final CancellationHistoryCreateDateWriter historyCreateDateWriter;
    private final ItemWarehouseCustomRepo warehouseRepo;
    private final ItemWarehouseHistoryCustomRepo warehouseHistoryRepo;
    private final ItemSiteCustomRepo siteRepo;
    private final ItemSiteHistoryCustomRepo siteHistoryRepo;
    private final LotMasterCustomRepo lotRepo;
    private final LotHistoryCustomRepo lotHistoryRepo;

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void write(RequestContext context, List<InvHeaderDTO> headers, DocumentResult result,
                      AfterCommit afterCommit) {
        DataSource dataSource = springDataSource;
        try {
            tenantManager.setCurrentTenant(context.getCompanyId().toString());
        } catch (Exception e) {
            throw new IllegalStateException("Cannot resolve tenant datasource for cancellation", e);
        }
        Connection connection = DataSourceUtils.getConnection(dataSource);
        try {
            // Chốt timestamp trước planner để replay và dữ liệu lưu có cùng thứ tự.
            historyCreateDateWriter.prepare(connection, context, result);
            // Hoàn tất toàn bộ phép tính và kiểm tra âm trước lần ghi repository đầu tiên.
            CancellationPlan plan = planner.prepare(connection, context, result);

            // Custom repository dùng PreparedStatement.addBatch và tự chia chunk 3.500 dòng.
            if (!result.getItemWarehouses().isEmpty())
                warehouseRepo.processSaveAll(connection, context, result.getItemWarehouses());
            if (!result.getItemWarehouseHistories().isEmpty())
                warehouseHistoryRepo.processSaveAll(connection, context, result.getItemWarehouseHistories());
            if (!result.getItemSites().isEmpty())
                siteRepo.processSaveAll(connection, context, result.getItemSites());
            if (!result.getItemSiteHistories().isEmpty())
                siteHistoryRepo.processSaveAll(connection, context, result.getItemSiteHistories());
            if (!result.getLotMasters().isEmpty())
                lotRepo.processSaveAll(connection, context, result.getLotMasters());
            if (!result.getLotHistories().isEmpty())
                lotHistoryRepo.processSaveAll(connection, context, result.getLotHistories());

            // Repository dùng chung giữ nguyên; chỉ history vừa sinh bởi cancel được cấp timestamp riêng.
            historyCreateDateWriter.rewrite(connection, context, result);

            var jdbc = CancellationSql.jdbc(connection);
            writePlanBatches(jdbc, plan);
            Set<Long> headerIds = headers.stream().map(InvHeaderDTO::getId).filter(Objects::nonNull)
                    .collect(Collectors.toSet());
            if (!headerIds.isEmpty()) {
                Map<String, Object> params = Map.of("companyId", context.getCompanyId(),
                        "headerIds", headerIds, "requester", requester(context));
                jdbc.update("""
                        UPDATE scm_inv_service.inv_header SET status=1,update_by=:requester,modified_date=NOW()
                        WHERE company_id=:companyId AND id IN (:headerIds)
                        """, params);
                jdbc.update("""
                        UPDATE scm_inv_service.inv_header source SET canceled=TRUE,update_by=:requester,modified_date=NOW()
                        WHERE source.company_id=:companyId AND source.code IN (
                          SELECT cancel.ref_code FROM scm_inv_service.inv_header cancel
                          WHERE cancel.company_id=:companyId AND cancel.id IN (:headerIds)
                            AND cancel.ref_type='DOCUMENT-CANCEL')
                        """, params);
            }
        } catch (Exception e) {
            throw new IllegalStateException("Cancellation plan was not persisted: " + e.getMessage(), e);
        } finally {
            DataSourceUtils.releaseConnection(connection, dataSource);
        }
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            // Đồng bộ PO/GL chỉ được phép chạy sau khi dữ liệu tồn kho đã commit.
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    afterCommit.run(context, headers, result);
                }
            });
        } else {
            afterCommit.run(context, headers, result);
        }
    }

    private String requester(RequestContext context) {
        return context.getRequester() == null || context.getRequester().isBlank()
                ? "system" : context.getRequester();
    }

    /**
     * Chia nhỏ batch lịch sử để không giữ mảng parameter quá lớn trong driver JDBC.
     */
    void writePlanBatches(NamedParameterJdbcTemplate jdbc, CancellationPlan plan) {
        for (CancellationPlan.Batch batch : plan.batches()) {
            for (int from = 0; from < batch.rows().size(); from += BATCH_SIZE) {
                int to = Math.min(from + BATCH_SIZE, batch.rows().size());
                jdbc.batchUpdate(batch.sql(), batch.rows().subList(from, to)
                        .toArray(SqlParameterSource[]::new));
            }
        }
    }
}
