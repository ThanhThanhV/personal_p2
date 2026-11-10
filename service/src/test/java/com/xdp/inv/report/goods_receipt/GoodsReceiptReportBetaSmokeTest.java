package com.xdp.inv.report.goods_receipt;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.xdp.inv.report.goods_receipt.dto.GoodsReceiptReportRequest;
import com.xdp.inv.report.goods_receipt.repository.GoodsReceiptReportRepository;
import com.xdp.inv.report.goods_receipt.service.GoodsReceiptReportService;
import com.xdp.lib.dto.RequestContext;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.springframework.test.util.ReflectionTestUtils;

import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static com.xdp.inv.report.goods_receipt.GoodsReceiptReportServiceTest.catalog;

@EnabledIfEnvironmentVariable(named = "GOODS_RECEIPT_BETA_DB_TEST", matches = "true")
class GoodsReceiptReportBetaSmokeTest {

    @Test
    void cancellationAndMixedUnitsAreMappedAgainstBeta() throws Exception {
        try (Connection connection = DriverManager.getConnection(System.getenv("AUDIT_DB_URL"),
                System.getenv("AUDIT_DB_USER"), System.getenv("AUDIT_DB_PASSWORD"))) {
            connection.setReadOnly(true);
            NamedParameterJdbcTemplate jdbc = new NamedParameterJdbcTemplate(
                    new SingleConnectionDataSource(connection, true));
            GoodsReceiptReportRepository repository = new GoodsReceiptReportRepository(jdbc, new ObjectMapper());
            ReflectionTestUtils.setField(repository, "dbSchema", "scm_inv_service");

            Map<String, Object> canceled = jdbc.queryForMap("""
                    SELECT company_id, code FROM scm_inv_service.inv_header
                    WHERE status=1 AND transaction IN ('GR','ADJ-IN') AND ref_type='DOCUMENT-CANCEL'
                    ORDER BY document_date DESC LIMIT 1
                    """, Map.of());
            GoodsReceiptReportRequest canceledRequest = new GoodsReceiptReportRequest();
            canceledRequest.setDocumentCodes(List.of((String) canceled.get("code")));
            var canceledResult = repository.searchHeaders(
                    ((Number) canceled.get("company_id")).longValue(), canceledRequest, 0, 10, "{}");
            assertThat(canceledResult.rows()).hasSize(1).allSatisfy(header -> {
                assertThat(header.cancellationDocument()).isTrue();
                if (header.mixedUnits()) assertThat(header.totalQuantity()).isNull();
                else assertThat(header.totalQuantity()).isNotPositive();
                assertThat(header.totalAmount()).isNotPositive();
                assertThat(header.details()).allSatisfy(detail -> {
                    assertThat(detail.quantity()).isNotPositive();
                    assertThat(detail.amount()).isNotPositive();
                });
            });
            assertThat(new GoodsReceiptReportService(repository, catalog(), new ObjectMapper()).export(
                    RequestContext.of(((Number) canceled.get("company_id")).longValue(), "beta-test"),
                    canceledRequest)).hasSize(1);

            Map<String, Object> mixed = jdbc.queryForMap("""
                    SELECT ih.company_id, ih.code
                    FROM scm_inv_service.inv_header ih
                    JOIN scm_inv_service.inv_transaction it
                      ON it.company_id=ih.company_id AND it.inv_header_id=ih.id AND it.status=1
                    WHERE ih.status=1 AND ih.transaction IN ('GR','ADJ-IN')
                    GROUP BY ih.company_id, ih.id, ih.code
                    HAVING COUNT(DISTINCT COALESCE(NULLIF(UPPER(TRIM(it.unit)),''),'#')) > 1
                    ORDER BY COUNT(*) DESC LIMIT 1
                    """, Map.of());
            GoodsReceiptReportRequest mixedRequest = new GoodsReceiptReportRequest();
            mixedRequest.setDocumentCodes(List.of((String) mixed.get("code")));
            var mixedResult = repository.searchHeaders(
                    ((Number) mixed.get("company_id")).longValue(), mixedRequest, 0, 10, "{}");
            assertThat(mixedResult.rows()).hasSize(1).allSatisfy(header -> {
                assertThat(header.mixedUnits()).isTrue();
                assertThat(header.totalQuantity()).isNull();
            });
        }
    }

    @Test
    void transferReceiptsRunAgainstBeta() throws Exception {
        try (Connection connection = DriverManager.getConnection(System.getenv("AUDIT_DB_URL"),
                System.getenv("AUDIT_DB_USER"), System.getenv("AUDIT_DB_PASSWORD"))) {
            connection.setReadOnly(true);
            NamedParameterJdbcTemplate jdbc = new NamedParameterJdbcTemplate(
                    new SingleConnectionDataSource(connection, true));
            Map<String, Object> sample = jdbc.queryForMap("""
                    SELECT company_id, MAX(document_date) max_document_date
                    FROM scm_inv_service.inv_header
                    WHERE status=1 AND transaction='TRANSFER' AND document_date IS NOT NULL
                    GROUP BY company_id ORDER BY COUNT(*) DESC LIMIT 1
                    """, Map.of());
            long companyId = ((Number) sample.get("company_id")).longValue();
            Instant maxDate = ((Timestamp) sample.get("max_document_date")).toInstant();
            GoodsReceiptReportRequest request = new GoodsReceiptReportRequest();
            request.setFromDocumentDate(maxDate.minus(3650, ChronoUnit.DAYS));
            request.setToDocumentDate(maxDate);
            request.setTransactions(List.of("TRANSFER"));

            var transferShapes = jdbc.queryForList("""
                    SELECT lt.status, COALESCE(lt.ref_type,'<NULL>') ref_type,
                           COUNT(*) row_count, COUNT(DISTINCT ih.id) header_count
                    FROM scm_inv_service.inv_header ih
                    LEFT JOIN scm_inv_service.lot_transaction lt
                      ON lt.company_id=ih.company_id AND lt.inv_header_id=ih.id
                    WHERE ih.company_id=:companyId AND ih.status=1 AND ih.transaction='TRANSFER'
                    GROUP BY lt.status, COALESCE(lt.ref_type,'<NULL>')
                    ORDER BY lt.status, ref_type
                    """, Map.of("companyId", companyId));
            System.out.println("GOODS_RECEIPT_BETA_TRANSFER_SHAPES=" + transferShapes);

            GoodsReceiptReportRepository repository = new GoodsReceiptReportRepository(jdbc, new ObjectMapper());
            ReflectionTestUtils.setField(repository, "dbSchema", "scm_inv_service");
            var result = repository.searchHeaders(companyId, request, 0, 10, "{}");

            assertThat(result.totalElements()).isPositive();
            assertThat(result.rows()).isNotEmpty().allSatisfy(header -> {
                assertThat(header.transaction()).isEqualTo("TRANSFER");
                assertThat(header.details()).allSatisfy(detail -> {
                    assertThat(detail.invTransactionId()).isNull();
                    assertThat(detail.transferWarehouseId()).isNotNull();
                });
            });
            System.out.println("GOODS_RECEIPT_BETA_TRANSFER companyId=" + companyId
                    + ", totalElements=" + result.totalElements() + ", pageRows=" + result.rows().size());
        }
    }

    @Test
    void auditReceiptDataShapesAgainstBeta() throws Exception {
        try (Connection connection = DriverManager.getConnection(System.getenv("AUDIT_DB_URL"),
                System.getenv("AUDIT_DB_USER"), System.getenv("AUDIT_DB_PASSWORD"))) {
            connection.setReadOnly(true);
            NamedParameterJdbcTemplate jdbc = new NamedParameterJdbcTemplate(
                    new SingleConnectionDataSource(connection, true));
            long companyId = ((Number) jdbc.queryForObject("""
                    SELECT company_id FROM scm_inv_service.inv_header
                    WHERE status=1 AND transaction IN ('GR','ADJ-IN','TRANSFER')
                    GROUP BY company_id ORDER BY COUNT(*) DESC LIMIT 1
                    """, Map.of(), Long.class)).longValue();
            Map<String, Object> params = Map.of("companyId", companyId);

            var headerShapes = jdbc.queryForList("""
                    SELECT transaction, COALESCE(ref_type,'<NULL>') ref_type,
                           COUNT(*) header_count,
                           COUNT(*) FILTER (WHERE canceled=TRUE) canceled_count
                    FROM scm_inv_service.inv_header
                    WHERE company_id=:companyId AND status=1 AND transaction IN ('GR','ADJ-IN','TRANSFER')
                    GROUP BY transaction, COALESCE(ref_type,'<NULL>')
                    ORDER BY transaction, ref_type
                    """, params);
            var largestReceipts = jdbc.queryForList("""
                    SELECT ih.transaction, COUNT(*) detail_count,
                           COUNT(DISTINCT COALESCE(NULLIF(UPPER(TRIM(it.unit)),''),'#')) unit_count
                    FROM scm_inv_service.inv_header ih
                    JOIN scm_inv_service.inv_transaction it
                      ON it.company_id=ih.company_id AND it.inv_header_id=ih.id AND it.status=1
                    WHERE ih.company_id=:companyId AND ih.status=1 AND ih.transaction IN ('GR','ADJ-IN')
                    GROUP BY ih.id, ih.transaction
                    ORDER BY detail_count DESC LIMIT 5
                    """, params);
            var lotRefs = jdbc.queryForList("""
                    SELECT COALESCE(ref_type,'<NULL>') ref_type, COUNT(*) row_count
                    FROM scm_inv_service.lot_transaction
                    WHERE company_id=:companyId AND status=1
                    GROUP BY COALESCE(ref_type,'<NULL>') ORDER BY ref_type
                    """, params);
            var accountingShapes = jdbc.queryForList("""
                    SELECT COALESCE(type,'<NULL>') type, COALESCE(ref_type,'<NULL>') ref_type,
                           COUNT(*) row_count
                    FROM scm_inv_service.inv_accounting
                    WHERE company_id=:companyId AND status=1
                    GROUP BY COALESCE(type,'<NULL>'), COALESCE(ref_type,'<NULL>')
                    ORDER BY type, ref_type
                    """, params);
            var eligibility = jdbc.queryForMap("""
                    SELECT COUNT(DISTINCT ih.id) candidate_headers,
                           COUNT(DISTINCT ih.id) FILTER (WHERE it.id IS NOT NULL) with_active_detail,
                           COUNT(DISTINCT ih.id) FILTER (WHERE item.id IS NOT NULL) with_item,
                           COUNT(DISTINCT ih.id) FILTER (WHERE warehouse.id IS NOT NULL) with_warehouse
                    FROM scm_inv_service.inv_header ih
                    LEFT JOIN scm_inv_service.inv_transaction it
                      ON it.company_id=ih.company_id AND it.inv_header_id=ih.id AND it.status=1
                    LEFT JOIN scm_inv_service.item item
                      ON item.company_id=ih.company_id AND item.id=it.item_id
                    LEFT JOIN scm_inv_service.warehouse warehouse
                      ON warehouse.company_id=ih.company_id AND warehouse.id=it.warehouse_id
                    WHERE ih.company_id=:companyId AND ih.status=1 AND ih.transaction IN ('GR','ADJ-IN')
                    """, params);
            var globalTransactions = jdbc.queryForList("""
                    SELECT transaction, COUNT(*) header_count, COUNT(DISTINCT company_id) company_count
                    FROM scm_inv_service.inv_header
                    WHERE status=1
                    GROUP BY transaction ORDER BY header_count DESC
                    """, Map.of());

            assertThat(headerShapes).isNotEmpty();
            System.out.println("GOODS_RECEIPT_BETA_HEADER_SHAPES=" + headerShapes);
            System.out.println("GOODS_RECEIPT_BETA_LARGEST_RECEIPTS=" + largestReceipts);
            System.out.println("GOODS_RECEIPT_BETA_LOT_REFS=" + lotRefs);
            System.out.println("GOODS_RECEIPT_BETA_ACCOUNTING_SHAPES=" + accountingShapes);
            System.out.println("GOODS_RECEIPT_BETA_ELIGIBILITY=" + eligibility);
            System.out.println("GOODS_RECEIPT_BETA_GLOBAL_TRANSACTIONS=" + globalTransactions);
        }
    }

    @Test
    void pagedQueryAndExplainRunReadOnlyAgainstBeta() throws Exception {
        try (Connection connection = DriverManager.getConnection(System.getenv("AUDIT_DB_URL"),
                System.getenv("AUDIT_DB_USER"), System.getenv("AUDIT_DB_PASSWORD"))) {
            connection.setReadOnly(true);
            NamedParameterJdbcTemplate jdbc = new NamedParameterJdbcTemplate(
                    new SingleConnectionDataSource(connection, true));

        Map<String, Object> sample = jdbc.queryForMap("""
                SELECT company_id, MAX(document_date) max_document_date
                FROM scm_inv_service.inv_header
                WHERE status=1 AND transaction IN ('GR','ADJ-IN','TRANSFER') AND document_date IS NOT NULL
                GROUP BY company_id
                ORDER BY COUNT(*) DESC
                LIMIT 1
                """, Map.of());
        long companyId = ((Number) sample.get("company_id")).longValue();
        Instant maxDate = ((Timestamp) sample.get("max_document_date")).toInstant();
        long auditDays = Long.parseLong(System.getenv().getOrDefault("GOODS_RECEIPT_BETA_DAYS", "30"));

        GoodsReceiptReportRequest request = new GoodsReceiptReportRequest();
        request.setFromDocumentDate(maxDate.minus(auditDays, ChronoUnit.DAYS));
        request.setToDocumentDate(maxDate);
        request.setTransactions(List.of("GR", "ADJ-IN", "TRANSFER"));

        GoodsReceiptReportRepository repository = new GoodsReceiptReportRepository(jdbc, new ObjectMapper());
        ReflectionTestUtils.setField(repository, "dbSchema", "scm_inv_service");

        long started = System.nanoTime();
        var firstPage = repository.searchHeaders(companyId, request, 0, 10, "{}");
        long elapsedMs = (System.nanoTime() - started) / 1_000_000;
        assertThat(firstPage.totalElements()).isPositive();
        assertThat(firstPage.rows()).isNotEmpty().hasSizeLessThanOrEqualTo(10);
        assertThat(firstPage.rows()).allSatisfy(header -> {
            assertThat(header.headerId()).isNotNull();
            assertThat(header.details()).hasSize((int) header.detailCount());
            if (header.mixedUnits()) assertThat(header.totalQuantity()).isNull();
        });

        var emptyPage = repository.searchHeaders(companyId, request, Integer.MAX_VALUE / 10, 10, "{}");
        assertThat(emptyPage.rows()).isEmpty();
        assertThat(emptyPage.totalElements()).isEqualTo(firstPage.totalElements());

        String reportSql = new ClassPathResource(GoodsReceiptReportRepository.SQL_RESOURCE)
                .getContentAsString(StandardCharsets.UTF_8).replace("{schema}", "scm_inv_service");
        MapSqlParameterSource parameters = ReflectionTestUtils.invokeMethod(repository, "parameters", companyId, request);
        assertThat(parameters).isNotNull();
        parameters.addValue("limit", 10).addValue("offset", 0L).addValue("catalog", "{}");
        String plan = String.join(System.lineSeparator(), jdbc.queryForList(
                "EXPLAIN (ANALYZE, BUFFERS, FORMAT TEXT) " + reportSql, parameters, String.class));
        assertThat(plan).contains("actual time");

        System.out.println("GOODS_RECEIPT_BETA companyId=" + companyId
                + ", period=" + request.getFromDocumentDate() + ".." + request.getToDocumentDate()
                + ", totalElements=" + firstPage.totalElements() + ", pageRows=" + firstPage.rows().size()
                + ", elapsedMs=" + elapsedMs);
        System.out.println("GOODS_RECEIPT_BETA_EXPLAIN=" + System.lineSeparator() + plan);
        }
    }
}
