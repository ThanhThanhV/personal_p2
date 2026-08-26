package com.xdp.inv.handler.export.transfer;

import com.xdp.inv.dto.response.WarehouseResponse;
import com.xdp.inv.handler.export.ExportHandler;
import com.xdp.inv.handler.export.ExportHandlerFactory;
import com.xdp.inv.handler.export.ExportRequest;
import com.xdp.inv.handler.export.ExportResponse;
import com.xdp.inv.handler.export.ExportResult;
import com.xdp.inv.repository.InvHeaderRepo;
import com.xdp.inv.repository.InvTransactionRepo;
import com.xdp.inv.service.external.ExecuteErpMdService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.dto.SiteDTO;
import com.xdp.scm_inv.sdk.dto.WarehouseDTO;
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
        assertEquals(ApplicationConstants.TemplateType.TRN, handler.getTemplate());
    }

    @Test
    void factoryRoutesTransferWithoutUsingLegacyTrnHandler() {
        ExportHandler legacy = mock(ExportHandler.class);
        ExportHandler transferV2 = mock(ExportHandler.class);
        when(legacy.getType()).thenReturn(ApplicationConstants.BusinessType.TRN);
        when(transferV2.getType()).thenReturn(ApplicationConstants.BusinessType.TRANSFER);

        ExportHandlerFactory factory = new ExportHandlerFactory(List.of(legacy, transferV2));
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
        InvTransactionDTO legacyLine = InvTransactionDTO.builder()
                .id(201L)
                .invHeaderId(20L)
                .transaction(ApplicationConstants.TransactionType.TRN.getValue())
                .build();
        InvHeaderDTO transferHeader = InvHeaderDTO.builder()
                .id(10L)
                .transaction(ApplicationConstants.TransactionType.TRANSFER.getValue())
                .build();
        InvHeaderDTO legacyHeader = InvHeaderDTO.builder()
                .id(20L)
                .transaction(ApplicationConstants.TransactionType.TRN.getValue())
                .build();

        when(transactionRepo.findTransferByHeaderIds(
                context.getCompanyId(), ids, ApplicationConstants.TransactionType.TRANSFER.getValue()))
                .thenReturn(Stream.of(transferLine, legacyLine));
        when(headerRepo.getByIds(context.getCompanyId(), ids))
                .thenReturn(Stream.of(transferHeader, legacyHeader));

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
        WarehouseResponse sourceLocation = location("A-01", "Source bin");
        WarehouseResponse targetLocation = location("B-01", "Target bin");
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

    private WarehouseResponse location(String code, String name) {
        WarehouseResponse location = mock(WarehouseResponse.class);
        when(location.getLocationCode()).thenReturn(code);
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
        return new TransferV2ExportHandler(
                headerRepo, transactionRepo, mock(ExecuteErpMdService.class));
    }
}
