package com.xdp.inv.integration;

import com.xdp.inv.model.Attribute;
import com.xdp.inv.model.Category;
import com.xdp.inv.model.Involve;
import com.xdp.inv.model.Item;
import com.xdp.inv.model.ItemAttribute;
import com.xdp.inv.model.ItemExchange;
import com.xdp.inv.model.ItemPackaging;
import com.xdp.inv.model.ItemExchangeHistory;
import com.xdp.inv.model.ItemExpiryPolicyHistory;
import com.xdp.inv.model.ItemStandardCostHistory;
import com.xdp.inv.model.Site;
import com.xdp.inv.model.Warehouse;
import com.xdp.inv.model.WarehouseLocation;
import com.xdp.kafka.dto.EventRequest;
import com.xdp.kafka.outbox.OutboxPublisher;
import com.xdp.lib.utils.StaticContextAccessor;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import jakarta.persistence.PostPersist;
import jakarta.persistence.PostRemove;
import jakarta.persistence.PostUpdate;
import org.aspectj.lang.annotation.Aspect;
import org.aspectj.lang.annotation.AfterReturning;
import org.aspectj.lang.JoinPoint;
import org.aspectj.lang.annotation.Before;
import org.springframework.beans.BeanWrapper;
import org.springframework.beans.BeanWrapperImpl;
import org.springframework.aot.hint.annotation.RegisterReflectionForBinding;
import org.springframework.orm.jpa.EntityManagerFactoryUtils;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Cầu nối tạm cho writer danh mục cũ. Lưu phạm vi vào outbox cùng transaction ghi Kho;
 * MD đọc lại nguồn hiện tại để không áp snapshot Kafka cũ. SQL mirror không tạo echo JPA.
 */
@Deprecated(forRemoval = true)
@Aspect
@Component
@RegisterReflectionForBinding(CatalogCoexistenceListener.Scope.class)
public class CatalogCoexistenceListener {

    private static final Object TRANSACTION_KEY = new Object();

    public record Scope(String table, Long id) {
    }

    private static final class Pending {
        private final Map<Long, Set<Scope>> companies = new LinkedHashMap<>();
    }

    /** Gom kết quả đã save trước commit, không đọc trước Iterable đầu vào có thể chỉ duyệt được một lần. */
    @AfterReturning(pointcut = "execution(* org.springframework.data.repository.Repository+.save*(..))",
            returning = "saved")
    public void afterSave(Object saved) {
        if (saved instanceof Iterable<?> entities) {
            entities.forEach(this::changed);
        } else {
            changed(saved);
        }
    }

    /** Xóa hết thành viên/child vẫn phải phát scope cha, kể cả không có lần save nào trong thao tác đó. */
    @Before("execution(* org.springframework.data.repository.Repository+.delete*(..))")
    public void beforeDelete(JoinPoint call) {
        for (Object argument : call.getArgs()) {
            if (argument instanceof Collection<?> entities) {
                entities.forEach(this::changed);
            } else if (!(argument instanceof Iterable<?>)) {
                changed(argument);
            }
        }
    }

    @PostPersist
    @PostUpdate
    @PostRemove
    public void changed(Object entity) {
        boolean itemChild = entity instanceof ItemAttribute || entity instanceof ItemExchange
                || entity instanceof ItemPackaging || entity instanceof ItemExchangeHistory
                || entity instanceof ItemExpiryPolicyHistory || entity instanceof ItemStandardCostHistory;
        if (!(entity instanceof Category || entity instanceof Item || entity instanceof Site
                || entity instanceof Warehouse || entity instanceof WarehouseLocation || entity instanceof Attribute
                || entity instanceof Involve || itemChild)) {
            return;
        }
        BeanWrapper properties = new BeanWrapperImpl(entity);
        String table = entity instanceof Category ? "category"
                : entity instanceof Item ? "item"
                : entity instanceof Site ? "site"
                : entity instanceof Warehouse ? "warehouse"
                : entity instanceof Attribute ? "category"
                : itemChild ? "item" : "warehouse_location";
        Long id = (Long) properties.getPropertyValue(entity instanceof Attribute ? "categoryId"
                : itemChild ? "itemId" : "id");
        if (entity instanceof Involve involve) {
            table = switch (involve.getEntity()) {
                case "Site" -> "site";
                case "Warehouse" -> "warehouse";
                case "WarehouseLocation" -> "warehouse_location";
                default -> null;
            };
            id = involve.getEntityId();
        }
        if (table != null) {
            register((Long) properties.getPropertyValue("companyId"), table, id);
        }
    }

    /** Chỉ gom map trong callback, không query/call HTTP/Kafka theo từng bản ghi. */
    public static void register(Long companyId, String table, Long id) {
        if (companyId == null || companyId <= 0 || id == null || id <= 0
                || !Set.of("category", "item", "site", "warehouse", "warehouse_location").contains(table)) {
            throw new IllegalArgumentException("Invalid catalog change scope");
        }
        if (!TransactionSynchronizationManager.isSynchronizationActive()
                || !TransactionSynchronizationManager.isActualTransactionActive()
                || TransactionSynchronizationManager.isCurrentTransactionReadOnly()) {
            throw new IllegalStateException("Catalog change requires a service transaction");
        }
        Pending pending = (Pending) TransactionSynchronizationManager.getResource(TRANSACTION_KEY);
        if (pending == null) {
            pending = new Pending();
            TransactionSynchronizationManager.bindResource(TRANSACTION_KEY, pending);
            Pending registered = pending;
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void suspend() {
                    TransactionSynchronizationManager.unbindResourceIfPossible(TRANSACTION_KEY);
                }

                @Override
                public void resume() {
                    TransactionSynchronizationManager.bindResource(TRANSACTION_KEY, registered);
                }

                @Override
                public void beforeCommit(boolean readOnly) {
                    EntityManagerFactory factory = StaticContextAccessor.getBean(EntityManagerFactory.class);
                    EntityManager entityManager = EntityManagerFactoryUtils.getTransactionalEntityManager(factory);
                    if (entityManager == null) {
                        throw new IllegalStateException("Catalog outbox requires the Inventory JPA transaction");
                    }
                    // Flush trước khi chụp scope cuối; callback chỉ thêm vào bộ nhớ, không phát Kafka trong flush.
                    entityManager.flush();
                    publish(registered);
                }

                @Override
                public void afterCompletion(int status) {
                    TransactionSynchronizationManager.unbindResourceIfPossible(TRANSACTION_KEY);
                }
            });
        }
        pending.companies.computeIfAbsent(companyId, ignored -> new LinkedHashSet<>()).add(new Scope(table, id));
    }

    public static boolean contains(Long companyId, String table, Long id) {
        Pending pending = (Pending) TransactionSynchronizationManager.getResource(TRANSACTION_KEY);
        return pending != null && pending.companies.getOrDefault(companyId, Set.of()).contains(new Scope(table, id));
    }

    private static void publish(Pending pending) {
        OutboxPublisher publisher = StaticContextAccessor.getBean(OutboxPublisher.class);
        for (Map.Entry<Long, Set<Scope>> company : pending.companies.entrySet()) {
            List<Scope> scopes = new ArrayList<>(company.getValue());
            List<String> order = List.of("category", "site", "warehouse", "warehouse_location", "item");
            scopes.sort(Comparator.comparingInt((Scope scope) -> order.indexOf(scope.table()))
                    .thenComparing(Scope::id));
            for (int offset = 0; offset < scopes.size(); offset += 500) {
                EventRequest<Map<String, Object>> event = new EventRequest<>();
                event.setCompanyId(company.getKey());
                event.setEvent("sync-entity");
                event.setPayload(Map.of("entity", "catalog-reconcile", "uid", "system", "scopes",
                        List.copyOf(scopes.subList(offset, Math.min(offset + 500, scopes.size())))));
                // Không fallback sang EventPublish: thiếu outbox hoặc ghi lỗi phải rollback cả lần ghi Kho.
                publisher.publish("md-service", company.getKey(), event, "catalog-reconcile:" + company.getKey());
            }
        }
    }
}
