package com.xdp.inv.repository.custom;

import com.xdp.inv.dto.request.AuditAdjustmentOptionsRequest;
import com.xdp.inv.dto.response.AuditAdjustmentHeaderOption;
import com.xdp.inv.dto.response.AuditAdjustmentTransactionOption;
import com.xdp.lib.dto.RequestContext;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.sql.Array;
import java.sql.ResultSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AuditAdjustmentOptionsCustomRepoQueryTest {

    @Test
    @SuppressWarnings("unchecked")
    void rawHeaderAndDetailMappersUseLedgerColumnsAndApplyResolvedIdsBeforeCountAndPage() throws Exception {
        NamedParameterJdbcTemplate jdbc = mock(NamedParameterJdbcTemplate.class);
        AuditAdjustmentOptionsCustomRepo repository = new AuditAdjustmentOptionsCustomRepo(jdbc);
        ReflectionTestUtils.setField(repository, "dbSchema", "scm_inv_service");
        AuditAdjustmentOptionsRequest request = request();
        ResultSet row = mock(ResultSet.class);
        Map<String, String> text = Map.of("audit_code", "AUDIT-10", "audit_name", "Kiểm kê",
                "period", "2026-11", "lot_code", "LOT-10", "unit", "EA");
        when(row.getString(anyString())).thenAnswer(call -> {
            String column = call.getArgument(0);
            assertThat(text).containsKey(column);
            return text.get(column);
        });
        when(row.getLong(anyString())).thenReturn(10L);
        when(row.getObject(eq("audit_location_id"), eq(Long.class))).thenReturn(3L);
        when(row.getObject(eq("location_id"), eq(Long.class))).thenReturn(3L);
        when(row.getInt("eligible_detail_count")).thenReturn(7);
        when(row.getBigDecimal(anyString())).thenReturn(new BigDecimal("1.123456"));
        Array documents = mock(Array.class);
        when(documents.getArray()).thenReturn(new String[]{"ADJ-OLD"});
        when(row.getArray("used_document_codes")).thenReturn(documents);
        AtomicInteger queries = new AtomicInteger();
        when(jdbc.queryForObject(anyString(), any(MapSqlParameterSource.class), eq(Long.class))).thenAnswer(call -> {
            assertQuery(call.getArgument(0), call.getArgument(1));
            queries.incrementAndGet();
            return 2L;
        });
        when(jdbc.query(anyString(), any(MapSqlParameterSource.class), any(RowMapper.class))).thenAnswer(call -> {
            String sql = call.getArgument(0);
            assertQuery(sql, call.getArgument(1));
            RowMapper<Object> mapper = call.getArgument(2);
            queries.incrementAndGet();
            return List.of(mapper.mapRow(row, 0));
        });

        Page<AuditAdjustmentHeaderOption> headers = repository.findHeaders(RequestContext.of(137L, "tester"),
                request, PageRequest.of(0, 1), Map.of(99L, new BigDecimal("0.004000")));
        List<AuditAdjustmentTransactionOption> details = repository.findDetails(RequestContext.of(137L, "tester"),
                request, Map.of(99L, new BigDecimal("0.004000")));

        assertThat(headers.getTotalElements()).isEqualTo(2);
        assertThat(headers.getContent().getFirst().locationCode()).isNull();
        assertThat(headers.getContent().getFirst().eligibleDetailCount()).isEqualTo(7);
        assertThat(details).singleElement().satisfies(detail -> {
            assertThat(detail.itemCode()).isNull();
            assertThat(detail.locationCode()).isNull();
            assertThat(detail.remainingQuantity()).isEqualByComparingTo("1.123456");
            assertThat(detail.usedDocumentCodes()).containsExactly("ADJ-OLD");
            assertThat(detail.refCode()).isNull();
        });
        assertThat(queries.get()).isEqualTo(3);
        verify(documents).free();
    }

    private AuditAdjustmentOptionsRequest request() {
        AuditAdjustmentOptionsRequest request = new AuditAdjustmentOptionsRequest();
        request.setDirection("ADJ-OUT");
        request.setAuditCodes(Set.of("AUDIT-10"));
        request.setSiteIds(Set.of(1L));
        request.setWarehouseIds(Set.of(2L));
        request.setLocationIds(Set.of(3L));
        request.setItemIds(Set.of(-1L));
        return request;
    }

    private void assertQuery(String sql, MapSqlParameterSource parameters) {
        assertThat(sql).contains("a.company_id = :companyId", "a.status = 1", "l.item_id = d.item_id",
                        "l.site_id IN (:siteIds)", "l.warehouse_id IN (:warehouseIds)", "l.location_id IN (:locationIds)",
                        "d.item_id IN (:itemIds)", "remaining_quantity > 0", "h.status IN (1, 2, 5, 6)",
                        "NUMERIC(38,6)")
                .doesNotContain("scm_inv_service.item ", "scm_inv_service.site ", "scm_inv_service.warehouse ",
                        "scm_inv_service.warehouse_location", "AS item_code", "AS item_name", "AS site_code", "AS location_name");
        assertThat(parameters.getValue("companyId")).isEqualTo(137L);
        assertThat(parameters.getValue("itemIds")).isEqualTo(Set.of(-1L));
        assertThat(parameters.getValue("usageQty0")).isEqualTo(new BigDecimal("0.004000"));
    }
}
