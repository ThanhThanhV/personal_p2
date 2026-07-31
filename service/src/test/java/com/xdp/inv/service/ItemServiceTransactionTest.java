package com.xdp.inv.service;

import com.xdp.inv.dto.md.ItemSyncRequest;
import com.xdp.inv.model.Category;
import com.xdp.inv.model.Item;
import com.xdp.inv.repository.ItemAttributeRepo;
import com.xdp.inv.repository.ItemExchangeRepo;
import com.xdp.inv.repository.ItemRepo;
import com.xdp.inv.repository.ItemWarehouseRepo;
import com.xdp.inv.repository.custom.ItemCustomRepo;
import com.xdp.inv.repository.custom.ItemSiteCustomRepo;
import com.xdp.inv.service.support.EntityReferenceResolver;
import com.xdp.inv.service.support.SupportService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.md.sdk.shared.UnitSharedService;
import com.xdp.scm_inv.sdk.client.ItemClient;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class ItemServiceTransactionTest {

    private final ItemRepo itemRepo = mock(ItemRepo.class);
    private final CategoryService categoryService = mock(CategoryService.class);
    private final ItemClient itemClient = mock(ItemClient.class);
    private final ItemService service = new ItemService(
            itemRepo,
            mock(ItemExchangeRepo.class),
            categoryService,
            mock(CategoryInfoService.class),
            mock(CodeGeneratorService.class),
            mock(ItemAttributeService.class),
            mock(ItemExchangeRepo.class),
            mock(ItemWarehouseRepo.class),
            mock(ItemExchangeService.class),
            mock(SupportService.class),
            mock(EntityReferenceResolver.class),
            mock(UnitSharedService.class),
            itemClient,
            mock(ItemCustomRepo.class),
            mock(ItemSiteCustomRepo.class),
            mock(ItemAttributeRepo.class),
            mock(ApplicationEventPublisher.class)
    );

    @BeforeEach
    void setUp() {
        TransactionSynchronizationManager.initSynchronization();
    }

    @AfterEach
    void tearDown() {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.clearSynchronization();
        }
    }

    @Test
    void createLocksNaturalKeyAndIdBeforeCheckingOrSaving() {
        ItemSyncRequest request = newItemRequest();
        when(itemRepo.findByCompanyIdAndCode(10L, "ITEM-01")).thenReturn(Optional.empty());
        when(itemRepo.findByCompanyIdAndId(10L, 100L)).thenReturn(Optional.empty());
        when(itemRepo.save(any(Item.class))).thenAnswer(invocation -> invocation.getArgument(0));

        service.syncMdItem(
                RequestContext.of(10L, "md-sync"),
                request,
                Set.of("id", "code", "name", "unit", "status")
        );

        InOrder ordered = inOrder(itemRepo);
        ordered.verify(itemRepo).acquireSyncLock("item-sync:10:code:ITEM-01");
        ordered.verify(itemRepo).acquireSyncLock("item-sync:10:id:100");
        ordered.verify(itemRepo).findByCompanyIdAndCode(10L, "ITEM-01");
        ordered.verify(itemRepo).findByCompanyIdAndId(10L, 100L);
        ordered.verify(itemRepo).save(any(Item.class));
        verifyNoInteractions(itemClient);
    }

    @Test
    void cachePutOnlyRunsAfterCommit() {
        ItemSyncRequest request = newItemRequest();
        when(itemRepo.findByCompanyIdAndCode(10L, "ITEM-01")).thenReturn(Optional.empty());
        when(itemRepo.findByCompanyIdAndId(10L, 100L)).thenReturn(Optional.empty());
        when(itemRepo.save(any(Item.class))).thenAnswer(invocation -> invocation.getArgument(0));

        service.syncMdItem(
                RequestContext.of(10L, "md-sync"),
                request,
                Set.of("id", "code", "name", "unit", "status")
        );

        verifyNoInteractions(itemClient);
        commitRegisteredSynchronizations();
        verify(itemClient).putCache(any(), any(List.class));
    }

    @Test
    void rollbackDoesNotPutCache() {
        ItemSyncRequest request = newItemRequest();
        when(itemRepo.findByCompanyIdAndCode(10L, "ITEM-01")).thenReturn(Optional.empty());
        when(itemRepo.findByCompanyIdAndId(10L, 100L)).thenReturn(Optional.empty());
        when(itemRepo.save(any(Item.class))).thenAnswer(invocation -> invocation.getArgument(0));

        service.syncMdItem(
                RequestContext.of(10L, "md-sync"),
                request,
                Set.of("id", "code", "name", "unit", "status")
        );

        rollbackRegisteredSynchronizations();
        verifyNoInteractions(itemClient);
    }

    @Test
    void categoryReferenceWorkUsesIndependentTransactionAfterCommit() throws Exception {
        Transactional transactional = ItemService.class
                .getMethod("updateCategoryReferencesAfterCommit", RequestContext.class, Category.class)
                .getAnnotation(Transactional.class);

        org.assertj.core.api.Assertions.assertThat(transactional).isNotNull();
        org.assertj.core.api.Assertions.assertThat(transactional.propagation())
                .isEqualTo(Propagation.REQUIRES_NEW);
    }

    private static ItemSyncRequest newItemRequest() {
        return ItemSyncRequest.builder()
                .id(100L)
                .companyId(10L)
                .code("ITEM-01")
                .name("Item")
                .unit("EA")
                .status(1)
                .build();
    }

    private static void commitRegisteredSynchronizations() {
        List<TransactionSynchronization> synchronizations =
                TransactionSynchronizationManager.getSynchronizations();
        synchronizations.forEach(sync -> sync.beforeCommit(false));
        synchronizations.forEach(TransactionSynchronization::beforeCompletion);
        synchronizations.forEach(TransactionSynchronization::afterCommit);
        synchronizations.forEach(sync ->
                sync.afterCompletion(TransactionSynchronization.STATUS_COMMITTED));
    }

    private static void rollbackRegisteredSynchronizations() {
        TransactionSynchronizationManager.getSynchronizations().forEach(sync -> {
            sync.beforeCompletion();
            sync.afterCompletion(TransactionSynchronization.STATUS_ROLLED_BACK);
        });
    }
}
