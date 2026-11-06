package com.xdp.inv.service;

import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.inv.dto.request.CategoryRequest;
import com.xdp.inv.model.Category;
import com.xdp.inv.model.Attribute;
import com.xdp.inv.model.WarehouseLocation;
import com.xdp.inv.repository.AttributeRepo;
import com.xdp.inv.repository.CategoryRepo;
import com.xdp.inv.repository.WarehouseLocationRepo;
import com.xdp.md.sdk.dto.WarehouseLocationDTO;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.utils.StaticContextAccessor;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.mockito.MockedStatic;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class CategoryServiceTransactionTest {

    @Test
    void fullCategorySyncReusesManagedDefinitionsAndKeepsTheLocalRevision() {
        AttributeRepo attributes = mock(AttributeRepo.class);
        ReflectionTestUtils.setField(service, "attributeRepo", attributes);
        Category category = Category.builder().id(100L).companyId(10L).type("goods-type")
                .code("CAT-01").name("Category").status(1).build();
        Attribute retained = Attribute.builder().id(201L).companyId(10L).categoryId(100L)
                .code("COLOR").name("Old").version(5L).status(1).build();
        Attribute removed = Attribute.builder().id(202L).companyId(10L).categoryId(100L).code("SIZE").build();
        when(repo.findByCompanyIdAndTypeAndCode(10L, "goods-type", "CAT-01")).thenReturn(Optional.of(category));
        when(attributes.findByCompanyIdAndCategoryId(10L, 100L)).thenReturn(Stream.of(retained, removed));
        when(attributes.findByCompanyIdAndIdIn(10L, Set.of(201L))).thenReturn(List.of(retained));

        service.syncFromMasterData(RequestContext.of(10L, "md-sync"), newCategoryRequest(),
                Set.of("id", "code", "type", "name", "status"),
                List.of(Map.of("id", 201L, "version", 99L, "code", "COLOR", "name", "Updated", "status", 1,
                        "dataType", "STRING", "values", List.of("blue"))), false);

        verify(attributes).saveAll(argThat(rows -> rows.iterator().next() == retained));
        verify(attributes).deleteAll(List.of(removed));
        assertThat(retained.getVersion()).isEqualTo(5L);
        assertThat(retained.getName()).isEqualTo("Updated");
        assertThat(retained.getValues()).containsExactly("blue");
    }

    @Test
    void completeCategoryCannotReplaceAnotherCategorySharingItsCode() {
        Category occupied = Category.builder().id(999L).companyId(10L).type("goods-type")
                .code("CAT-01").name("Other").build();
        when(repo.findByCompanyIdAndTypeAndCode(10L, "goods-type", "CAT-01")).thenReturn(Optional.of(occupied));

        assertThatThrownBy(() -> service.syncFromMasterData(RequestContext.of(10L, "md-sync"), newCategoryRequest(),
                Set.of("id", "code", "type", "name"), List.of(), false))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("ID mismatch");

        verify(repo, never()).save(any());
    }

    @Test
    void newLocationKeepsInactiveStatusAndHierarchyFromMd() {
        WarehouseLocationRepo locations = mock(WarehouseLocationRepo.class);
        WarehouseLocationService locationService = new WarehouseLocationService(locations, null, null, null, null, null);
        WarehouseLocationDTO dto = WarehouseLocationDTO.builder().id(301L).companyId(10L).warehouseId(201L)
                .code("ZONE1").name("Zone").type("zone").level(1).isLeaf(true).status(0)
                .pathCode("/ZONE1").pathName("/Zone").policy("import_export").build();

        locationService.syncFromMasterData(RequestContext.of(10L, "md-sync"), dto);

        verify(locations).save(argThat(row -> row.getId().equals(301L) && row.getWarehouseId().equals(201L)
                && row.getCompanyId().equals(10L) && row.getStatus().equals(0) && row.getLevel().equals(1)
                && row.getIsLeaf() && row.getPathCode().equals("/ZONE1") && row.getPolicy().equals("import_export")));
    }

    @Test
    void locationSyncCannotOverwriteAnOccupiedId() {
        WarehouseLocationRepo locations = mock(WarehouseLocationRepo.class);
        WarehouseLocationService locationService = new WarehouseLocationService(locations, null, null, null, null, null);
        when(locations.findById(301L)).thenReturn(Optional.of(WarehouseLocation.builder().id(301L)
                .companyId(20L).code("OTHER").build()));

        assertThatThrownBy(() -> locationService.syncFromMasterData(RequestContext.of(10L, "md-sync"),
                WarehouseLocationDTO.builder().id(301L).code("ZONE1").build()))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("occupied");

        verify(locations, never()).save(any());
    }

    private final CategoryRepo repo = mock(CategoryRepo.class);
    private final ItemService itemService = mock(ItemService.class);
    private final CategoryService service = new CategoryService(mock(MdInventoryCatalog.class));

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(service, "repo", repo);
        ReflectionTestUtils.setField(service, "categoryRepo", repo);
        TransactionSynchronizationManager.initSynchronization();
    }

    @AfterEach
    void tearDown() {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.clearSynchronization();
        }
    }

    @Test
    void createDefersReferenceUpdatesUntilAfterCommit() {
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
            verifyNoInteractions(itemService);

            commitRegisteredSynchronizations();
            verify(itemService).updateCategoryReferencesAfterCommit(any(), any(Category.class));
        }
    }

    @Test
    void rollbackDoesNotRunReferenceUpdates() {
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
        verifyNoInteractions(itemService);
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
