package com.xdp.inv.service.summary;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.inv.job.service.business.PartitionMaintenanceService;
import com.xdp.inv.repository.WarehouseMonthlySummaryRepo;
import com.xdp.inv.migrate.service.revalue.InventoryRevalueService;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.redisson.api.RedissonClient;
import org.springframework.jdbc.core.ResultSetExtractor;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;

import java.time.Instant;
import java.time.YearMonth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class WarehouseMonthlySummaryCancellationRangeTest {

    @Test
    void findsTheOriginalMonthForBothGrAndGiCancellationDocuments() {
        NamedParameterJdbcTemplate jdbc = mock(NamedParameterJdbcTemplate.class);
        when(jdbc.query(argThat(sql -> sql != null
                        && sql.contains("cancel_header.transaction IN ('GR', 'GI')")
                        && sql.contains("original.transaction = cancel_header.transaction")),
                anyMap(), org.mockito.ArgumentMatchers.<ResultSetExtractor<Instant>>any()))
                .thenReturn(Instant.parse("2026-05-15T00:00:00Z"));

        WarehouseMonthlySummaryService service = new WarehouseMonthlySummaryService(
                mock(WarehouseMonthlySummaryRepo.class), jdbc, mock(RedissonClient.class),
                mock(PlatformTransactionManager.class), mock(PartitionMaintenanceService.class),
                mock(EntityManager.class), mock(InventoryRevalueService.class), mock(MdInventoryCatalog.class), new ObjectMapper());

        assertThat(service.resolveEarliestCancelledDocumentMonth(
                137L, YearMonth.of(2026, 8), YearMonth.of(2026, 8)))
                .contains(YearMonth.of(2026, 5));
    }
}
