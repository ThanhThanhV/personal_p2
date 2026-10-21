package com.xdp.inv.service;

import com.xdp.inv.dto.request.CategoryRequest;
import com.xdp.inv.model.Category;
import com.xdp.inv.repository.CategoryRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.utils.StaticContextAccessor;
import com.xdp.scm_inv.sdk.client.CategoryClient;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.mockito.MockedStatic;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class CategoryServiceTransactionTest {

    private final CategoryRepo repo = mock(CategoryRepo.class);
    private final CategoryClient categoryClient = mock(CategoryClient.class);
    private final ItemService itemService = mock(ItemService.class);
    private final CategoryService service = new CategoryService();

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(service, "repo", repo);
        ReflectionTestUtils.setField(service, "categoryRepo", repo);
        ReflectionTestUtils.setField(service, "categoryClient", categoryClient);
        TransactionSynchronizationManager.initSynchronization();
    }

    @AfterEach
    void tearDown() {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.clearSynchronization();
        }
    }

    @Test
    void createDefersCacheAndReferenceUpdatesUntilAfterCommit() {
        CategoryRequest request = newCategoryRequest();
        when(repo.findByCompanyIdAndTypeAndCode(10L, "goods-type", "CAT-01"))
                .thenReturn(Optional.empty());
        when(repo.save(any(Category.class))).thenAnswer(invocation -> invocation.getArgument(0));

        try (MockedStatic<StaticContextAccessor> contextAccessor = mockStatic(StaticContextAccessor.class)) {
            contextAccessor.when(() -> StaticContextAccessor.getBean(ItemService.class))
                    .thenReturn(itemService);

            service.syncFromMasterData(
                    RequestContext.of(10L, "md-sync"),
                    request,
                    Set.of("id", "code", "type", "name", "status")
            );

            InOrder ordered = inOrder(repo);
            ordered.verify(repo).acquireSyncLock("category-sync:10:id:100");
            ordered.verify(repo).acquireSyncLock("category-sync:10:natural:goods-type:CAT-01");
            ordered.verify(repo).findByCompanyIdAndTypeAndCode(10L, "goods-type", "CAT-01");
            ordered.verify(repo).findByCompanyIdAndId(10L, 100L);
            ordered.verify(repo).save(any(Category.class));
            verifyNoInteractions(categoryClient, itemService);

            commitRegisteredSynchronizations();

            verify(categoryClient).putCache(any(), any(List.class));
            verify(itemService).updateCategoryReferencesAfterCommit(any(), any(Category.class));
        }
    }

    @Test
    void rollbackDoesNotRunCacheOrReferenceUpdates() {
        CategoryRequest request = newCategoryRequest();
        when(repo.findByCompanyIdAndTypeAndCode(10L, "goods-type", "CAT-01"))
                .thenReturn(Optional.empty());
        when(repo.save(any(Category.class))).thenAnswer(invocation -> invocation.getArgument(0));

        service.syncFromMasterData(
                RequestContext.of(10L, "md-sync"),
                request,
                Set.of("id", "code", "type", "name", "status")
        );

        rollbackRegisteredSynchronizations();

        verify(repo).save(any(Category.class));
        verifyNoInteractions(categoryClient, itemService);
    }

    @Test
    void repeatedIdenticalUpdateDoesNotRegisterAfterCommitWork() {
        Category existing = Category.builder()
                .id(100L)
                .companyId(10L)
                .code("CAT-01")
                .type("goods-type")
                .name("Category")
                .status(1)
                .build();
        CategoryRequest request = newCategoryRequest();
        when(repo.findByCompanyIdAndTypeAndCode(10L, "goods-type", "CAT-01"))
                .thenReturn(Optional.of(existing));

        service.syncFromMasterData(
                RequestContext.of(10L, "md-sync"),
                request,
                Set.of("id", "code", "type", "name", "status")
        );

        verify(repo, never()).save(any());
        assertThatNoSynchronizationWasRegistered();
    }

    @Test
    void sameCodeInDifferentTypesUpdatesOnlyTheMatchingCategory() {
        Category group = Category.builder().id(99L).companyId(10L)
                .code("CAT-01").type("goods-group").name("Group").status(1).build();
        Category type = Category.builder().id(100L).companyId(10L)
                .code("CAT-01").type("goods-type").name("Type").status(1).build();
        CategoryRequest request = newCategoryRequest();
        request.setId(200L);
        when(repo.findByCompanyIdAndTypeAndCode(10L, "goods-type", "CAT-01"))
                .thenReturn(Optional.of(type));
        when(repo.save(any(Category.class))).thenAnswer(invocation -> invocation.getArgument(0));

        service.syncFromMasterData(RequestContext.of(10L, "md-sync"), request,
                Set.of("id", "code", "type", "name", "status"));

        verify(repo).save(type);
        verify(repo, never()).findByCompanyIdAndId(any(), any());
        assertThat(type.getId()).isEqualTo(100L);
        assertThat(type.getName()).isEqualTo("Category");
        assertThat(group.getName()).isEqualTo("Group");
        assertThat(group.getType()).isEqualTo("goods-group");
    }

    private static CategoryRequest newCategoryRequest() {
        return CategoryRequest.builder()
                .id(100L)
                .code("CAT-01")
                .type("goods-type")
                .name("Category")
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

    private static void assertThatNoSynchronizationWasRegistered() {
        org.assertj.core.api.Assertions.assertThat(
                TransactionSynchronizationManager.getSynchronizations()
        ).isEmpty();
    }
}
