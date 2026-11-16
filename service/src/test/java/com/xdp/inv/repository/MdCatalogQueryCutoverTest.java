package com.xdp.inv.repository;

import com.xdp.inv.model.InvHeader;
import com.xdp.inv.model.RefUsage;
import com.xdp.inv.wms.operation.model.WmsTask;
import com.xdp.inv.wms.operation.model.WmsTaskLine;
import com.xdp.inv.model.ItemSite;
import com.xdp.inv.model.LotMaster;
import com.xdp.inv.model.LotTransaction;
import com.xdp.inv.model.InvTransaction;
import com.xdp.inv.model.InvAuditDetail;
import com.xdp.inv.model.InvAudit;
import com.xdp.inv.model.PrdInvRef;
import com.xdp.inv.model.InvAccounting;
import com.xdp.inv.model.LotCatalog;
import com.xdp.inv.model.ItemLocation;
import com.xdp.inv.model.ItemLocationHistory;
import com.xdp.inv.model.ItemWarehouseAllocation;
import com.xdp.inv.wms.request.model.WmsRequestHeader;
import com.xdp.inv.wms.request.model.WmsRequestLine;
import com.xdp.inv.wms.request.repository.WmsRequestLineRepo;
import com.xdp.inv.model.PricingPeriodBalance;
import com.xdp.inv.model.PricingRunError;
import com.xdp.inv.model.Serial;
import com.xdp.inv.model.SerialInventory;
import com.xdp.inv.model.SerialTransaction;
import com.xdp.inv.dto.filter.SerialFilter;
import com.xdp.inv.dto.request.ItemWarehouseAvailabilityListRequest;
import com.xdp.inv.repository.custom.ItemWarehouseAvailabilityRepo;
import com.xdp.inv.repository.custom.SerialQueryCustomRepo;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.hibernate.Session;
import org.hibernate.SessionFactory;
import org.hibernate.boot.MetadataSources;
import org.hibernate.boot.registry.StandardServiceRegistry;
import org.hibernate.boot.registry.StandardServiceRegistryBuilder;
import org.junit.jupiter.api.Test;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.domain.PageRequest;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.test.util.ReflectionTestUtils;
import org.mockito.ArgumentCaptor;

import java.lang.reflect.Method;
import java.util.List;
import java.util.Set;
import java.util.Collection;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class MdCatalogQueryCutoverTest {

    @Test
    void legacyReportQueriesNoLongerReadLocalCatalogTables() {
        for (Class<?> repository : List.of(InvHeaderRepo.class, ItemSiteHistoryRepo.class, LotMasterRepo.class)) {
            for (Method method : repository.getDeclaredMethods()) {
                Query query = method.getAnnotation(Query.class);
                if (query == null) continue;
                assertThat(query.value().replaceAll("/\\*[\\s\\S]*?\\*/", "")).as(repository.getSimpleName() + "." + method.getName())
                        .doesNotContain("jsonb_to_recordset", "md_items", ":catalog")
                        .doesNotContainPattern(
                                "(?i)scm_inv_service\\.(item|category|site|warehouse|warehouse_location)\\b");
            }
        }
    }

    @Test
    void migratedConstructorQueriesSelectPersistedColumnsWithoutCatalogPlaceholders() {
        for (Class<?> repository : List.of(InvAccountingRepo.class, InvAuditDetailRepo.class,
                InvHeaderRepo.class, InvTransactionRepo.class, ItemLocationRepo.class, ItemLocationHistoryRepo.class,
                ItemWarehouseAllocationRepo.class, LotMasterRepo.class, LotTransactionRepo.class,
                PrdInvRefRepo.class, PricingPeriodBalanceRepo.class, PricingRunErrorRepo.class, SerialTransactionRepo.class)) {
            for (Method method : repository.getDeclaredMethods()) {
                Query query = method.getAnnotation(Query.class);
                if (query != null && query.value().matches("(?is).*\\bSELECT\\s+NEW\\b.*")) {
                    assertThat(query.value()).as(repository.getSimpleName() + "." + method.getName())
                            .doesNotContainPattern("(?i)CAST\\(\\s*NULL\\s+AS\\s+\\w+\\s*\\)");
                }
            }
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    void nativeSerialPageUsesOnlyStockMovementAndLotIdsWithoutCatalogAliases() {
        NamedParameterJdbcTemplate jdbc = mock(NamedParameterJdbcTemplate.class);
        when(jdbc.query(anyString(), any(MapSqlParameterSource.class), any(RowMapper.class)))
                .thenReturn(List.of());
        SerialQueryCustomRepo repo = new SerialQueryCustomRepo(jdbc);
        ReflectionTestUtils.setField(repo, "dbSchema", "scm_inv_service");
        SerialFilter filter = new SerialFilter();
        filter.setKeyword("ITEM");

        repo.searchByHeader(137L, filter, PageRequest.of(0, 20));

        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        verify(jdbc).query(sql.capture(), any(MapSqlParameterSource.class), any(RowMapper.class));
        assertThat(sql.getValue()).contains("serial.item_id AS item_id", "history.to_site_id",
                        "history.to_warehouse_id", "history.to_location_id", "serial.item_code", "LIMIT :pageSize")
                .doesNotContain("scm_inv_service.item ", "scm_inv_service.site ", "scm_inv_service.warehouse ",
                        "scm_inv_service.warehouse_location ", "item.name", "site.code", "warehouse.code");
    }

    @Test
    void internalAvailabilityCallerCannotSilentlyDropAnUnresolvedCodeFilter() {
        NamedParameterJdbcTemplate jdbc = mock(NamedParameterJdbcTemplate.class);
        ItemWarehouseAvailabilityRepo repo = new ItemWarehouseAvailabilityRepo(jdbc, new ObjectMapper());
        ItemWarehouseAvailabilityListRequest request = new ItemWarehouseAvailabilityListRequest();
        request.setItemCodes(Set.of("UNRESOLVED"));
        assertThatThrownBy(() -> repo.list(137L, request, null, false))
                .isInstanceOf(IllegalArgumentException.class);
        verifyNoInteractions(jdbc);
    }

    @Test
    void serialAndSiteQueriesParseWithRealHibernateMappingsWithoutAnyCatalogEntityOrDatabase() throws Exception {
        StandardServiceRegistry registry = new StandardServiceRegistryBuilder()
                .applySetting("hibernate.dialect", "org.hibernate.dialect.PostgreSQLDialect")
                .applySetting("hibernate.boot.allow_jdbc_metadata_access", false)
                .applySetting("hibernate.hbm2ddl.auto", "none").build();
        try {
            MetadataSources metadata = new MetadataSources(registry);
            for (Class<?> entity : List.of(Serial.class, SerialInventory.class, SerialTransaction.class,
                    InvHeader.class, LotMaster.class, ItemSite.class, LotTransaction.class, InvTransaction.class,
                    InvAuditDetail.class, InvAccounting.class, LotCatalog.class, ItemLocation.class,
                    ItemLocationHistory.class, ItemWarehouseAllocation.class, WmsRequestHeader.class,
                    PricingPeriodBalance.class, PricingRunError.class, InvAudit.class, PrdInvRef.class,
                    WmsRequestLine.class, RefUsage.class, WmsTask.class, WmsTaskLine.class)) {
                metadata.addAnnotatedClass(entity);
            }
            // Parse/query plan thật với metamodel không có Item/Site/Warehouse/Location legacy.
            // Không execute query, không URL datasource, không tạo DB/H2 hoặc schema.
            try (SessionFactory factory = metadata.buildMetadata().buildSessionFactory();
                 Session session = factory.openSession()) {
                for (Class<?> repository : List.of(SerialRepo.class, SerialTransactionRepo.class, ItemSiteRepo.class,
                        LotTransactionRepo.class, LotMasterRepo.class, InvAccountingRepo.class,
                        ItemLocationRepo.class, ItemLocationHistoryRepo.class, ItemWarehouseAllocationRepo.class,
                        PricingPeriodBalanceRepo.class, PricingRunErrorRepo.class, InvAuditRepo.class,
                        InvAuditDetailRepo.class, PrdInvRefRepo.class)) {
                    for (Method method : repository.getDeclaredMethods()) {
                        Query query = method.getAnnotation(Query.class);
                        if (query != null && !query.nativeQuery()) {
                            session.createQuery(query.value());
                        }
                    }
                }
                for (Method method : InvTransactionRepo.class.getDeclaredMethods()) {
                    Query query = method.getAnnotation(Query.class);
                    if (query != null && !query.nativeQuery()
                            && (query.value().contains("NEW com.xdp.scm_inv.sdk.dto.InvTransactionDTO")
                            || query.value().contains("AS selectedLotCatalogId")
                            || method.getName().equals("findByCatalogItemIds")
                            || method.getName().equals("findAllByTypesAndDateRange")
                            || method.getName().equals("findReceiptDetailsForInvoice")
                            || method.getName().equals("findPutAwaySourceLinesByHeaderIds"))) {
                        session.createQuery(query.value());
                    }
                }
                for (Method method : InvHeaderRepo.class.getDeclaredMethods()) {
                    if (Set.of("findGrProdReceiptLines", "findGiProdIssueLines", "findSoldQuantities", "findPrdProdReceipts",
                                    "searchAvailablePutAwaySources", "findPutAwaySourceItemIds")
                            .contains(method.getName())) {
                        session.createQuery(method.getAnnotation(Query.class).value());
                    }
                }
                session.createQuery(WmsRequestLineRepo.class.getMethod("findReferenceLinesByHeaderIds", Long.class,
                        Collection.class).getAnnotation(Query.class).value());
            }
        } finally {
            StandardServiceRegistryBuilder.destroy(registry);
        }
    }

    @Test
    void dormantHistoryProjectionsNoLongerRegisterCatalogQueriesAtStartup() {
        for (Class<?> repository : List.of(ItemSiteHistoryRepo.class, ItemWarehouseHistoryRepo.class)) {
            for (Method method : repository.getDeclaredMethods()) {
                Query query = method.getAnnotation(Query.class);
                if (query != null) {
                    assertThat(query.value()).doesNotContain("JOIN Item ", "JOIN Site ", "JOIN Warehouse ",
                            "JOIN WarehouseLocation ");
                }
            }
        }
    }

    @Test
    void auditQueriesKeepOwnerAndWorkflowAccessWithoutReadingLocalSiteMembership() {
        for (Method method : InvAuditRepo.class.getDeclaredMethods()) {
            Query query = method.getAnnotation(Query.class);
            if (query == null) continue;
            assertThat(query.value()).doesNotContain("JOIN {h-schema}site ", "JOIN {h-schema}warehouse ",
                    "JOIN {h-schema}warehouse_location ", "JOIN {h-schema}involve ", "FROM {h-schema}involve ");
            if (Set.of("search", "searchMobile", "countTaskSummary").contains(method.getName())) {
                assertThat(query.value()).contains("ia.site_id IN (:readSiteIds)", "OR ia.create_by = :uid",
                        "workflow_task_involve", "workflow_group");
            }
        }
    }
}
