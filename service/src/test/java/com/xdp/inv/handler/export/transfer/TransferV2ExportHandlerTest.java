package com.xdp.inv.handler.export.transfer;

import com.xdp.md.sdk.dto.WarehouseLocationDTO;
import com.xdp.inv.handler.export.ExportHandler;
import com.xdp.inv.handler.export.ExportHandlerFactory;
import com.xdp.inv.handler.export.ExportRequest;
import com.xdp.inv.handler.export.ExportResponse;
import com.xdp.inv.handler.export.ExportResult;
import com.xdp.inv.repository.InvHeaderRepo;
import com.xdp.inv.integration.MdInventoryCatalog;
import org.springframework.test.util.ReflectionTestUtils;
import com.xdp.inv.repository.InvTransactionRepo;
import com.xdp.inv.service.external.ExecuteErpMdService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.md.sdk.dto.SiteDTO;
import com.xdp.md.sdk.dto.WarehouseDTO;
import com.xdp.scm_inv.sdk.dto.erp.AccountRefDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.IdCollector;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class TransferV2ExportHandlerTest {

    @Test
    void registersTransferBusinessTypeWhileSharingTransferTemplate() {
        TransferV2ExportHandler handler = handler(
                mock(InvHeaderRepo.class), mock(InvTransactionRepo.class));

        assertEquals(ApplicationConstants.BusinessType.TRANSFER, handler.getType());
        assertEquals(ApplicationConstants.TemplateType.TRANSFER, handler.getTemplate());
    }

    @Test
    void factoryRoutesTransferHandler() {
        ExportHandler transferV2 = mock(ExportHandler.class);
        when(transferV2.getType()).thenReturn(ApplicationConstants.BusinessType.TRANSFER);

        ExportHandlerFactory factory = new ExportHandlerFactory(List.of(transferV2));
        ExportRequest request = ExportRequest.builder()
                .type(ApplicationConstants.TransactionType.TRANSFER.getValue())
                .ids(Set.of(10L))
                .build();
        RequestContext context = RequestContext.of(1L, "tester");
        ExportResult expected = new ExportResult();
        when(transferV2.process(context, request)).thenReturn(expected);

        ExportResult actual = factory.exportData(context, request);

        assertSame(expected, actual);
        verify(transferV2).process(context, request);
    }

    @Test
    void exportsOnlyTransferHeadersWithInvTransactionSourceAndTarget() {
        InvHeaderRepo headerRepo = mock(InvHeaderRepo.class);
        InvTransactionRepo transactionRepo = mock(InvTransactionRepo.class);
        TransferV2ExportHandler handler = handler(headerRepo, transactionRepo);
        RequestContext context = RequestContext.of(8399534749773824L, "tester");
        Set<Long> ids = Set.of(10L, 20L);

        InvTransactionDTO transferLine = InvTransactionDTO.builder()
                .id(101L)
                .invHeaderId(10L)
                .transaction(ApplicationConstants.TransactionType.TRANSFER.getValue())
                .siteCode("SITE-A")
                .warehouseCode("WH-A")
                .locationCode("A-01")
                .toSiteCode("SITE-B")
                .toWarehouseCode("WH-B")
                .toLocationCode("B-01")
                .build();
        InvTransactionDTO unrelatedLine = InvTransactionDTO.builder()
                .id(201L)
                .invHeaderId(20L)
                .transaction(ApplicationConstants.TransactionType.GI.getValue())
                .build();
        InvHeaderDTO transferHeader = InvHeaderDTO.builder()
                .id(10L)
                .transaction(ApplicationConstants.TransactionType.TRANSFER.getValue())
                .build();
        InvHeaderDTO unrelatedHeader = InvHeaderDTO.builder()
                .id(20L)
                .transaction(ApplicationConstants.TransactionType.GI.getValue())
                .build();

        when(transactionRepo.findTransferByHeaderIds(
                context.getCompanyId(), ids, ApplicationConstants.TransactionType.TRANSFER.getValue()))
                .thenReturn(Stream.of(transferLine, unrelatedLine));
        when(headerRepo.getByIds(context.getCompanyId(), ids))
                .thenReturn(Stream.of(transferHeader, unrelatedHeader));

        List<InvHeaderDTO> result = handler.getHeaders(context, ids);

        assertEquals(1, result.size());
        assertEquals(10L, result.getFirst().getId());
        assertEquals(List.of(transferLine), result.getFirst().getTransactions());
    }

    @Test
    void collectsBothSourceAndTargetReferences() {
        TransferV2ExportHandler handler = handler(
                mock(InvHeaderRepo.class), mock(InvTransactionRepo.class));
        InvTransactionDTO line = InvTransactionDTO.builder()
                .debit("156-DST")
                .credit("156-SRC")
                .locationCode("A-01")
                .toSiteCode("SITE-B")
                .toWarehouseCode("WH-B")
                .toLocationCode("B-01")
                .build();
        IdCollector collector = new IdCollector();

        handler.collectAllId(collector, line);

        assertEquals(Set.of("156-DST", "156-SRC"), collector.getAccountCodes());
        assertEquals(Set.of("A-01", "B-01"), collector.getLocationCodes());
        assertEquals(Set.of("SITE-B"), collector.getSiteCodes());
        assertEquals(Set.of("WH-B"), collector.getWarehouseCodes());
    }

    @Test
    void bindsSourceTargetAccountingAndSpecificLotToExportRow() {
        TransferV2ExportHandler handler = handler(
                mock(InvHeaderRepo.class), mock(InvTransactionRepo.class));
        InvTransactionDTO line = InvTransactionDTO.builder()
                .debit("156-DST")
                .credit("156-SRC")
                .locationCode("A-01")
                .toSiteCode("SITE-B")
                .toWarehouseCode("WH-B")
                .toLocationCode("B-01")
                .lotCode("LOT-001")
                .unitCost(new BigDecimal("12.50"))
                .totalAmount(new BigDecimal("125.00"))
                .description("Move stock")
                .build();
        WarehouseLocationDTO sourceLocation = location("A-01", "Source bin");
        WarehouseLocationDTO targetLocation = location("B-01", "Target bin");
        ExportResponse<InvHeaderDTO> response = new ExportResponse<>();
        response.setAccountDTOMap(Map.of(
                "156-DST", account("156-DST", "Destination inventory"),
                "156-SRC", account("156-SRC", "Source inventory")
        ));
        response.setSiteDTOMap(Map.of("SITE-B", SiteDTO.builder()
                .code("SITE-B").name("Destination site").address("Address B").build()));
        response.setWarehouseDTOMap(Map.of("WH-B", WarehouseDTO.builder()
                .code("WH-B").name("Destination warehouse").build()));
        response.setWarehousePathMap(Map.of(
                "A-01", sourceLocation,
                "B-01", targetLocation
        ));
        Map<String, Object> row = new HashMap<>();

        handler.bindInfoBusinessTransaction(
                RequestContext.of(1L, "tester"), row, new InvHeaderDTO(), line, response);

        assertEquals("156-DST - Destination inventory", row.get("accountDebitName"));
        assertEquals("156-SRC - Source inventory", row.get("accountCreditName"));
        assertEquals("A-01", row.get("locationCode"));
        assertEquals("SITE-B", row.get("toSiteCode"));
        assertEquals("WH-B", row.get("toWarehouseCode"));
        assertEquals("B-01", row.get("toLocationCode"));
        assertEquals("LOT-001", row.get("lotCode"));
        assertEquals(new BigDecimal("125.00"), row.get("totalAmount"));
    }

    private WarehouseLocationDTO location(String code, String name) {
        WarehouseLocationDTO location = mock(WarehouseLocationDTO.class);
        when(location.getCode()).thenReturn(code);
        when(location.getName()).thenReturn(name);
        when(location.getPathCode()).thenReturn(code);
        when(location.getPathName()).thenReturn(name);
        return location;
    }

    private AccountRefDTO account(String code, String name) {
        return AccountRefDTO.builder().accountCode(code).accountName(name).build();
    }

    private TransferV2ExportHandler handler(
            InvHeaderRepo headerRepo,
            InvTransactionRepo transactionRepo
    ) {
        TransferV2ExportHandler handler = new TransferV2ExportHandler(
                headerRepo, transactionRepo, mock(ExecuteErpMdService.class));
        MdInventoryCatalog catalog = mock(MdInventoryCatalog.class);
        org.mockito.Mockito.doCallRealMethod().when(catalog).readCatalogRows(
                org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any());
        ReflectionTestUtils.setField(handler, "mdCatalog", catalog);
        return handler;
    }
}
