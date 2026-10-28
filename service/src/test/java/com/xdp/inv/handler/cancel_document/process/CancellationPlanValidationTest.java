package com.xdp.inv.handler.cancel_document.process;

import com.xdp.inv.handler.cancel_document.DocumentResult;
import com.xdp.inv.repository.custom.ItemSiteCustomRepo;
import com.xdp.inv.repository.custom.ItemSiteHistoryCustomRepo;
import com.xdp.inv.repository.custom.ItemWarehouseCustomRepo;
import com.xdp.inv.repository.custom.ItemWarehouseHistoryCustomRepo;
import com.xdp.inv.repository.custom.LotHistoryCustomRepo;
import com.xdp.inv.repository.custom.LotMasterCustomRepo;
import com.xdp.inv.service.header.InvHeaderWriter;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.tenant.TenantManager;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ValidationCode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.InOrder;

import javax.sql.DataSource;
import java.sql.Connection;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class CancellationPlanValidationTest {
    private final RequestContext context = RequestContext.of(137L, "tester");
    private final TenantManager tenants = mock(TenantManager.class);
    private final DataSource dataSource = mock(DataSource.class);
    private final Connection connection = mock(Connection.class);
    private final InventoryCancellationPlanner planner = mock(InventoryCancellationPlanner.class);
    private final CancellationHistoryCreateDateWriter timestamps = mock(CancellationHistoryCreateDateWriter.class);
    private final ItemWarehouseCustomRepo warehouses = mock(ItemWarehouseCustomRepo.class);
    private final ItemWarehouseHistoryCustomRepo warehouseHistories = mock(ItemWarehouseHistoryCustomRepo.class);
    private final ItemSiteCustomRepo sites = mock(ItemSiteCustomRepo.class);
    private final ItemSiteHistoryCustomRepo siteHistories = mock(ItemSiteHistoryCustomRepo.class);
    private final LotMasterCustomRepo lots = mock(LotMasterCustomRepo.class);
    private final LotHistoryCustomRepo lotHistories = mock(LotHistoryCustomRepo.class);
    private final InvHeaderWriter headers = mock(InvHeaderWriter.class);
    private final CancellationPlanWriterImpl writer = new CancellationPlanWriterImpl(tenants, dataSource, planner,
            timestamps, warehouses, warehouseHistories, sites, siteHistories, lots, lotHistories, headers);

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void previewUsesTheSamePlannerAndNeverWritesEvenOnFailure(boolean fail) throws Exception {
        when(dataSource.getConnection()).thenReturn(connection);
        DocumentResult result = new DocumentResult();
        BusinessException failure = new BusinessException(ValidationCode.inv_header_cancel_negative_warehouse,
                "TPS-TEST - Vật tư kiểm thử", "KHO", "GI-USED", "28/10/2026", "0", "8", "-8", "KG");
        if (fail) {
            when(planner.prepare(connection, context, result)).thenThrow(failure);
            assertThatThrownBy(() -> writer.validate(context, result)).isSameAs(failure);
        } else {
            when(planner.prepare(connection, context, result)).thenReturn(new CancellationPlan(List.of()));
            writer.validate(context, result);
        }
        InOrder order = inOrder(timestamps, planner);
        order.verify(timestamps).prepare(connection, context, result);
        order.verify(planner).prepare(connection, context, result);
        verify(timestamps, never()).rewrite(any(), any(), any());
        verifyNoInteractions(warehouses, warehouseHistories, sites, siteHistories, lots, lotHistories, headers);
        verify(connection, never()).commit();
        verify(connection, never()).rollback();
        verify(connection).close();
        verify(tenants).setCurrentTenant("137");
    }

    @Test
    void finalWritePreservesTheBusinessErrorBeforeAnyStockUpdate() throws Exception {
        when(dataSource.getConnection()).thenReturn(connection);
        DocumentResult result = new DocumentResult();
        BusinessException failure = new BusinessException(ValidationCode.inv_header_cancel_invalid_site_value);
        when(planner.prepare(connection, context, result)).thenThrow(failure);
        assertThatThrownBy(() -> writer.write(context, List.of(), result, (ctx, docs, data) -> {
            throw new AssertionError("Integration callback must not run for an invalid plan");
        })).isSameAs(failure);
        verifyNoInteractions(warehouses, warehouseHistories, sites, siteHistories, lots, lotHistories, headers);
        verify(timestamps, never()).rewrite(any(), any(), any());
        verify(connection).close();
    }
}
