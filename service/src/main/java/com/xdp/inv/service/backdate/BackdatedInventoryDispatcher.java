package com.xdp.inv.service.backdate;

import com.xdp.lib.tenant.TenantManager;
import com.xdp.lib.dto.RequestContext;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import javax.sql.DataSource;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;

/** Event đánh thức sau commit, polling bù event mất khi pod chết; tenant luôn được đặt lại trên thread nền. */
@Service
@Slf4j
public class BackdatedInventoryDispatcher {
    private final TenantManager tenants;
    private final BackdatedInventoryWorker worker;
    private final BackdatedInventoryQueue queue;
    private final ExecutorService executor;
    private final Set<Long> running = ConcurrentHashMap.newKeySet();
    @Value("${DB_SCHEMA:scm_inv_service}")
    private String schema = "scm_inv_service";

    public BackdatedInventoryDispatcher(TenantManager tenants, BackdatedInventoryWorker worker,
                                       BackdatedInventoryQueue queue,
                                       @Qualifier("inventoryReplayPool") ExecutorService executor) {
        this.tenants = tenants;
        this.worker = worker;
        this.queue = queue;
        this.executor = executor;
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void committed(BackdatedInventoryQueue.Committed event) {
        dispatch(event.companyId());
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void retryEnrollment(BackdatedInventoryQueue.EnrollmentFailed event) {
        try {
            executor.submit(() -> {
                try {
                    tenants.setCurrentTenant(event.companyId().toString());
                    worker.retryEnrollment(queue, event);
                    dispatch(event.companyId());
                } catch (Exception failure) {
                    log.error("BACKDATE_ENROLLMENT_FAILED companyId={} documents={}. Phiếu đã ghi sổ, cần đối soát replay.",
                            event.companyId(), event.documents(), failure);
                } finally {
                    RequestContext.clear();
                    tenants.clear();
                }
            });
        } catch (RuntimeException rejected) {
            log.error("BACKDATE_ENROLLMENT_REJECTED companyId={} documents={}. Phiếu đã ghi sổ, cần đối soát replay.",
                    event.companyId(), event.documents(), rejected);
        }
    }

    public void dispatch(Long companyId) {
        if (!running.add(companyId)) {
            return;
        }
        try {
            executor.submit(() -> {
                try {
                    tenants.setCurrentTenant(companyId.toString());
                    worker.drain(companyId);
                } catch (Exception failure) {
                    log.error("Worker lịch sử kho sẽ được polling lại, companyId={}", companyId, failure);
                } finally {
                    RequestContext.clear();
                    tenants.clear();
                    running.remove(companyId);
                }
            });
        } catch (RuntimeException rejected) {
            running.remove(companyId);
            // Yêu cầu đã nằm trong DB; pool đầy không làm HTTP phê duyệt báo thất bại sau commit.
            log.error("Chờ polling yêu cầu lịch sử kho, companyId={}", companyId, rejected);
        }
    }

    @Scheduled(fixedDelayString = "${scm.inventory.backdate.poll-ms:30000}", initialDelayString = "${scm.inventory.backdate.initial-delay-ms:30000}")
    public void recover() {
        if (!schema.matches("[a-zA-Z_][a-zA-Z_0-9]*")) {
            throw new IllegalStateException("Invalid Inventory schema");
        }
        Set<DataSource> sources = new HashSet<>();
        sources.add(tenants.getDefaultDatasource());
        tenants.getTenantDataSources().values().stream().filter(DataSource.class::isInstance)
                .map(DataSource.class::cast).forEach(sources::add);
        for (DataSource source : sources) {
            try {
                List<Long> companies = new JdbcTemplate(source).queryForList("""
                        SELECT DISTINCT company_id FROM %s.log_sync_data
                        WHERE type='INV-BACKDATE' AND state='INIT' AND replay_payload IS NOT NULL LIMIT 100
                        """.formatted(schema), Long.class);
                companies.forEach(this::dispatch);
            } catch (RuntimeException failure) {
                log.warn("Chưa đọc được hàng đợi lịch sử kho trên datasource", failure);
            }
        }
    }
}
