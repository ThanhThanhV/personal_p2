package com.xdp.inv.report.goods_receipt;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.xdp.inv.report.goods_receipt.dto.GoodsReceiptReportRequest;
import com.xdp.inv.report.goods_receipt.repository.GoodsReceiptReportRepository;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterUtils;
import org.springframework.test.util.ReflectionTestUtils;

import java.sql.ResultSet;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class GoodsReceiptReportRepositoryTest {

    @SuppressWarnings("unchecked")
    @Test
    void reportUsesExactlyOneDatabaseStatement() {
        NamedParameterJdbcTemplate jdbc = mock(NamedParameterJdbcTemplate.class);
        when(jdbc.query(anyString(), any(MapSqlParameterSource.class), any(RowMapper.class)))
                .thenReturn(List.of());
        GoodsReceiptReportRepository repository = new GoodsReceiptReportRepository(jdbc, new ObjectMapper());
        ReflectionTestUtils.setField(repository, "dbSchema", "scm_inv_service");

        var result = repository.searchHeaders(100L, new GoodsReceiptReportRequest(), 0, 50, "{}");

        assertThat(result.rows()).isEmpty();
        assertThat(result.totalElements()).isZero();
        verify(jdbc, times(1)).query(anyString(), any(MapSqlParameterSource.class), any(RowMapper.class));
    }

    @SuppressWarnings("unchecked")
    @Test
    void transferV2UsesTargetLotsWithoutDuplicatingAccountingPairs() {
        NamedParameterJdbcTemplate jdbc = mock(NamedParameterJdbcTemplate.class);
        when(jdbc.query(anyString(), any(MapSqlParameterSource.class), any(RowMapper.class)))
                .thenReturn(List.of());
        GoodsReceiptReportRepository repository = new GoodsReceiptReportRepository(jdbc, new ObjectMapper());
        ReflectionTestUtils.setField(repository, "dbSchema", "scm_inv_service");

        repository.searchHeaders(100L, new GoodsReceiptReportRequest(), 0, 50, "{}");

        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        verify(jdbc).query(sql.capture(), any(MapSqlParameterSource.class), any(RowMapper.class));
        assertThat(sql.getValue())
                .contains("ih.transaction = 'TRANSFER'")
                .contains("target.inv_transaction_id")
                .contains("SELECT DISTINCT inv_transaction_id")
                .contains("JOIN account_transaction_ids line");
    }

    @SuppressWarnings("unchecked")
    @Test
    void preservesTotalElementsWhenRequestedPageHasNoHeaders() throws Exception {
        NamedParameterJdbcTemplate jdbc = mock(NamedParameterJdbcTemplate.class);
        ResultSet metadata = mock(ResultSet.class);
        when(metadata.getLong("total_elements")).thenReturn(51L);
        when(metadata.getLong("header_id")).thenReturn(0L);
        when(metadata.wasNull()).thenReturn(true);
        when(jdbc.query(anyString(), any(MapSqlParameterSource.class), any(RowMapper.class)))
                .thenAnswer(invocation -> {
                    RowMapper<Object> mapper = invocation.getArgument(2);
                    return List.of(mapper.mapRow(metadata, 0));
                });
        GoodsReceiptReportRepository repository = new GoodsReceiptReportRepository(jdbc, new ObjectMapper());
        ReflectionTestUtils.setField(repository, "dbSchema", "scm_inv_service");

        var result = repository.searchHeaders(100L, new GoodsReceiptReportRequest(), 99, 10, "{}");

        assertThat(result.rows()).isEmpty();
        assertThat(result.totalElements()).isEqualTo(51);
        verify(jdbc, times(1)).query(anyString(), any(MapSqlParameterSource.class), any(RowMapper.class));
    }

    @Test
    @SuppressWarnings({"rawtypes", "unchecked"})
    void candidateDimensionsReuseTenantAndDocumentScopeAndBindAllParameters() {
        NamedParameterJdbcTemplate jdbc = mock(NamedParameterJdbcTemplate.class);
        when(jdbc.query(anyString(), any(MapSqlParameterSource.class), any(RowMapper.class))).thenReturn(List.of());
        GoodsReceiptReportRepository repository = new GoodsReceiptReportRepository(jdbc, new ObjectMapper());
        ReflectionTestUtils.setField(repository, "dbSchema", "scm_inv_service");
        GoodsReceiptReportRequest request = new GoodsReceiptReportRequest();

        assertThat(repository.findDimensions(100L, request)).isEmpty();

        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<MapSqlParameterSource> parameters = ArgumentCaptor.forClass(MapSqlParameterSource.class);
        verify(jdbc).query(sql.capture(), parameters.capture(), any(RowMapper.class));
        NamedParameterUtils.buildValueArray(NamedParameterUtils.parseSqlStatement(sql.getValue()), parameters.getValue(), null);
        assertThat(sql.getValue()).contains("ih.company_id = :companyId", "ih.document_date >=", "ih.document_date <=",
                        "target.ref_type = 'target'", "candidate.ref_type = 'source'", "filter_lines")
                .doesNotContain("scm_inv_service.item ", "scm_inv_service.site ", "scm_inv_service.warehouse ",
                        "scm_inv_service.warehouse_location ", "scm_inv_service.category ", "LIMIT :limit", "matching_headers AS");
    }
}
