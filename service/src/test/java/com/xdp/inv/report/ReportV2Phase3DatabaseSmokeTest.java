package com.xdp.inv.report;

import com.fasterxml.jackson.databind.ObjectMapper;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.mock;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.any;
import java.io.IOException;
import com.xdp.md.sdk.shared.WarehouseLocationSharedService;
import com.xdp.md.sdk.shared.WarehouseSharedService;
import com.xdp.md.sdk.shared.SiteSharedService;
import com.xdp.md.sdk.shared.ItemSharedService;
import com.xdp.md.sdk.shared.CategorySharedService;
import com.xdp.md.sdk.dto.WarehouseLocationDTO;
import com.xdp.md.sdk.dto.WarehouseDTO;
import com.xdp.md.sdk.dto.SiteDTO;
import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.md.sdk.dto.CategoryDetailsDTO;
import com.xdp.inv.integration.MdInventoryCatalog;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.core.type.TypeReference;
import com.xdp.inv.report.goods_issue.dto.GoodsIssueReportRequest;
import com.xdp.inv.report.goods_issue.dto.GoodsIssueAccountingStatus;
import com.xdp.inv.report.goods_issue.repository.GoodsIssueReportRepository;
import com.xdp.inv.report.goods_receipt.dto.GoodsReceiptReportRequest;
import com.xdp.inv.report.goods_receipt.dto.GoodsReceiptAccountingStatus;
import com.xdp.inv.report.goods_receipt.repository.GoodsReceiptReportRepository;
import com.xdp.inv.report.inventory.dto.InventoryBalanceReportRequest;
import com.xdp.inv.report.inventory.repository.InventoryBalanceReportCustomRepo;
import com.xdp.inv.report.item_history.dto.ItemHistoryReportRequest;
import com.xdp.inv.report.item_history.dto.ItemHistoryReportSort;
import com.xdp.inv.report.item_history.repository.ItemHistoryReportCustomRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.springframework.test.util.ReflectionTestUtils;

import java.sql.Connection;
import java.sql.DriverManager;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** Read-only SQL/mapping smoke test shared by dev and beta for the Phase 3 report-v2 changes. */
@EnabledIfEnvironmentVariable(named = "REPORT_V2_PHASE3_DB_TEST", matches = "true")
public class ReportV2Phase3DatabaseSmokeTest {

    @Test
    void allChangedReportQueriesExecuteForTheRequestedCompany() throws Exception {
        long companyId = Long.parseLong(System.getenv("AUDIT_CID"));
        Instant asOf = Instant.now();
        Instant fromDate = asOf.minus(60, ChronoUnit.DAYS);

        try (Connection connection = DriverManager.getConnection(
                System.getenv("AUDIT_DB_URL"),
                System.getenv("AUDIT_DB_USER"),
                System.getenv("AUDIT_DB_PASSWORD"))) {
            connection.setReadOnly(true);
            NamedParameterJdbcTemplate jdbc = new NamedParameterJdbcTemplate(
                    new SingleConnectionDataSource(connection, true));
            ObjectMapper objectMapper = new ObjectMapper();

            GoodsIssueReportRepository issueRepository = new GoodsIssueReportRepository(jdbc, objectMapper);
            ReflectionTestUtils.setField(issueRepository, "dbSchema", "scm_inv_service");
            GoodsIssueReportRequest issueRequest = new GoodsIssueReportRequest();
            issueRequest.setFromDocumentDate(fromDate);
            issueRequest.setToDocumentDate(asOf);
            var issues = issueRepository.searchHeaders(companyId, issueRequest, 0, 5, "{}");
            assertThat(issues.totalElements()).isNotNegative();
            assertThat(issues.rows()).hasSizeLessThanOrEqualTo(5);

            GoodsReceiptReportRepository receiptRepository = new GoodsReceiptReportRepository(jdbc, objectMapper);
            ReflectionTestUtils.setField(receiptRepository, "dbSchema", "scm_inv_service");
            GoodsReceiptReportRequest receiptRequest = new GoodsReceiptReportRequest();
            receiptRequest.setFromDocumentDate(fromDate);
            receiptRequest.setToDocumentDate(asOf);
            var receipts = receiptRepository.searchHeaders(companyId, receiptRequest, 0, 5, "{}");
            assertThat(receipts.totalElements()).isNotNegative();
            assertThat(receipts.rows()).hasSizeLessThanOrEqualTo(5);

            verifyTransferSourceTargetAndAccountingWhenDataExists(
                    jdbc, companyId, issueRepository, receiptRepository);

            ItemHistoryReportCustomRepository historyRepository =
                    new ItemHistoryReportCustomRepository(jdbc);
            ReflectionTestUtils.setField(historyRepository, "dbSchema", "scm_inv_service");
            ItemHistoryReportRequest historyRequest = new ItemHistoryReportRequest();
            historyRequest.setFromDate(fromDate);
            historyRequest.setToDate(asOf);
            var history = historyRepository.search(companyId, historyRequest, 0, 5,
                    ItemHistoryReportSort.TRANSACTION_DATE, "DESC", System.getenv("ITEM_HISTORY_MD_CATALOG_JSON"));
            assertThat(history.totalElements()).isNotNegative();
            assertThat(history.rows()).hasSizeLessThanOrEqualTo(5);

            InventoryBalanceReportCustomRepo inventoryRepository = new InventoryBalanceReportCustomRepo(jdbc);
            ReflectionTestUtils.setField(inventoryRepository, "dbSchema", "scm_inv_service");
            InventoryBalanceReportRequest inventoryRequest = new InventoryBalanceReportRequest();
            inventoryRequest.setPage(0);
            inventoryRequest.setSize(5);
            LocalDate reportMonth = asOf.atZone(ZoneOffset.UTC).toLocalDate().withDayOfMonth(1);
            var inventory = inventoryRepository.searchReportDataset(
                    companyId, reportMonth, reportMonth, asOf, inventoryRequest,
                    System.getenv("INVENTORY_MD_CATALOG_JSON"));
            // Repository returns the complete month-by-bucket dataset; pagination is applied by the service
            // after sequential WAC valuation, so only assert successful mapping at this layer.
            assertThat(inventory.rows()).isNotNull();
        }
    }

    private void verifyTransferSourceTargetAndAccountingWhenDataExists(
            NamedParameterJdbcTemplate jdbc,
            long companyId,
            GoodsIssueReportRepository issueRepository,
            GoodsReceiptReportRepository receiptRepository
    ) {
        List<String> transferCodes = jdbc.queryForList("""
                SELECT code
                FROM scm_inv_service.inv_header
                WHERE company_id=:companyId AND status=1 AND transaction='TRANSFER'
                ORDER BY document_date DESC, id DESC
                LIMIT 3
                """, Map.of("companyId", companyId), String.class);
        if (transferCodes.isEmpty()) return;

        GoodsIssueReportRequest issueRequest = new GoodsIssueReportRequest();
        issueRequest.setTransactions(List.of("TRANSFER"));
        issueRequest.setDocumentCodes(transferCodes);
        var issues = issueRepository.searchHeaders(companyId, issueRequest, 0, transferCodes.size(), "{}");
        assertThat(issues.rows()).isNotEmpty().allSatisfy(header ->
                assertThat(header.transactions()).allSatisfy(transaction -> {
                    List<Long> sourceIds = jdbc.queryForList("""
                            SELECT id FROM scm_inv_service.lot_transaction
                            WHERE company_id=:companyId AND inv_transaction_id=:transactionId
                              AND status IN (1,5) AND UPPER(ref_type)='SOURCE'
                            """, Map.of("companyId", companyId,
                                    "transactionId", transaction.invTransactionId()), Long.class);
                    assertThat(transaction.lots()).extracting(lot -> lot.lotTransactionId())
                            .containsExactlyInAnyOrderElementsOf(sourceIds);
                    boolean sameSite = jdbc.queryForObject("""
                            SELECT COALESCE(to_site_id,site_id)=site_id
                            FROM scm_inv_service.inv_transaction
                            WHERE company_id=:companyId AND id=:transactionId
                            """, Map.of("companyId", companyId,
                                    "transactionId", transaction.invTransactionId()), Boolean.class);
                    if (sameSite) {
                        assertThat(transaction.accountingStatus())
                                .isEqualTo(GoodsIssueAccountingStatus.NOT_APPLICABLE);
                        assertThat(transaction.accountingBalanced()).isFalse();
                    } else {
                        assertThat(transaction.accountingStatus())
                                .isNotEqualTo(GoodsIssueAccountingStatus.NOT_APPLICABLE);
                    }
                }));

        GoodsReceiptReportRequest receiptRequest = new GoodsReceiptReportRequest();
        receiptRequest.setTransactions(List.of("TRANSFER"));
        receiptRequest.setDocumentCodes(transferCodes);
        var receipts = receiptRepository.searchHeaders(companyId, receiptRequest, 0, transferCodes.size(), "{}");
        assertThat(receipts.rows()).isNotEmpty().allSatisfy(header ->
                assertThat(header.details()).allSatisfy(detail -> {
                    String refType = jdbc.queryForObject("""
                            SELECT UPPER(ref_type) FROM scm_inv_service.lot_transaction
                            WHERE company_id=:companyId AND id=:movementId
                            """, Map.of("companyId", companyId,
                                    "movementId", detail.movementId()), String.class);
                    assertThat(refType).isEqualTo("TARGET");
                    boolean sameSite = jdbc.queryForObject("""
                            SELECT COALESCE(to_site_id,site_id)=site_id
                            FROM scm_inv_service.inv_transaction
                            WHERE company_id=:companyId AND id=:transactionId
                            """, Map.of("companyId", companyId,
                                    "transactionId", detail.invTransactionId()), Boolean.class);
                    if (sameSite) {
                        assertThat(detail.accountingStatus())
                                .isEqualTo(GoodsReceiptAccountingStatus.NOT_APPLICABLE);
                        assertThat(detail.accountingBalanced()).isFalse();
                    } else {
                        assertThat(detail.accountingStatus())
                                .isNotEqualTo(GoodsReceiptAccountingStatus.NOT_APPLICABLE);
                    }
                }));
    }
    // Opt-in smoke nhận snapshot DTO MD, không dùng catalog Kho để giả kết quả MD.
    // INVENTORY_MD_REFERENCES_JSON: {"items":{"id":ItemDTO},"sites":{},"warehouses":{},"locations":{},"categories":{}}.
    public static MdInventoryCatalog mdCatalog() {
        try {
            String snapshot = System.getenv("INVENTORY_MD_REFERENCES_JSON");
            if (snapshot == null || snapshot.isBlank()) {
                throw new IllegalStateException("INVENTORY_MD_REFERENCES_JSON is required for MD report smoke");
            }
            ObjectMapper mapper = new ObjectMapper().findAndRegisterModules();
            JsonNode data = mapper.readTree(snapshot);
            Map<Long, ItemDTO> itemRows = mapper.convertValue(data.path("items"), new TypeReference<Map<Long, ItemDTO>>() {});
            Map<Long, SiteDTO> siteRows = mapper.convertValue(data.path("sites"), new TypeReference<Map<Long, SiteDTO>>() {});
            Map<Long, WarehouseDTO> warehouseRows = mapper.convertValue(data.path("warehouses"), new TypeReference<Map<Long, WarehouseDTO>>() {});
            Map<Long, WarehouseLocationDTO> locationRows = mapper.convertValue(data.path("locations"), new TypeReference<Map<Long, WarehouseLocationDTO>>() {});
            Map<Long, CategoryDetailsDTO> categoryRows = mapper.convertValue(data.path("categories"), new TypeReference<Map<Long, CategoryDetailsDTO>>() {});
            ItemSharedService items = mock(ItemSharedService.class);
            SiteSharedService sites = mock(SiteSharedService.class);
            WarehouseSharedService warehouses = mock(WarehouseSharedService.class);
            WarehouseLocationSharedService locations = mock(WarehouseLocationSharedService.class);
            CategorySharedService categories = mock(CategorySharedService.class);
            when(items.findMapByIds(anyLong(), anyString(), any())).thenReturn(itemRows);
            when(sites.findMapByIds(anyLong(), anyString(), any())).thenReturn(siteRows);
            when(warehouses.findMapByIds(anyLong(), anyString(), any())).thenReturn(warehouseRows);
            when(locations.findMapByIds(anyLong(), anyString(), any())).thenReturn(locationRows);
            when(categories.findMapByIds(anyLong(), anyString(), any())).thenReturn(categoryRows);
            return new MdInventoryCatalog(categories, items, sites, warehouses, locations);
        } catch (IOException exception) {
            throw new IllegalStateException("Invalid MD report smoke snapshot", exception);
        }
    }
}
