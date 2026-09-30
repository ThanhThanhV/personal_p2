package com.xdp.inv.handler.cancel_document.gi;

import com.xdp.inv.handler.cancel_document.process.CancellationLockManager;
import com.xdp.inv.handler.cancel_document.process.CancellationSourceData;
import com.xdp.inv.handler.cancel_document.process.CancellationSourceLoader;
import com.xdp.inv.repository.InvHeaderRepo;
import com.xdp.inv.service.support.SupportService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.dto.ItemSiteDTO;
import com.xdp.scm_inv.sdk.dto.ItemWarehouseDTO;
import com.xdp.scm_inv.sdk.dto.LotMasterDTO;
import com.xdp.scm_inv.sdk.dto.LotTransactionDTO;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Bảo vệ việc check phụ thuộc ở cả hai entrypoint tạo và duyệt phiếu hủy GI. */
class GIDocumentHandlerV2LifecycleGuardTest {

    @Test
    void createChecksDownstreamGuardBeforeCreatingAnyCancellationRows() {
        RequestContext context = RequestContext.of(137L, "test");
        CancellationSourceLoader loader = mock(CancellationSourceLoader.class);
        CancellationSourceData source = validSource();
        when(loader.load(eq(context), anyList())).thenReturn(source);
        InvHeaderRepo headerRepo = mock(InvHeaderRepo.class);
        when(headerRepo.existsAllByCompanyIdAndRefCodeInAndStatusIn(any(), any(), any()))
                .thenReturn(false);
        LifecycleHandler handler = handler(loader, headerRepo);
        InvHeaderDTO sourceHeader = source.headers().get(1L);

        assertThatThrownBy(() -> handler.create(context, List.of(sourceHeader), "create"))
                .isInstanceOf(GuardReached.class);

        verify(loader).load(eq(context), anyList());
    }

    @Test
    void approvedReloadsAndChecksDownstreamGuardAgainBeforeCalculationAndWrite() {
        RequestContext context = RequestContext.of(137L, "test");
        CancellationSourceLoader loader = mock(CancellationSourceLoader.class);
        CancellationSourceData source = validSource();
        when(loader.load(eq(context), anyList(), eq(false))).thenReturn(source);
        InvHeaderRepo headerRepo = mock(InvHeaderRepo.class);
        LifecycleHandler handler = handler(loader, headerRepo);
        InvHeaderDTO cancelHeader = new InvHeaderDTO();
        cancelHeader.setId(11L);
        cancelHeader.setCode("GI-CANCEL-001");
        cancelHeader.setRefCode("GI-001");
        cancelHeader.setRefType("DOCUMENT-CANCEL");
        cancelHeader.setTransaction("GI");
        cancelHeader.setStatus(2);
        cancelHeader.setTransDate(Instant.parse("2026-08-29T00:00:00Z"));

        assertThatThrownBy(() -> handler.approved(context, List.of(cancelHeader)))
                .isInstanceOf(GuardReached.class);

        verify(loader).load(eq(context), anyList(), eq(false));
        verify(handler.lockManagerForTest()).lockInventory(context, source);
    }

    private LifecycleHandler handler(CancellationSourceLoader loader, InvHeaderRepo headerRepo) {
        LifecycleHandler handler = new LifecycleHandler();
        handler.install(loader, mock(CancellationLockManager.class), headerRepo,
                mock(SupportService.class));
        return handler;
    }

    private CancellationSourceData validSource() {
        InvHeaderDTO header = new InvHeaderDTO();
        header.setId(1L);
        header.setCode("GI-001");
        header.setTransaction("GI");
        header.setTransType("GI-SO");
        header.setStatus(1);
        header.setTransDate(Instant.parse("2026-08-28T00:00:00Z"));

        LotTransactionDTO movement = new LotTransactionDTO();
        movement.setId(20L);
        movement.setInvTransactionId(2L);
        movement.setLotId(99L);
        movement.setItemId(3L);
        movement.setSiteId(4L);
        movement.setWarehouseId(5L);
        movement.setUnit("EA");
        movement.setQuantity(new BigDecimal("4"));

        InvTransactionDTO transaction = new InvTransactionDTO();
        transaction.setId(2L);
        transaction.setInvHeaderId(1L);
        transaction.setItemId(3L);
        transaction.setSiteId(4L);
        transaction.setWarehouseId(5L);
        transaction.setUnit("EA");
        transaction.setQuantity(new BigDecimal("4"));
        transaction.setBaseQuantity(new BigDecimal("4"));
        transaction.setUnitBase("EA");
        transaction.setLotTransactions(List.of(movement));

        LotMasterDTO lot = new LotMasterDTO();
        lot.setId(99L);
        lot.setCode("LOT-1");
        lot.setQuantity(BigDecimal.TEN);
        lot.setAvailable(new BigDecimal("6"));

        ItemWarehouseDTO warehouse = new ItemWarehouseDTO();
        warehouse.setId(7L);
        warehouse.setItemId(3L);
        warehouse.setSiteId(4L);
        warehouse.setWarehouseId(5L);
        warehouse.setUnit("EA");
        warehouse.setAvailable(new BigDecimal("6"));
        warehouse.setOnHand(new BigDecimal("6"));

        ItemSiteDTO site = new ItemSiteDTO();
        site.setId(8L);
        site.setItemId(3L);
        site.setSiteId(4L);
        site.setUnit("EA");
        site.setAvailable(new BigDecimal("6"));

        return new CancellationSourceData(Map.of(1L, header), Map.of(1L, List.of(transaction)),
                Map.of(99L, lot),
                Map.of(CancellationSourceData.warehouseKey(movement), warehouse),
                Map.of(CancellationSourceData.siteKey(false, movement), site),
                Map.of(), Map.of(), Map.of(), false);
    }

    private static final class LifecycleHandler extends GIDocumentHandlerV2 {
        void install(CancellationSourceLoader loader, CancellationLockManager lockManager,
                     InvHeaderRepo headerRepo, SupportService supportService) {
            this.sourceLoader = loader;
            this.lockManager = lockManager;
            this.headerRepo = headerRepo;
            this.supportService = supportService;
        }

        CancellationLockManager lockManagerForTest() {
            return lockManager;
        }

        @Override
        protected void validateDownstream(RequestContext context, CancellationSourceData source) {
            throw new GuardReached();
        }
    }

    private static final class GuardReached extends RuntimeException {
    }
}
