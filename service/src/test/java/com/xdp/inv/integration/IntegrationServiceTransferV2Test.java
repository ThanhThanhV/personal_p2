package com.xdp.inv.integration;

import com.xdp.inv.dto.response.AccountResponse;
import com.xdp.inv.model.InvTransaction;
import com.xdp.inv.repository.InvAccountingRepo;
import com.xdp.inv.repository.InvTransactionRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.client.SiteClient;
import com.xdp.scm_inv.sdk.dto.SiteDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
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
    private InvAccountingRepo accountingRepo;
    private SiteClient siteClient;

    @BeforeEach
    void setUp() {
        service = new IntegrationService();
        transactionRepo = mock(InvTransactionRepo.class);
        accountingRepo = mock(InvAccountingRepo.class);
        siteClient = mock(SiteClient.class);
        service.invTransactionRepo = transactionRepo;
        service.invAccountingRepo = accountingRepo;
        service.siteClient = siteClient;
    }

    @Test
    void recognizesOnlyTransferV2TransactionType() {
        assertThat(service.isTransferV2Header("TRANSFER")).isTrue();
        assertThat(service.isTransferV2Header("transfer")).isTrue();
        assertThat(service.isTransferV2Header("TRN")).isFalse();
        assertThat(service.isTransferV2Header("GI")).isFalse();
    }

    @Test
    void loadsTransactionAccountingWhenBothTransferSitesManagePrice() {
        InvTransaction transaction = InvTransaction.builder()
                .id(10L).siteId(100L).toSiteId(200L)
                .quantity(java.math.BigDecimal.ONE)
                .unitCost(java.math.BigDecimal.TEN)
                .build();
        AccountResponse debit = mock(AccountResponse.class);
        AccountResponse credit = mock(AccountResponse.class);
        when(transactionRepo.findByCompanyIdAndInvHeaderId(1L, 20L))
                .thenReturn(Stream.of(transaction));
        when(siteClient.getMapByIds(CONTEXT, Set.of(100L, 200L)))
                .thenReturn(Map.of(
                        100L, priceManagedSite(100L),
                        200L, priceManagedSite(200L)));
        when(accountingRepo.getInvAccountByTransactionIds(1L, Set.of(10L)))
                .thenReturn(Stream.of(debit, credit));

        assertThat(service.loadTransferV2AccountsForHeader(CONTEXT, 20L))
                .containsExactly(debit, credit);
    }

    @Test
    void skipsGlAccountingWhenTargetSiteDoesNotManagePrice() {
        InvTransaction transaction = InvTransaction.builder()
                .id(10L).siteId(100L).toSiteId(200L)
                .quantity(java.math.BigDecimal.ONE)
                .unitCost(java.math.BigDecimal.TEN)
                .build();
        when(transactionRepo.findByCompanyIdAndInvHeaderId(1L, 20L))
                .thenReturn(Stream.of(transaction));
        when(siteClient.getMapByIds(CONTEXT, Set.of(100L, 200L)))
                .thenReturn(Map.of(
                        100L, priceManagedSite(100L),
                        200L, SiteDTO.builder().id(200L).config(Map.of()).build()));

        assertThat(service.loadTransferV2AccountsForHeader(CONTEXT, 20L))
                .isEmpty();
        verify(accountingRepo, never())
                .getInvAccountByTransactionIds(1L, Set.of(10L));
    }

    @Test
    void noCostTransferDoesNotCreateGlLines() {
        InvTransaction transaction = InvTransaction.builder()
                .id(10L).siteId(100L).toSiteId(200L)
                .quantity(java.math.BigDecimal.ONE)
                .unitCost(java.math.BigDecimal.ZERO)
                .build();
        when(transactionRepo.findByCompanyIdAndInvHeaderId(1L, 20L))
                .thenReturn(Stream.of(transaction));
        when(siteClient.getMapByIds(CONTEXT, Set.of(100L, 200L)))
                .thenReturn(Map.of(
                        100L, priceManagedSite(100L),
                        200L, priceManagedSite(200L)));

        assertThat(service.loadTransferV2AccountsForHeader(CONTEXT, 20L)).isEmpty();
        verify(accountingRepo, never())
                .getInvAccountByTransactionIds(1L, Set.of(10L));
    }

    private SiteDTO priceManagedSite(Long id) {
        return SiteDTO.builder()
                .id(id)
                .config(Map.of(
                        "manage",
                        List.of(ApplicationConstants.ManageType.PRICE.key())))
                .build();
    }
}
