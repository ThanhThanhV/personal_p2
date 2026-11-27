package com.xdp.inv.service;

import com.xdp.inv.integration.MdItemExchangeService;

import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.inv.model.LotMaster;
import com.xdp.inv.repository.ItemWarehouseRepo;
import com.xdp.inv.repository.InvHeaderRepo;
import com.xdp.inv.repository.LotHistoryRepo;
import com.xdp.inv.repository.LotMasterRepo;
import com.xdp.inv.repository.LotTransactionRepo;
import com.xdp.inv.service.support.SupportService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.dto.LotMasterDTO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class LotServiceProtectedDateUpdateTest {

    @Mock InvHeaderService invHeaderService;
    @Mock LotMasterRepo lotMasterRepo;
    @Mock LotHistoryRepo lotHistoryRepo;
    @Mock LotTransactionRepo lotTransactionRepo;
    @Mock ItemWarehouseRepo itemWarehouseRepo;
    @Mock MdItemExchangeService mdItemExchangeService;
    @Mock MdInventoryCatalog mdCatalog;
    @Mock SupportService supportService;

    LotService service;

    @BeforeEach
    void setUp() {
        service = new LotService(invHeaderService, lotMasterRepo, lotHistoryRepo,
                lotTransactionRepo, itemWarehouseRepo, mdItemExchangeService,
                mdCatalog, supportService, mock(RedisLockService.class), mock(InvHeaderRepo.class));
    }

    @Test
    void genericUpdateRejectsChangedExpiryDate() {
        LotMaster lot = LotMaster.builder()
                .id(10L).companyId(1L).itemId(1L).siteId(2L).warehouseId(3L)
                .expiredDate(Instant.parse("2027-01-01T00:00:00Z")).build();
        when(lotMasterRepo.getById(1L, 10L)).thenReturn(Optional.of(lot));
        LotMasterDTO request = new LotMasterDTO();
        request.setExpiredDate(Instant.parse("2028-01-01T00:00:00Z"));

        assertThatThrownBy(() -> service.update(RequestContext.of(1L, "tester"), 10L, request))
                .isInstanceOf(BusinessException.class);
        verify(lotMasterRepo, never()).save(lot);
    }

    @Test
    void genericUpdateRejectsChangedReceiverDate() {
        LotMaster lot = LotMaster.builder()
                .id(10L).companyId(1L).itemId(1L).siteId(2L).warehouseId(3L)
                .receiverDate(Instant.parse("2026-09-01T00:00:00Z")).build();
        when(lotMasterRepo.getById(1L, 10L)).thenReturn(Optional.of(lot));
        LotMasterDTO request = new LotMasterDTO();
        request.setReceiverDate(Instant.parse("2026-09-02T00:00:00Z"));

        assertThatThrownBy(() -> service.update(RequestContext.of(1L, "tester"), 10L, request))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    void normalOutboundRejectsLotExpiredAtBusinessTime() {
        Instant businessTime = Instant.parse("2026-09-16T08:00:00Z");
        InvHeaderDTO header = new InvHeaderDTO();
        header.setId(100L);
        header.setTransaction("GI");
        header.setTransType("GI");
        header.setTransDate(businessTime);
        InvTransactionDTO transaction = new InvTransactionDTO();
        transaction.setItemId(1L);
        transaction.setSiteId(2L);
        transaction.setWarehouseId(3L);
        LotMasterDTO expired = new LotMasterDTO();
        expired.setId(10L);
        expired.setItemId(1L);
        expired.setSiteId(2L);
        expired.setWarehouseId(3L);
        expired.setQuantity(BigDecimal.TEN);
        expired.setAvailable(BigDecimal.TEN);
        expired.setExpiredDate(businessTime);

        assertThatThrownBy(() -> service.processUpdateLot(
                RequestContext.of(1L, "tester"), false, transaction, "FIFO", "EA",
                BigDecimal.ONE, header, List.of(expired), new HashMap<>(), new HashMap<>()))
                .isInstanceOf(BusinessException.class);
    }
}
