package com.xdp.inv.integration;

import com.xdp.inv.dto.response.AccountResponse;
import com.xdp.inv.model.InvTransaction;
import com.xdp.inv.repository.InvTransactionRepo;
import com.xdp.inv.service.InvAccountingService;
import com.xdp.inv.service.SiteService;
import com.xdp.lib.dto.RequestContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class IntegrationServiceTransferV2Test {

    private static final RequestContext CONTEXT = RequestContext.of(1L, "test");

    private IntegrationService service;
    private InvTransactionRepo transactionRepo;
    private InvAccountingService accountingService;
    private SiteService siteService;

    @BeforeEach
    void setUp() {
        service = new IntegrationService();
        transactionRepo = mock(InvTransactionRepo.class);
        accountingService = mock(InvAccountingService.class);
        siteService = mock(SiteService.class);
        service.invTransactionRepo = transactionRepo;
        service.invAccountingService = accountingService;
        service.siteService = siteService;
    }

    @Test
    void recognizesOnlyTransferV2TransactionType() {
        assertThat(service.isTransferV2("TRANSFER")).isTrue();
        assertThat(service.isTransferV2("transfer")).isTrue();
        assertThat(service.isTransferV2("TRN")).isFalse();
        assertThat(service.isTransferV2("GI")).isFalse();
    }

    @Test
    void loadsTransactionAccountingWhenBothTransferSitesManagePrice() {
        InvTransaction transaction = InvTransaction.builder()
                .id(10L).siteId(100L).toSiteId(200L).build();
        AccountResponse debit = mock(AccountResponse.class);
        AccountResponse credit = mock(AccountResponse.class);
        when(transactionRepo.findByCompanyIdAndInvHeaderId(1L, 20L))
                .thenReturn(Stream.of(transaction));
        when(siteService.hasManagePrice(CONTEXT, 100L)).thenReturn(true);
        when(siteService.hasManagePrice(CONTEXT, 200L)).thenReturn(true);
        when(accountingService.getAccountByTransactionIds(CONTEXT, Set.of(10L)))
                .thenReturn(Stream.of(debit, credit));

        assertThat(service.loadTransferV2AccountsForHeader(CONTEXT, 20L))
                .containsExactly(debit, credit);
    }

    @Test
    void skipsGlAccountingWhenTargetSiteDoesNotManagePrice() {
        InvTransaction transaction = InvTransaction.builder()
                .id(10L).siteId(100L).toSiteId(200L).build();
        when(transactionRepo.findByCompanyIdAndInvHeaderId(1L, 20L))
                .thenReturn(Stream.of(transaction));
        when(siteService.hasManagePrice(CONTEXT, 100L)).thenReturn(true);
        when(siteService.hasManagePrice(CONTEXT, 200L)).thenReturn(false);

        assertThat(service.loadTransferV2AccountsForHeader(CONTEXT, 20L))
                .isEmpty();
        verify(accountingService, never())
                .getAccountByTransactionIds(CONTEXT, Set.of(10L));
    }
}
