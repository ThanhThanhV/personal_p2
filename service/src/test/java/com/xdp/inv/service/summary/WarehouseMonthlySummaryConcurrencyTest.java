package com.xdp.inv.service.summary;

import com.xdp.inv.dto.request.WarehouseMonthlySummaryRequest;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.inv.job.service.business.PartitionMaintenanceService;
import com.xdp.inv.repository.WarehouseMonthlySummaryRepo;
import com.xdp.inv.migrate.service.revalue.InventoryRevalueService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import org.junit.jupiter.api.Test;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import jakarta.persistence.EntityManager;
import org.springframework.transaction.PlatformTransactionManager;

import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

class WarehouseMonthlySummaryConcurrencyTest {

    @Test
    void rejectsASecondRequestForTheSameCompany() throws Exception {
        WarehouseMonthlySummaryRepo repo = mock(WarehouseMonthlySummaryRepo.class);
        NamedParameterJdbcTemplate jdbc = mock(NamedParameterJdbcTemplate.class);
        RedissonClient redisson = mock(RedissonClient.class);
        PlatformTransactionManager transactionManager = mock(PlatformTransactionManager.class);
        PartitionMaintenanceService partitionMaintenanceService = mock(PartitionMaintenanceService.class);
        EntityManager entityManager = mock(EntityManager.class);
        RLock lock = mock(RLock.class);
        when(redisson.getLock("lock:inventory-valuation:company:100")).thenReturn(lock);
        when(lock.tryLock(5, TimeUnit.SECONDS)).thenReturn(false);

        WarehouseMonthlySummaryService service = new WarehouseMonthlySummaryService(
                repo, jdbc, redisson, transactionManager, partitionMaintenanceService, entityManager,
                mock(InventoryRevalueService.class), mock(MdInventoryCatalog.class), new ObjectMapper());

        assertThatThrownBy(() -> service.executeRebuild(
                RequestContext.of(100L, "tester"),
                WarehouseMonthlySummaryRequest.builder().year(2026).month(8).build()))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("Đang có tiến trình");

        verify(lock).tryLock(5, TimeUnit.SECONDS);
        verify(lock, never()).unlock();
        verify(partitionMaintenanceService)
                .createWarehouseMonthlySummaryPartition(java.time.LocalDate.of(2026, 8, 1));
        verifyNoInteractions(repo, transactionManager);
    }
}
