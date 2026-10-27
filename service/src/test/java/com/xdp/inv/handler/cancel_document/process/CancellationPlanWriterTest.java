package com.xdp.inv.handler.cancel_document.process;

import com.xdp.inv.service.header.InvHeaderWriter;
import com.xdp.inv.handler.cancel_document.DocumentResult;
import com.xdp.inv.repository.custom.*;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.tenant.TenantManager;
import com.xdp.scm_inv.sdk.dto.*;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.mockito.ArgumentCaptor;
import com.zaxxer.hikari.HikariDataSource;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.namedparam.SqlParameterSource;

import javax.sql.DataSource;
import java.sql.Connection;
import java.util.List;

import static org.mockito.Mockito.*;

class CancellationPlanWriterTest {
    @Test
    void splitsLargeHistoryUpdateIntoBatchesOf3500() {
        CancellationPlanWriterImpl writer = new CancellationPlanWriterImpl(
                null, null, null, null, null, null, null, null, null, null, null);
        NamedParameterJdbcTemplate jdbc = mock(NamedParameterJdbcTemplate.class);
        List<MapSqlParameterSource> rows = java.util.stream.IntStream.range(0, 7_001)
                .mapToObj(index -> new MapSqlParameterSource("id", index)).toList();

        writer.writePlanBatches(jdbc, new CancellationPlan(List.of(
                new CancellationPlan.Batch("UPDATE history", rows))));

        ArgumentCaptor<SqlParameterSource[]> captor = ArgumentCaptor.forClass(SqlParameterSource[].class);
        verify(jdbc, times(3)).batchUpdate(eq("UPDATE history"), captor.capture());
        org.assertj.core.api.Assertions.assertThat(captor.getAllValues())
                .extracting(array -> array.length).containsExactly(3_500, 3_500, 1);
    }

    @Test
    void completesPlanBeforeFirstRepositoryWrite() throws Exception {
        TenantManager tenants = mock(TenantManager.class);
        InventoryCancellationPlanner planner = mock(InventoryCancellationPlanner.class);
        CancellationHistoryCreateDateWriter historyCreateDates = mock(CancellationHistoryCreateDateWriter.class);
        ItemWarehouseCustomRepo warehouses = mock(ItemWarehouseCustomRepo.class);
        ItemWarehouseHistoryCustomRepo warehouseHistories = mock(ItemWarehouseHistoryCustomRepo.class);
        ItemSiteCustomRepo sites = mock(ItemSiteCustomRepo.class);
        ItemSiteHistoryCustomRepo siteHistories = mock(ItemSiteHistoryCustomRepo.class);
        LotMasterCustomRepo lots = mock(LotMasterCustomRepo.class);
        LotHistoryCustomRepo lotHistories = mock(LotHistoryCustomRepo.class);
        HikariDataSource dataSource = mock(HikariDataSource.class);
        Connection connection = mock(Connection.class);
        when(tenants.getCurrentDataSource()).thenReturn(dataSource);
        when(dataSource.getConnection()).thenReturn(connection);
        when(connection.getAutoCommit()).thenReturn(true);
        when(planner.prepare(any(), any(), any())).thenReturn(new CancellationPlan(List.of()));
        CancellationPlanWriterImpl writer = new CancellationPlanWriterImpl(tenants, dataSource, planner,
                historyCreateDates, warehouses, warehouseHistories, sites, siteHistories, lots, lotHistories, mock(InvHeaderWriter.class));
        DocumentResult result = new DocumentResult();
        result.setItemWarehouses(List.of(mock(ItemWarehouseDTO.class)));
        result.setItemWarehouseHistories(List.of(mock(ItemWarehouseHistoryDTO.class)));
        result.setItemSites(List.of(mock(ItemSiteDTO.class)));
        result.setItemSiteHistories(List.of(mock(ItemSiteHistoryDTO.class)));
        result.setLotMasters(List.of(mock(LotMasterDTO.class)));
        result.setLotHistories(List.of(mock(LotHistoryDTO.class)));
        RequestContext context = RequestContext.of(10L, "tester");

        writer.write(context, List.of(), result,
                (ctx, headers, calculated) -> { });

        InOrder order = inOrder(historyCreateDates, planner, warehouses, warehouseHistories, sites,
                siteHistories, lots, lotHistories, connection);
        order.verify(historyCreateDates).prepare(connection, context, result);
        order.verify(planner).prepare(connection, context, result);
        order.verify(warehouses).processSaveAll(connection, context, result.getItemWarehouses());
        order.verify(warehouseHistories).processSaveAll(connection, context, result.getItemWarehouseHistories());
        order.verify(sites).processSaveAll(connection, context, result.getItemSites());
        order.verify(siteHistories).processSaveAll(connection, context, result.getItemSiteHistories());
        order.verify(lots).processSaveAll(connection, context, result.getLotMasters());
        order.verify(lotHistories).processSaveAll(connection, context, result.getLotHistories());
        verify(historyCreateDates).rewrite(connection, context, result);
        verify(connection, never()).commit();
    }
}
