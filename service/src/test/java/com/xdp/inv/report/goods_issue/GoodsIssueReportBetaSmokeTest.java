package com.xdp.inv.report.goods_issue;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.xdp.inv.report.goods_issue.dto.GoodsIssueReportRequest;
import com.xdp.inv.report.goods_issue.repository.GoodsIssueReportRepository;
import com.xdp.inv.report.goods_issue.service.GoodsIssueReportService;
import com.xdp.lib.dto.RequestContext;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.springframework.test.util.ReflectionTestUtils;

import java.sql.Connection;
import java.sql.DriverManager;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static com.xdp.inv.report.goods_issue.GoodsIssueReportServiceTest.catalog;

@EnabledIfEnvironmentVariable(named = "GOODS_ISSUE_BETA_DB_TEST", matches = "true")
class GoodsIssueReportBetaSmokeTest {

    @Test
    void executesNestedReportAgainstBetaWithoutDuplicatingChildren() throws Exception {
        try (Connection connection = connection()) {
            NamedParameterJdbcTemplate jdbc = jdbc(connection);
            Long companyId = jdbc.queryForObject("""
                    SELECT company_id
                    FROM scm_inv_service.inv_header
                    WHERE status=1 AND transaction='GI' AND COALESCE(trans_type,'')<>'GI-RET'
                    GROUP BY company_id
                    ORDER BY COUNT(*) DESC
                    LIMIT 1
                    """, Map.of(), Long.class);
            GoodsIssueReportRepository repository = new GoodsIssueReportRepository(jdbc, new ObjectMapper());
            ReflectionTestUtils.setField(repository, "dbSchema", "scm_inv_service");

            Instant started = Instant.now();
            var firstPage = repository.searchHeaders(companyId, request(false), 0, 5, "{}");
            long elapsedMillis = Duration.between(started, Instant.now()).toMillis();

            assertThat(firstPage.totalElements()).isPositive();
            assertThat(firstPage.rows()).isNotEmpty().hasSizeLessThanOrEqualTo(5);
            assertThat(firstPage.rows()).allSatisfy(header -> {
                assertThat(header.transactionType()).isNotEqualTo("GI-RET");
                assertThat(header.transactions()).hasSize((int) header.transactionCount());
                assertThat(header.transactions()).allSatisfy(transaction -> {
                    assertThat(transaction.invTransactionId()).isNotNull();
                    assertThat(transaction.lots().stream().map(lot -> lot.lotTransactionId()).toList())
                            .doesNotHaveDuplicates();
                    assertThat(transaction.debitAccounts().stream()
                            .map(account -> account.accountingId()).toList()).doesNotHaveDuplicates();
                    assertThat(transaction.creditAccounts().stream()
                            .map(account -> account.accountingId()).toList()).doesNotHaveDuplicates();
                    assertThat(transaction.lots()).allSatisfy(lot -> {
                        assertThat(lot.lotId()).isNotNull();
                        assertThat(lot.lotCode()).isNotBlank();
                    });
                });
            });

            var outsidePage = repository.searchHeaders(companyId, request(false), 1_000_000, 5, "{}");
            assertThat(outsidePage.rows()).isEmpty();
            assertThat(outsidePage.totalElements()).isEqualTo(firstPage.totalElements());
            System.out.println("GOODS_ISSUE_BETA_REPORT_MS=" + elapsedMillis
                    + ", headers=" + firstPage.rows().size()
                    + ", total=" + firstPage.totalElements());
        }
    }

    @Test
    void handlesReturnsAndCancellationSignsAgainstBeta() throws Exception {
        try (Connection connection = connection()) {
            NamedParameterJdbcTemplate jdbc = jdbc(connection);
            GoodsIssueReportRepository repository = new GoodsIssueReportRepository(jdbc, new ObjectMapper());
            ReflectionTestUtils.setField(repository, "dbSchema", "scm_inv_service");

            Map<String, Object> returnHeader = jdbc.queryForMap("""
                    SELECT company_id,code
                    FROM scm_inv_service.inv_header
                    WHERE status=1 AND transaction='GI' AND trans_type='GI-RET'
                    ORDER BY id DESC LIMIT 1
                    """, Map.of());
            GoodsIssueReportRequest returnRequest = request(true);
            returnRequest.setDocumentCodes(java.util.List.of((String) returnHeader.get("code")));
            var returnResult = repository.searchHeaders(((Number) returnHeader.get("company_id")).longValue(),
                    returnRequest, 0, 5, "{}");
            assertThat(returnResult.rows()).singleElement()
                    .satisfies(header -> assertThat(header.transactionType()).isEqualTo("GI-RET"));

            Map<String, Object> canceledHeader = jdbc.queryForMap("""
                    SELECT company_id,code
                    FROM scm_inv_service.inv_header
                    WHERE status=1 AND transaction='GI' AND ref_type='DOCUMENT-CANCEL'
                    ORDER BY id DESC LIMIT 1
                    """, Map.of());
            GoodsIssueReportRequest cancelRequest = request(false);
            cancelRequest.setDocumentCodes(java.util.List.of((String) canceledHeader.get("code")));
            var cancelResult = repository.searchHeaders(((Number) canceledHeader.get("company_id")).longValue(),
                    cancelRequest, 0, 5, "{}");
            assertThat(cancelResult.rows()).singleElement().satisfies(header -> {
                assertThat(header.cancellationDocument()).isTrue();
                assertThat(header.transactions()).allSatisfy(transaction -> {
                    assertThat(transaction.quantity()).isNotPositive();
                    assertThat(transaction.amount()).isNotPositive();
                    assertThat(transaction.lots()).allSatisfy(lot -> {
                        assertThat(lot.quantity()).isNotPositive();
                        assertThat(lot.amount()).isNotPositive();
                    });
                });
            });
            assertThat(new GoodsIssueReportService(repository, catalog(), new ObjectMapper()).export(
                    RequestContext.of(((Number) canceledHeader.get("company_id")).longValue(), "beta-test"),
                    cancelRequest)).hasSize(1);
        }
    }

    @Test
    void auditIssueRelationshipsAgainstBeta() throws Exception {
        try (Connection connection = connection()) {
            NamedParameterJdbcTemplate jdbc = jdbc(connection);

            var headers = jdbc.queryForList("""
                    SELECT transaction, trans_type, COALESCE(ref_type,'<NULL>') ref_type,
                           COUNT(*) header_count, COUNT(DISTINCT company_id) company_count
                    FROM scm_inv_service.inv_header
                    WHERE status=1 AND transaction IN ('GI','ADJ-OUT','TRANSFER')
                    GROUP BY transaction, trans_type, COALESCE(ref_type,'<NULL>')
                    ORDER BY transaction, trans_type, ref_type
                    """, Map.of());
            var transactionShapes = jdbc.queryForList("""
                    SELECT ih.transaction, ih.trans_type,
                           COUNT(DISTINCT it.id) transaction_count,
                           COUNT(lt.id) lot_rows,
                           COUNT(ia.id) accounting_rows,
                           MAX(lot_count.count_value) max_lots_per_transaction,
                           MAX(account_count.count_value) max_accounts_per_transaction
                    FROM scm_inv_service.inv_header ih
                    JOIN scm_inv_service.inv_transaction it
                      ON it.company_id=ih.company_id AND it.inv_header_id=ih.id AND it.status=1
                    LEFT JOIN scm_inv_service.lot_transaction lt
                      ON lt.company_id=it.company_id AND lt.inv_transaction_id=it.id
                    LEFT JOIN scm_inv_service.inv_accounting ia
                      ON ia.company_id=it.company_id AND ia.inv_transaction_id=it.id AND ia.status=1
                    LEFT JOIN LATERAL (
                        SELECT COUNT(*) count_value FROM scm_inv_service.lot_transaction x
                        WHERE x.company_id=it.company_id AND x.inv_transaction_id=it.id
                    ) lot_count ON TRUE
                    LEFT JOIN LATERAL (
                        SELECT COUNT(*) count_value FROM scm_inv_service.inv_accounting x
                        WHERE x.company_id=it.company_id AND x.inv_transaction_id=it.id AND x.status=1
                    ) account_count ON TRUE
                    WHERE ih.status=1 AND ih.transaction IN ('GI','ADJ-OUT')
                    GROUP BY ih.transaction, ih.trans_type
                    ORDER BY ih.transaction, ih.trans_type
                    """, Map.of());
            var lotShapes = jdbc.queryForList("""
                    SELECT ih.transaction, lt.status, COALESCE(lt.ref_type,'<NULL>') ref_type,
                           COUNT(*) row_count, COUNT(*) FILTER (WHERE lt.lot_id IS NULL) missing_lot_id,
                           COUNT(*) FILTER (WHERE lot.id IS NULL) missing_lot_master
                    FROM scm_inv_service.inv_header ih
                    JOIN scm_inv_service.inv_transaction it
                      ON it.company_id=ih.company_id AND it.inv_header_id=ih.id AND it.status=1
                    JOIN scm_inv_service.lot_transaction lt
                      ON lt.company_id=it.company_id AND lt.inv_transaction_id=it.id
                    LEFT JOIN scm_inv_service.lot_master lot
                      ON lot.company_id=lt.company_id AND lot.id=lt.lot_id
                    WHERE ih.status=1 AND ih.transaction IN ('GI','ADJ-OUT')
                    GROUP BY ih.transaction, lt.status, COALESCE(lt.ref_type,'<NULL>')
                    ORDER BY ih.transaction, lt.status, ref_type
                    """, Map.of());
            var accountingShapes = jdbc.queryForList("""
                    SELECT ih.transaction, ia.type, COALESCE(ia.ref_type,'<NULL>') ref_type,
                           COUNT(*) row_count, MIN(ia.amount) min_amount, MAX(ia.amount) max_amount
                    FROM scm_inv_service.inv_header ih
                    JOIN scm_inv_service.inv_transaction it
                      ON it.company_id=ih.company_id AND it.inv_header_id=ih.id AND it.status=1
                    JOIN scm_inv_service.inv_accounting ia
                      ON ia.company_id=it.company_id AND ia.inv_transaction_id=it.id AND ia.status=1
                    WHERE ih.status=1 AND ih.transaction IN ('GI','ADJ-OUT')
                    GROUP BY ih.transaction, ia.type, COALESCE(ia.ref_type,'<NULL>')
                    ORDER BY ih.transaction, ia.type, ref_type
                    """, Map.of());

            assertThat(headers).isNotEmpty();
            System.out.println("GOODS_ISSUE_BETA_HEADERS=" + headers);
            System.out.println("GOODS_ISSUE_BETA_TRANSACTION_SHAPES=" + transactionShapes);
            System.out.println("GOODS_ISSUE_BETA_LOT_SHAPES=" + lotShapes);
            System.out.println("GOODS_ISSUE_BETA_ACCOUNTING_SHAPES=" + accountingShapes);
        }
    }

    private Connection connection() throws Exception {
        Connection connection = DriverManager.getConnection(System.getenv("AUDIT_DB_URL"),
                System.getenv("AUDIT_DB_USER"), System.getenv("AUDIT_DB_PASSWORD"));
        connection.setReadOnly(true);
        return connection;
    }

    private NamedParameterJdbcTemplate jdbc(Connection connection) {
        return new NamedParameterJdbcTemplate(new SingleConnectionDataSource(connection, true));
    }

    private GoodsIssueReportRequest request(boolean includeReturns) {
        GoodsIssueReportRequest request = new GoodsIssueReportRequest();
        request.setTransactions(java.util.List.of("GI", "ADJ-OUT"));
        request.setIncludeReturns(includeReturns);
        return request;
    }
}
