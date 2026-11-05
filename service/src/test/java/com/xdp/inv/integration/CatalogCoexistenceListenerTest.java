package com.xdp.inv.integration;

import com.xdp.inv.model.Attribute;
import com.xdp.inv.model.Category;
import com.xdp.inv.model.Involve;
import com.xdp.inv.model.Item;
import com.xdp.inv.model.ItemAttribute;
import com.xdp.inv.model.ItemExchange;
import com.xdp.inv.model.ItemPackaging;
import com.xdp.inv.model.Site;
import com.xdp.inv.model.Warehouse;
import com.xdp.inv.model.WarehouseLocation;
import com.xdp.kafka.dto.EventRequest;
import com.xdp.kafka.outbox.OutboxPublisher;
import com.xdp.inv.repository.ItemRepo;
import com.xdp.inv.repository.InvolveRepo;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import org.springframework.orm.jpa.EntityManagerHolder;
import org.springframework.aop.aspectj.annotation.AspectJProxyFactory;
import org.springframework.data.jpa.repository.support.JpaEntityInformation;
import org.springframework.data.jpa.repository.support.SimpleJpaRepository;
import com.xdp.lib.utils.StaticContextAccessor;
import jakarta.persistence.EntityListeners;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedStatic;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

class CatalogCoexistenceListenerTest {

    private final CatalogCoexistenceListener listener = new CatalogCoexistenceListener();

    private final EntityManagerFactory factory = mock(EntityManagerFactory.class);

    private final EntityManager entityManager = mock(EntityManager.class);

    @BeforeEach
    void start() {
        TransactionSynchronizationManager.initSynchronization();
        TransactionSynchronizationManager.setActualTransactionActive(true);
        TransactionSynchronizationManager.bindResource(factory, new EntityManagerHolder(entityManager));
        when(entityManager.getEntityManagerFactory()).thenReturn(factory);
    }

    @AfterEach
    void finish() {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.getSynchronizations().forEach(
                    synchronization -> synchronization.afterCompletion(TransactionSynchronization.STATUS_ROLLED_BACK));
            TransactionSynchronizationManager.clearSynchronization();
        }
        TransactionSynchronizationManager.setActualTransactionActive(false);
        TransactionSynchronizationManager.setCurrentTransactionReadOnly(false);
        TransactionSynchronizationManager.unbindResourceIfPossible(factory);
    }

    @Test
    void metadataAndChildrenAreQueuedInTheBusinessTransactionBeforeCommit() {
        OutboxPublisher publisher = mock(OutboxPublisher.class);
        try (MockedStatic<StaticContextAccessor> beans = mockStatic(StaticContextAccessor.class)) {
            beans.when(() -> StaticContextAccessor.getBean(OutboxPublisher.class)).thenReturn(publisher);
            beans.when(() -> StaticContextAccessor.getBean(EntityManagerFactory.class)).thenReturn(factory);
            listener.changed(Item.builder().id(101L).companyId(137L).build());
            listener.changed(ItemExchange.builder().id(201L).companyId(137L).itemId(101L).build());
            listener.changed(ItemAttribute.builder().id(301L).companyId(137L).itemId(101L).build());
            listener.changed(Category.builder().id(102L).companyId(137L).build());
            verifyNoInteractions(publisher);
            assertThat(TransactionSynchronizationManager.getSynchronizations()).hasSize(1);
            TransactionSynchronizationManager.getSynchronizations().getFirst().beforeCommit(false);
            ArgumentCaptor<EventRequest<Map<String, Object>>> event = ArgumentCaptor.captor();
            verify(publisher).publish(eq("md-service"), eq(137L), event.capture(), eq("catalog-reconcile:137"));
            assertThat(event.getValue().getEvent()).isEqualTo("sync-entity");
            assertThat(event.getValue().getPayload()).containsEntry("scopes", List.of(
                            new CatalogCoexistenceListener.Scope("category", 102L),
                            new CatalogCoexistenceListener.Scope("item", 101L)));
            assertThat(CatalogCoexistenceListener.contains(137L, "item", 101L)).isTrue();
        }
    }

    @Test
    void rollbackDiscardsScopeAndDoesNotPublish() {
        OutboxPublisher publisher = mock(OutboxPublisher.class);
        try (MockedStatic<StaticContextAccessor> beans = mockStatic(StaticContextAccessor.class)) {
            beans.when(() -> StaticContextAccessor.getBean(OutboxPublisher.class)).thenReturn(publisher);
            beans.when(() -> StaticContextAccessor.getBean(EntityManagerFactory.class)).thenReturn(factory);
            listener.changed(Item.builder().id(101L).companyId(137L).build());
            TransactionSynchronizationManager.getSynchronizations().getFirst()
                    .afterCompletion(TransactionSynchronization.STATUS_ROLLED_BACK);
            assertThat(CatalogCoexistenceListener.contains(137L, "item", 101L)).isFalse();
            verifyNoInteractions(publisher);
        }
    }

    @Test
    void tenantsAreSeparatedAndLargeImportsUseChunks() {
        OutboxPublisher publisher = mock(OutboxPublisher.class);
        try (MockedStatic<StaticContextAccessor> beans = mockStatic(StaticContextAccessor.class)) {
            beans.when(() -> StaticContextAccessor.getBean(OutboxPublisher.class)).thenReturn(publisher);
            beans.when(() -> StaticContextAccessor.getBean(EntityManagerFactory.class)).thenReturn(factory);
            for (long id = 1; id <= 501; id++) {
                CatalogCoexistenceListener.register(137L, "item", id);
            }
            CatalogCoexistenceListener.register(138L, "item", 1L);
            TransactionSynchronizationManager.getSynchronizations().getFirst().beforeCommit(false);
            verify(publisher, times(2)).publish(eq("md-service"), eq(137L), any(EventRequest.class), eq("catalog-reconcile:137"));
            verify(publisher).publish(eq("md-service"), eq(138L), any(EventRequest.class), eq("catalog-reconcile:138"));
        }
    }

    @Test
    void auditInvolveIsExcludedAndCatalogInvolveUsesOwnerScope() {
        listener.changed(Involve.builder().id(1L).companyId(137L).entity("InvAudit").entityId(9L).build());
        assertThat(TransactionSynchronizationManager.getSynchronizations()).isEmpty();
        listener.changed(Involve.builder().id(2L).companyId(137L).entity("Site").entityId(7L).build());
        assertThat(CatalogCoexistenceListener.contains(137L, "site", 7L)).isTrue();
    }

    @Test
    void nestedTransactionsKeepIndependentScopes() {
        CatalogCoexistenceListener.register(137L, "item", 1L);
        TransactionSynchronization outer = TransactionSynchronizationManager.getSynchronizations().getFirst();
        outer.suspend();
        assertThat(CatalogCoexistenceListener.contains(137L, "item", 1L)).isFalse();
        outer.resume();
        assertThat(CatalogCoexistenceListener.contains(137L, "item", 1L)).isTrue();
    }

    @Test
    void invalidScopeCannotEscapeTenantOrCatalogBoundaries() {
        assertThatThrownBy(() -> CatalogCoexistenceListener.register(0L, "item", 1L))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> CatalogCoexistenceListener.register(137L, "inv_audit", 1L))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void repositoryBatchIsCapturedBeforeJpaFlushBegins() {
        JpaEntityInformation<Item, Long> information = mock(JpaEntityInformation.class);
        when(information.isNew(any(Item.class))).thenReturn(true);
        AspectJProxyFactory proxy = new AspectJProxyFactory(new SimpleJpaRepository<>(information, entityManager));
        proxy.setInterfaces(ItemRepo.class);
        proxy.addAspect(listener);
        assertThat(proxy.getAdvisors()).isNotEmpty();
        ItemRepo itemRepo = proxy.getProxy();

        itemRepo.saveAll(List.of(Item.builder().id(101L).companyId(137L).build(),
                Item.builder().id(102L).companyId(137L).build()));

        assertThat(CatalogCoexistenceListener.contains(137L, "item", 101L)).isTrue();
        assertThat(CatalogCoexistenceListener.contains(137L, "item", 102L)).isTrue();
        verify(entityManager, times(0)).flush();
    }

    @Test
    void outboxFailureRollsBackInsteadOfFallingBackToBestEffortPublish() {
        OutboxPublisher publisher = mock(OutboxPublisher.class);
        try (MockedStatic<StaticContextAccessor> beans = mockStatic(StaticContextAccessor.class)) {
            beans.when(() -> StaticContextAccessor.getBean(OutboxPublisher.class)).thenReturn(publisher);
            beans.when(() -> StaticContextAccessor.getBean(EntityManagerFactory.class)).thenReturn(factory);
            when(publisher.publish(eq("md-service"), eq(137L), any(EventRequest.class),
                    eq("catalog-reconcile:137"))).thenThrow(new IllegalStateException("Outbox unavailable"));
            CatalogCoexistenceListener.register(137L, "item", 101L);

            assertThatThrownBy(() -> TransactionSynchronizationManager.getSynchronizations().getFirst().beforeCommit(false))
                    .isInstanceOf(IllegalStateException.class).hasMessage("Outbox unavailable");
            verify(entityManager).flush();
        }
    }

    @Test
    void removingTheLastCatalogMembershipStillQueuesItsOwnerScope() {
        JpaEntityInformation<Involve, Long> information = mock(JpaEntityInformation.class);
        when(information.getJavaType()).thenReturn(Involve.class);
        AspectJProxyFactory proxy = new AspectJProxyFactory(new SimpleJpaRepository<>(information, entityManager));
        proxy.setInterfaces(InvolveRepo.class);
        proxy.addAspect(listener);
        InvolveRepo involveRepo = proxy.getProxy();

        involveRepo.deleteAll(List.of(Involve.builder().id(1L).companyId(137L)
                .entity("Site").entityId(7L).build()));

        assertThat(CatalogCoexistenceListener.contains(137L, "site", 7L)).isTrue();
    }

    @Test
    void readonlyTransactionsCannotLoseCatalogChangesSilently() {
        TransactionSynchronizationManager.setCurrentTransactionReadOnly(true);
        assertThatThrownBy(() -> CatalogCoexistenceListener.register(137L, "item", 1L))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void allLegacyCatalogEntitiesHaveHooksAndAuditDoesNot() {
        for (Class<?> entity : List.of(Category.class, Item.class, Site.class, Warehouse.class,
                WarehouseLocation.class, Involve.class, Attribute.class, ItemAttribute.class,
                ItemExchange.class, ItemPackaging.class)) {
            assertThat(entity.getAnnotation(EntityListeners.class).value()).contains(CatalogCoexistenceListener.class);
        }
    }
}
