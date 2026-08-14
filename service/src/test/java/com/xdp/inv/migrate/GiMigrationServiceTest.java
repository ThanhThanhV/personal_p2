package com.xdp.inv.migrate;

import com.xdp.inv.service.PoReceivingBalanceService;
import com.xdp.lib.dto.RequestContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

import java.util.Collections;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class GiMigrationServiceTest {

    private NamedParameterJdbcTemplate jdbcTemplate;
    private GiMigrationService service;

    @BeforeEach
    void setUp() {
        jdbcTemplate = mock(NamedParameterJdbcTemplate.class);
        service = new GiMigrationService(jdbcTemplate, mock(PoReceivingBalanceService.class));
        when(jdbcTemplate.queryForList(contains("FROM scm_inv_service.inv_header"), anyMap()))
                .thenReturn(List.of(Map.of("id", 100L, "code", "GI-001", "transaction", "GI", "status", 1)));
        when(jdbcTemplate.queryForList(contains("item_warehouse_history"), anyMap(), eq(Long.class)))
                .thenReturn(Collections.emptyList());
        when(jdbcTemplate.queryForList(contains("item_site_history"), anyMap(), eq(Long.class)))
                .thenReturn(Collections.emptyList());
        when(jdbcTemplate.queryForList(contains("lot_history"), anyMap(), eq(Long.class)))
                .thenReturn(Collections.emptyList());
        when(jdbcTemplate.queryForList(contains("ref_usage"), anyMap(), eq(String.class)))
                .thenReturn(Collections.emptyList());
    }

    @Test
    void rollbackGi_checkReturnsAffectedDataWithoutWriting() {
        MigrateRequest.RollbackGiRequest request = MigrateRequest.RollbackGiRequest.builder()
                .key("vip.hieuboy").code("GI-001").check(true).build();

        Map<String, Object> result = service.rollbackGi(RequestContext.of(10L, "tester"), request);

        assertThat(result).containsEntry("checkOnly", true)
                .containsEntry("invHeaderId", 100L)
                .containsEntry("targetStatus", 5)
                .containsEntry("historyRowsExist", false);
        verify(jdbcTemplate, never()).update(anyString(), anyMap());
    }

    @Test
    void rollbackGi_withoutHistoryStillMovesVoucherToDraftForReapproval() {
        MigrateRequest.RollbackGiRequest request = MigrateRequest.RollbackGiRequest.builder()
                .key("vip.hieuboy").code("GI-001").check(false).build();

        Map<String, Object> result = service.rollbackGi(RequestContext.of(10L, "tester"), request);

        assertThat(result).containsEntry("checkOnly", false)
                .containsEntry("targetStatus", 5)
                .containsEntry("readyForRegenerationOrApproval", true);
        verify(jdbcTemplate).update(contains("UPDATE scm_inv_service.inv_header SET status = 5"), anyMap());
        verify(jdbcTemplate).update(contains("UPDATE scm_inv_service.inv_transaction SET status = 1"), anyMap());
        verify(jdbcTemplate).update(contains("UPDATE scm_inv_service.lot_transaction SET status = 5"), anyMap());
        verify(jdbcTemplate).update(contains("UPDATE scm_inv_service.inv_accounting SET status = 5"), anyMap());
    }
}
