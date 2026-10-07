package com.xdp.inv.report;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.xdp.inv.report.goods_issue.dto.GoodsIssueReportRequest;
import com.xdp.inv.report.goods_issue.repository.GoodsIssueReportRepository;
import com.xdp.inv.report.goods_receipt.dto.GoodsReceiptReportRequest;
import com.xdp.inv.report.goods_receipt.repository.GoodsReceiptReportRepository;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.test.util.ReflectionTestUtils;

import java.sql.ResultSet;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Checks JDBC mapping, regrouping by header and the additive JSON response contract. */
class ReportReferenceMappingTest {
    private final ObjectMapper json = new ObjectMapper();

    @Test
    void receiptPreservesMultipleAuditReferencesProductionSnapshotsAndNullLegacyFields() throws Exception {
        var jdbc = jdbc("GR", "source_transaction");
        var repo = new GoodsReceiptReportRepository(jdbc, json);
        ReflectionTestUtils.setField(repo, "dbSchema", "scm_inv_service_h2");
        var headers = repo.searchHeaders(100L, new GoodsReceiptReportRequest(), 0, 10).rows();
        assertThat(headers).hasSize(3);
        assertThat(headers.getFirst().adjustmentType()).isEqualTo("AUDIT");
        var audits = headers.getFirst().details();
        assertThat(audits).extracting(d -> d.refHeaderCode()).containsExactly("AUD-A", "AUD-B");
        assertThat(audits).extracting(d -> d.refId()).containsExactly(101L, 102L);
        assertThat(audits).allSatisfy(d -> {
            assertThat(d.refType()).isEqualTo("AUDIT");
            assertThat(d.refCode()).isNull();
            assertThat(d.prdOrdId()).isNull();
        });
        var production = json.valueToTree(headers.get(1)).path("details").get(0);
        assertThat(production.path("prdOrdId").asLong()).isEqualTo(501L);
        assertThat(production.path("prdOrdCode").asText()).isEqualTo("PRD-SNAPSHOT");
        assertThat(production.path("refHeaderCode").asText()).isEqualTo("REQ-1");
        assertThat(production.path("refId").asLong()).isEqualTo(201L);
        assertThat(headers.get(2).details().getFirst().prdOrdId()).isNull();
        assertThat(headers.get(2).details().getFirst().refId()).isNull();
    }

    @Test
    void issuePreservesMultipleAuditReferencesProductionSnapshotsAndNullLegacyFields() throws Exception {
        var jdbc = jdbc("GI", "it");
        var repo = new GoodsIssueReportRepository(jdbc, json);
        ReflectionTestUtils.setField(repo, "dbSchema", "scm_inv_service_h2");
        var headers = repo.searchHeaders(100L, new GoodsIssueReportRequest(), 0, 10).rows();
        assertThat(headers).hasSize(3);
        assertThat(headers.getFirst().adjustmentType()).isEqualTo("AUDIT");
        var audits = headers.getFirst().transactions();
        assertThat(audits).extracting(d -> d.refHeaderCode()).containsExactly("AUD-A", "AUD-B");
        assertThat(audits).extracting(d -> d.refId()).containsExactly(101L, 102L);
        assertThat(audits).allSatisfy(d -> {
            assertThat(d.refType()).isEqualTo("AUDIT");
            assertThat(d.refCode()).isNull();
            assertThat(d.prdOrdId()).isNull();
        });
        var production = json.valueToTree(headers.get(1)).path("transactions").get(0);
        assertThat(production.path("prdOrdId").asLong()).isEqualTo(501L);
        assertThat(production.path("prdOrdCode").asText()).isEqualTo("PRD-SNAPSHOT");
        assertThat(production.path("refHeaderCode").asText()).isEqualTo("REQ-1");
        assertThat(production.path("refId").asLong()).isEqualTo(201L);
        assertThat(headers.get(2).transactions().getFirst().prdOrdId()).isNull();
        assertThat(headers.get(2).transactions().getFirst().refId()).isNull();
    }

    @SuppressWarnings("unchecked")
    private NamedParameterJdbcTemplate jdbc(String transaction, String source) throws Exception {
        var jdbc = mock(NamedParameterJdbcTemplate.class);
        List<ResultSet> fixtures = List.of(
                row(1, 11, "AUDIT", "AUD-A", 101L, null, transaction),
                row(1, 12, "AUDIT", "AUD-B", 102L, null, transaction),
                row(2, 21, null, "REQ-1", 201L, 501L, transaction),
                row(3, 31, "AUDIT", "OLD-AUD", null, null, transaction));
        when(jdbc.query(anyString(), any(MapSqlParameterSource.class), any(RowMapper.class)))
                .thenAnswer(invocation -> {
                    String sql = invocation.getArgument(0);
                    assertThat(sql).contains(source + ".prd_ord_id", source + ".prd_ord_code",
                            source + ".ref_header_code", source + ".ref_id", "line_ref_type", "line_ref_code")
                            .doesNotContain("production_order_id", "production_order_code");
                    MapSqlParameterSource parameters = invocation.getArgument(1);
                    assertThat(parameters.getValue("companyId")).isEqualTo(100L);
                    RowMapper<Object> mapper = invocation.getArgument(2);
                    var result = new ArrayList<Object>();
                    for (int i = 0; i < fixtures.size(); i++) result.add(mapper.mapRow(fixtures.get(i), i));
                    return result;
                });
        return jdbc;
    }

    private ResultSet row(long header, long transactionId, String adjustment, String ref,
                          Long refId, Long productionId, String transaction) throws Exception {
        var rs = mock(ResultSet.class);
        var longs = new java.util.HashMap<String, Long>(Map.of("header_id", header,
                "movement_id", transactionId, "inv_transaction_id", transactionId, "total_elements", 3L));
        longs.put("ref_id", refId);
        longs.put("prd_ord_id", productionId);
        var wasNull = new AtomicBoolean();
        when(rs.getLong(anyString())).thenAnswer(invocation -> {
            Long value = longs.get(invocation.getArgument(0));
            wasNull.set(value == null);
            return value == null ? 0L : value;
        });
        when(rs.wasNull()).thenAnswer(invocation -> wasNull.get());
        when(rs.getString("transaction")).thenReturn(adjustment == null ? transaction :
                "GR".equals(transaction) ? "ADJ-IN" : "ADJ-OUT");
        when(rs.getString("adjustment_type")).thenReturn(adjustment);
        when(rs.getString("accounting_status")).thenReturn("MISSING");
        when(rs.getString("line_ref_type")).thenReturn(adjustment == null ? "WMS" : "AUDIT");
        when(rs.getString("ref_header_code")).thenReturn(ref);
        when(rs.getString("prd_ord_code")).thenReturn(productionId == null ? null : "PRD-SNAPSHOT");
        return rs;
    }
}
