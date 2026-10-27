package com.xdp.inv.migrate.service.gi;

import com.xdp.inv.service.header.InvHeaderWriter;
import com.xdp.inv.service.InvHeaderService;
import com.xdp.inv.service.RedisLockService;
import com.xdp.inv.handler.sync_calculation.CalculationHandlerFactory;
import com.xdp.inv.integration.IntegrationService;
import com.xdp.inv.integration.dto.GlSyncResult;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.never;

@ExtendWith(MockitoExtension.class)
class GiStuckApprovalRepairServiceTest {
    @Mock NamedParameterJdbcTemplate jdbc;
    @Mock RedisLockService locks;
    @Mock TransactionTemplate transactions;
    @Mock InvHeaderService headers;
    @Mock CalculationHandlerFactory calculations;
    @Mock IntegrationService integration;
    @Mock InvHeaderWriter headerWriter;

    @Test
    void blocksRealWmsRequestEvenWhenOldReleaseMarkerExists() {
        Map<String, Object> header = header();
        header.put("request_source_type", "WMS_REQUEST");
        when(jdbc.queryForList(anyString(), anyMap())).thenReturn(List.of(header));

        var service = new GiStuckApprovalRepairService(jdbc, locks, transactions, headers,
                calculations, integration, headerWriter);
        assertEquals("BLOCKED", service.check(RequestContext.of(1L, "tester"),
                List.of(10L)).getFirst().get("state"));
    }

    @Test
    void blocksExplicitLocalWmsModeWithoutRequestReference() {
        Map<String, Object> header = header();
        header.put("execution_mode", "LOCAL_WMS");
        when(jdbc.queryForList(anyString(), anyMap())).thenReturn(List.of(header));

        var service = new GiStuckApprovalRepairService(jdbc, locks, transactions, headers,
                calculations, integration, headerWriter);
        assertEquals("BLOCKED", service.check(RequestContext.of(1L, "tester"),
                List.of(10L)).getFirst().get("state"));
    }

    @Test
    void blocksReferenceToWmsRequestEvenWhenSourceTypeSaysDirect() {
        when(jdbc.queryForList(anyString(), anyMap())).thenReturn(List.of(header()));
        when(jdbc.queryForObject(anyString(), anyMap(), eq(Long.class))).thenReturn(1L);

        var service = new GiStuckApprovalRepairService(jdbc, locks, transactions, headers,
                calculations, integration, headerWriter);
        assertEquals("BLOCKED", service.check(RequestContext.of(1L, "tester"),
                List.of(10L)).getFirst().get("state"));
    }

    @Test
    void previewsOnlyAnUnpostedDirectGiWithMatchingReservation() {
        when(jdbc.queryForList(anyString(), anyMap())).thenAnswer(invocation -> {
            String sql = invocation.getArgument(0);
            if (sql.contains("FROM scm_inv_service.inv_header\n")) return List.of(header());
            if (sql.contains("SUM(quantity) quantity"))
                return List.of(Map.of("quantity", new BigDecimal("5"), "row_count", 1L));
            if (sql.contains("FROM scm_inv_service.inv_transaction\n"))
                return List.of(Map.of("id", 11L, "item_id", 12L, "site_id", 13L,
                        "warehouse_id", 14L, "quantity", new BigDecimal("5")));
            if (sql.contains("FROM scm_inv_service.item_warehouse_allocation a")) {
                Map<String, Object> allocation = new HashMap<>();
                allocation.put("id", 21L);
                allocation.put("transaction_id", 11L);
                allocation.put("item_warehouse_id", 22L);
                allocation.put("state", "HOLD");
                allocation.put("reserved_quantity", new BigDecimal("5"));
                allocation.put("executed_quantity", BigDecimal.ZERO);
                allocation.put("remaining_quantity", new BigDecimal("5"));
                allocation.put("on_hand", new BigDecimal("10"));
                allocation.put("available", new BigDecimal("5"));
                allocation.put("allocated", new BigDecimal("5"));
                allocation.put("allocated_gi", new BigDecimal("5"));
                allocation.put("allocated_so", BigDecimal.ZERO);
                allocation.put("allocated_transfer", BigDecimal.ZERO);
                return List.of(allocation);
            }
            return List.of();
        });
        when(jdbc.queryForObject(anyString(), anyMap(), eq(Long.class))).thenReturn(0L);

        var service = new GiStuckApprovalRepairService(jdbc, locks, transactions, headers,
                calculations, integration, headerWriter);
        assertEquals("ELIGIBLE", service.check(RequestContext.of(1L, "tester"),
                List.of(10L)).getFirst().get("state"));
    }

    @Test
    void blocksCombinedReservationsThatExceedTheSharedWarehouseBalance() {
        when(jdbc.queryForList(anyString(), anyMap())).thenAnswer(invocation -> {
            String sql = invocation.getArgument(0);
            if (sql.contains("FROM scm_inv_service.inv_header\n")) return List.of(header());
            if (sql.contains("FROM scm_inv_service.inv_transaction\n"))
                return List.of(Map.of("id", 11L, "item_id", 12L, "site_id", 13L,
                        "warehouse_id", 14L, "quantity", new BigDecimal("10")));
            if (sql.contains("FROM scm_inv_service.item_warehouse_allocation a")) {
                Map<String, Object> first = allocation();
                first.put("on_hand", new BigDecimal("8"));
                first.put("available", new BigDecimal("3"));
                Map<String, Object> second = new HashMap<>(first);
                second.put("id", 23L);
                return List.of(first, second);
            }
            return List.of();
        });
        when(jdbc.queryForObject(anyString(), anyMap(), eq(Long.class))).thenReturn(0L);

        var service = new GiStuckApprovalRepairService(jdbc, locks, transactions, headers,
                calculations, integration, headerWriter);
        Map<String, Object> result = service.check(RequestContext.of(1L, "tester"),
                List.of(10L)).getFirst();
        assertEquals("BLOCKED", result.get("state"));
        assertEquals("Warehouse master disagrees with reservation", result.get("reason"));
    }

    @Test
    void retriesGlOnlyAfterPostingTransactionCommits() {
        Map<String, Object> header = header();
        header.put("repaired_marker", "true");
        when(jdbc.queryForList(anyString(), anyMap())).thenAnswer(invocation -> {
            String sql = invocation.getArgument(0);
            return sql.contains("FROM scm_inv_service.inv_header\n")
                    ? List.of(header) : List.of();
        });
        when(jdbc.queryForObject(anyString(), anyMap(), eq(Long.class)))
                .thenAnswer(invocation -> {
                    String sql = invocation.getArgument(0);
                    return sql.contains("FROM scm_inv_service.item_warehouse_history\n")
                            || sql.contains("FROM scm_inv_service.item_site_history\n")
                            || sql.contains("FROM scm_inv_service.lot_history\n")
                            || sql.contains("FROM scm_inv_service.lot_transaction\n") ? 1L : 0L;
                });
        AtomicBoolean committed = new AtomicBoolean(false);
        when(transactions.execute(any())).thenAnswer(invocation -> {
            org.springframework.transaction.support.TransactionCallback<?> callback =
                    invocation.getArgument(0);
            Object result = callback.doInTransaction(null);
            committed.set(true);
            return result;
        });
        when(locks.executeMultiLock(any(), any(), eq(2), eq(100L)))
                .thenAnswer(invocation -> ((Supplier<?>) invocation.getArgument(1)).get());
        when(integration.syncErpGL(any(), eq(10L))).thenAnswer(invocation -> {
            assertEquals(true, committed.get());
            return GlSyncResult.success(10L);
        });
        when(jdbc.update(anyString(), anyMap())).thenReturn(1);

        var service = new GiStuckApprovalRepairService(jdbc, locks, transactions, headers,
                calculations, integration, headerWriter);
        assertEquals("REPAIRED_GL_SUCCESS", service.repair(
                RequestContext.of(1L, "tester"), List.of(10L)).getFirst().get("state"));
        verify(integration).syncErpGL(any(), eq(10L));
    }

    @Test
    void postsEligibleGiOnceAndSynchronizesGlAfterCommit() {
        AtomicBoolean posted = new AtomicBoolean(false);
        AtomicBoolean committed = new AtomicBoolean(false);
        when(jdbc.queryForList(anyString(), anyMap())).thenAnswer(invocation -> {
            String sql = invocation.getArgument(0);
            if (sql.contains("SUM(quantity) quantity"))
                return List.of(Map.of("quantity", new BigDecimal("5"), "row_count", 1L));
            if (sql.contains("SELECT DISTINCT lot_id")) return List.of(Map.of("lot_id", 15L));
            if (sql.contains("SELECT item_id, site_id, warehouse_id, location_id"))
                return List.of(Map.of("item_id", 12L, "site_id", 13L, "warehouse_id", 14L));
            if (sql.contains("FOR UPDATE")) return List.of();
            if (sql.contains("FROM scm_inv_service.inv_header\n")) return List.of(header());
            if (sql.contains("FROM scm_inv_service.inv_transaction\n"))
                return List.of(Map.of("id", 11L, "item_id", 12L, "site_id", 13L,
                        "warehouse_id", 14L, "quantity", new BigDecimal("5")));
            if (sql.contains("FROM scm_inv_service.item_warehouse_allocation a"))
                return List.of(allocation());
            return List.of();
        });
        when(jdbc.queryForObject(anyString(), anyMap(), eq(Long.class)))
                .thenAnswer(invocation -> {
                    String sql = invocation.getArgument(0);
                    if (sql.contains("FROM scm_inv_service.item_warehouse_history\n")
                            || sql.contains("FROM scm_inv_service.item_site_history\n")
                            || sql.contains("FROM scm_inv_service.lot_history\n"))
                        return posted.get() ? 1L : 0L;
                    if (sql.contains("FROM scm_inv_service.lot_transaction\n")) return 1L;
                    return 0L;
                });
        when(transactions.execute(any())).thenAnswer(invocation -> {
            org.springframework.transaction.support.TransactionCallback<?> callback =
                    invocation.getArgument(0);
            Object result = callback.doInTransaction(null);
            committed.set(true);
            return result;
        });
        when(locks.executeMultiLock(any(), any(), eq(2), eq(100L)))
                .thenAnswer(invocation -> ((Supplier<?>) invocation.getArgument(1)).get());
        when(headers.getById(any(), eq(10L))).thenReturn(new InvHeaderDTO());
        when(calculations.calculateDetails(any(), eq("GI"), eq(2), any(), eq(true)))
                .thenAnswer(invocation -> {
                    posted.set(true);
                    return Map.of("status", "success");
                });
        when(jdbc.update(anyString(), anyMap())).thenReturn(1);
        when(integration.syncErpGL(any(), eq(10L))).thenAnswer(invocation -> {
            assertEquals(true, committed.get());
            return GlSyncResult.success(10L);
        });

        var service = new GiStuckApprovalRepairService(jdbc, locks, transactions, headers,
                calculations, integration, headerWriter);
        assertEquals("REPAIRED_GL_SUCCESS", service.repair(
                RequestContext.of(1L, "tester"), List.of(10L)).getFirst().get("state"));
        verify(calculations).calculateDetails(any(), eq("GI"), eq(2), any(), eq(true));
        verify(headerWriter).post(any(), any());
        verify(integration).syncErpGL(any(), eq(10L));
    }

    @Test
    void neverCalculatesRealWmsRequest() {
        Map<String, Object> header = header();
        header.put("request_source_type", "WMS_REQUEST");
        when(jdbc.queryForList(anyString(), anyMap())).thenAnswer(invocation -> {
            String sql = invocation.getArgument(0);
            return sql.contains("FROM scm_inv_service.inv_header\n")
                    ? List.of(header) : List.of();
        });
        when(transactions.execute(any())).thenAnswer(invocation -> {
            org.springframework.transaction.support.TransactionCallback<?> callback =
                    invocation.getArgument(0);
            return callback.doInTransaction(null);
        });
        when(locks.executeMultiLock(any(), any(), eq(2), eq(100L)))
                .thenAnswer(invocation -> ((Supplier<?>) invocation.getArgument(1)).get());

        var service = new GiStuckApprovalRepairService(jdbc, locks, transactions, headers,
                calculations, integration, headerWriter);
        assertEquals("BLOCKED", service.repair(RequestContext.of(1L, "tester"),
                List.of(10L)).getFirst().get("state"));
        verify(calculations, never()).calculateDetails(any(), any(), any(), any(), eq(true));
    }

    private Map<String, Object> allocation() {
        Map<String, Object> allocation = new HashMap<>();
        allocation.put("id", 21L);
        allocation.put("transaction_id", 11L);
        allocation.put("item_warehouse_id", 22L);
        allocation.put("state", "HOLD");
        allocation.put("reserved_quantity", new BigDecimal("5"));
        allocation.put("executed_quantity", BigDecimal.ZERO);
        allocation.put("remaining_quantity", new BigDecimal("5"));
        allocation.put("on_hand", new BigDecimal("10"));
        allocation.put("available", new BigDecimal("5"));
        allocation.put("allocated", new BigDecimal("5"));
        allocation.put("allocated_gi", new BigDecimal("5"));
        allocation.put("allocated_so", BigDecimal.ZERO);
        allocation.put("allocated_transfer", BigDecimal.ZERO);
        return allocation;
    }

    private Map<String, Object> header() {
        Map<String, Object> result = new HashMap<>();
        result.put("id", 10L);
        result.put("code", "GI-10");
        result.put("status", 1);
        result.put("transaction", "GI");
        result.put("request_source_type", "DIRECT");
        result.put("execution_state", "RELEASED_FOR_PICKING");
        return result;
    }
}
