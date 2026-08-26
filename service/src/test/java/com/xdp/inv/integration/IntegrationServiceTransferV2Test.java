package com.xdp.inv.integration;

import com.xdp.inv.dto.response.AccountResponse;
import com.xdp.inv.integration.dto.GlSyncResult;
import com.xdp.inv.integration.dto.GlSyncStatus;
import com.xdp.inv.model.InvHeader;
import com.xdp.inv.model.InvTransaction;
import com.xdp.inv.repository.InvTransactionRepo;
import com.xdp.inv.service.InvAccountingService;
import com.xdp.inv.service.InvHeaderService;
import com.xdp.inv.service.SiteService;
import com.xdp.kafka.service.EventPublish;
import com.xdp.kafka.dto.EventRequest;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.tenant.TenantManager;
import com.xdp.scm_inv.sdk.dto.SiteDTO;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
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
    private InvAccountingService accountingService;
    private SiteService siteService;
    private InvHeaderService headerService;
    private TenantManager tenantManager;
    private EventPublish eventPublish;

    @BeforeEach
    void setUp() {
        headerService = mock(InvHeaderService.class);
        tenantManager = mock(TenantManager.class);
        service = new IntegrationService() {
            @Override
            public InvHeaderService getInvHeaderService() {
                return headerService;
            }

            @Override
            public TenantManager getTenantManager() {
                return tenantManager;
            }
        };
        transactionRepo = mock(InvTransactionRepo.class);
        accountingService = mock(InvAccountingService.class);
        siteService = mock(SiteService.class);
        eventPublish = mock(EventPublish.class);
        service.invTransactionRepo = transactionRepo;
        service.invAccountingService = accountingService;
        service.siteService = siteService;
        service.eventPublish = eventPublish;
    }

    @Test
    void recognizesOnlyTransferV2TransactionType() {
        assertThat(service.isTransferV2Header("TRANSFER")).isTrue();
        assertThat(service.isTransferV2Header("transfer")).isTrue();
        assertThat(service.isTransferV2Header("TRN")).isFalse();
        assertThat(service.isTransferV2Header("GI")).isFalse();
    }

    @Test
    void transferV2IsNotSkippedWhenTransTypeContainsLegacyTrn() {
        InvHeader transfer = InvHeader.builder()
                .transaction(ApplicationConstants.TransactionType.TRANSFER.getValue())
                .transType("INV_TRN_INTERNAL")
                .build();

        assertThat(service.isLegacyTransferHeader(
                transfer.getTransaction(), transfer.getTransType())).isFalse();
    }

    @Test
    void loadsTransactionAccountingWhenBothTransferSitesManagePrice() {
        InvTransaction transaction = InvTransaction.builder()
                .id(10L).siteId(100L).toSiteId(200L)
                .quantity(java.math.BigDecimal.ONE).unitCost(java.math.BigDecimal.TEN).build();
        AccountResponse debit = mock(AccountResponse.class);
        AccountResponse credit = mock(AccountResponse.class);
        when(transactionRepo.findByCompanyIdAndInvHeaderId(1L, 20L))
                .thenReturn(Stream.of(transaction));
        when(siteService.getMapByIds(CONTEXT, Set.of(100L, 200L)))
                .thenReturn(Map.of(100L, priceManagedSite(100L), 200L, priceManagedSite(200L)));
        when(accountingService.getAccountByTransactionIds(CONTEXT, Set.of(10L)))
                .thenReturn(Stream.of(debit, credit));

        assertThat(service.loadTransferV2AccountsForHeader(CONTEXT, 20L))
                .containsExactly(debit, credit);
    }

    @Test
    void skipsGlAccountingWhenTargetSiteDoesNotManagePrice() {
        InvTransaction transaction = InvTransaction.builder()
                .id(10L).siteId(100L).toSiteId(200L)
                .quantity(java.math.BigDecimal.ONE).unitCost(java.math.BigDecimal.TEN).build();
        when(transactionRepo.findByCompanyIdAndInvHeaderId(1L, 20L))
                .thenReturn(Stream.of(transaction));
        when(siteService.getMapByIds(CONTEXT, Set.of(100L, 200L)))
                .thenReturn(Map.of(
                        100L, priceManagedSite(100L),
                        200L, SiteDTO.builder().id(200L).config(Map.of()).build()));

        assertThat(service.loadTransferV2AccountsForHeader(CONTEXT, 20L))
                .isEmpty();
        verify(accountingService, never())
                .getAccountByTransactionIds(CONTEXT, Set.of(10L));
    }

    @Test
    void doesNotPublishEmptyTransferGl() {
        InvHeader header = InvHeader.builder()
                .id(20L)
                .code("TRF-20")
                .transaction(ApplicationConstants.TransactionType.TRANSFER.getValue())
                .transType("INV_TRN_INTERNAL")
                .status(ApplicationConstants.STATUS_APPROVED)
                .build();
        when(headerService.findById(CONTEXT, 20L)).thenReturn(header);
        when(transactionRepo.findByCompanyIdAndInvHeaderId(1L, 20L)).thenReturn(Stream.empty());

        GlSyncResult result = service.syncErpGL(CONTEXT, 20L);

        assertThat(result.status()).isEqualTo(GlSyncStatus.SKIPPED);
        assertThat(result.reason()).isEqualTo(IntegrationService.REASON_NO_ELIGIBLE_ACCOUNTING);
        verify(eventPublish, never()).publish(
                org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.anyLong(),
                org.mockito.ArgumentMatchers.<EventRequest>any(),
                org.mockito.ArgumentMatchers.anyString());
    }

    @Test
    void reportsNotApprovedHeaderAsSkipped() {
        InvHeader header = InvHeader.builder()
                .id(20L)
                .code("TRF-20")
                .transaction(ApplicationConstants.TransactionType.TRANSFER.getValue())
                .status(ApplicationConstants.STATUS_PENDING)
                .build();
        when(headerService.findById(CONTEXT, 20L)).thenReturn(header);

        GlSyncResult result = service.syncErpGL(CONTEXT, 20L);

        assertThat(result.status()).isEqualTo(GlSyncStatus.SKIPPED);
        assertThat(result.reason()).isEqualTo(IntegrationService.REASON_NOT_APPROVED);
        verify(transactionRepo, never())
                .findByCompanyIdAndInvHeaderId(1L, 20L);
    }

    @Test
    void dtoPathDoesNotPublishEmptyTransferGl() {
        InvHeaderDTO header = InvHeaderDTO.builder()
                .id(20L)
                .code("TRF-20")
                .transaction(ApplicationConstants.TransactionType.TRANSFER.getValue())
                .build();

        GlSyncResult result = service.syncErpGL(CONTEXT, header, List.of(), List.of());

        assertThat(result.status()).isEqualTo(GlSyncStatus.SKIPPED);
        verify(eventPublish, never()).publish(
                org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.anyLong(),
                org.mockito.ArgumentMatchers.<EventRequest>any(),
                org.mockito.ArgumentMatchers.anyString());
    }

    @Test
    void noCostTransferDoesNotCreateGlLines() {
        InvTransaction transaction = InvTransaction.builder()
                .id(10L).siteId(100L).toSiteId(200L)
                .quantity(java.math.BigDecimal.ONE).unitCost(java.math.BigDecimal.ZERO).build();
        when(transactionRepo.findByCompanyIdAndInvHeaderId(1L, 20L))
                .thenReturn(Stream.of(transaction));
        when(siteService.getMapByIds(CONTEXT, Set.of(100L, 200L)))
                .thenReturn(Map.of(100L, priceManagedSite(100L), 200L, priceManagedSite(200L)));

        assertThat(service.loadTransferV2AccountsForHeader(CONTEXT, 20L)).isEmpty();
        verify(accountingService, never()).getAccountByTransactionIds(CONTEXT, Set.of(10L));
    }

    private SiteDTO priceManagedSite(Long id) {
        return SiteDTO.builder()
                .id(id)
                .config(Map.of("manage", List.of(ApplicationConstants.ManageType.PRICE.key())))
                .build();
    }
}
