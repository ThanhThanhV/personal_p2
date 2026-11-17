package com.xdp.inv.controller;

import com.xdp.inv.service.report.WarehouseInventoryService;
import com.xdp.inv.service.report.InventoryInboundOutboundService;
import com.xdp.inv.service.report.InventoryLedgerService;
import com.xdp.inv.service.report.ItemHistoryReportService;
import com.xdp.inv.service.report.InventoryAgeReportService;
import com.xdp.inv.service.report.InventoryWarehouseTypeReportService;
import com.xdp.inv.service.report.AverageCostByFactoryService;
import com.xdp.inv.service.report.SlowMovingReportService;
import com.xdp.inv.service.report.InventoryReportDetailService;
import com.xdp.inv.service.report.InventoryClosingStockService;
import com.xdp.inv.dto.report.filter.InventoryReportFilter;
import com.xdp.inv.service.report.InventoryReportService;
import com.xdp.inv.service.report.ShiftHandoverReportService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class ReportControllerTest {

    private final InventoryReportService inventoryService = mock(InventoryReportService.class);
    private final ShiftHandoverReportService shiftService = mock(ShiftHandoverReportService.class);
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.standaloneSetup(new ReportController(
                mock(WarehouseInventoryService.class), mock(InventoryInboundOutboundService.class),
                mock(InventoryLedgerService.class), mock(ItemHistoryReportService.class), inventoryService,
                mock(InventoryAgeReportService.class), mock(InventoryWarehouseTypeReportService.class),
                mock(AverageCostByFactoryService.class), shiftService, mock(SlowMovingReportService.class),
                mock(InventoryReportDetailService.class), mock(InventoryClosingStockService.class))).build();
    }

    @Test
    void inventoryReportRemainsAvailable() throws Exception {
        mvc.perform(post("/report/inventory-report").header("cid", "137")
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isOk());
        verify(inventoryService).report(eq(137L), any(InventoryReportFilter.class));
        verifyNoInteractions(shiftService);
    }

    @Test
    void inventoryReportBySiteRemainsAvailable() throws Exception {
        mvc.perform(post("/report/inventory-report-by-site").header("cid", "137")
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isOk());
        verify(inventoryService).reportBySite(eq(137L), any(InventoryReportFilter.class));
        verifyNoInteractions(shiftService);
    }

    @Test
    void shiftHandoverReportRemainsAvailable() throws Exception {
        mvc.perform(post("/report/shift-handover-report").header("cid", "137").header("uid", "user-1")
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isOk());
        verify(shiftService).generateReport(eq(137L), any(InventoryReportFilter.class), eq("user-1"));
        verifyNoInteractions(inventoryService);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "inventory-closing-stock", "inventory-status", "inventory-movement", "inventory-ledger",
            "item-history-report", "inventory-age-report", "inventory-warehouse-type-report",
            "average-cost-by-factory-report", "slow-moving-report", "inventory-report-detail",
            "reports-exist-by-account"
    })
    void restoredLegacyReportsAreRegistered(String endpoint) throws Exception {
        mvc.perform(post("/report/" + endpoint).header("cid", "137")
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isOk());
        verifyNoInteractions(inventoryService, shiftService);
    }
}
