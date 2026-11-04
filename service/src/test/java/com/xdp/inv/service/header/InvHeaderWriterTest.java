package com.xdp.inv.service.header;

import com.xdp.inv.model.InvHeader;
import com.xdp.inv.repository.custom.InvHeaderCustomRepo;
import com.xdp.inv.service.stock.HistoricalStockValidator;
import com.xdp.inv.service.stock.InventoryDocumentValidator;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.InOrder;
import org.springframework.jdbc.datasource.ConnectionHolder;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import javax.sql.DataSource;
import java.math.BigDecimal;
import java.sql.*;
import java.time.Instant;
import java.util.*;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Kiểm tra SQL/bind/batch của writer thật, không chỉ đếm lời gọi repo.save. */
class InvHeaderWriterTest {
    final DataSource dataSource = mock(DataSource.class);
    final Connection connection = mock(Connection.class);
    final EntityManager entityManager = mock(EntityManager.class);
    final HistoricalStockValidator historicalStock = mock(HistoricalStockValidator.class);
    final InventoryDocumentValidator inventoryDocuments = mock(InventoryDocumentValidator.class);
    final InvHeaderWriter writer = new InvHeaderWriter(dataSource, entityManager, historicalStock, inventoryDocuments);
    final RequestContext context = RequestContext.of(137L, "approver");
    final List<StatementLog> statements = new ArrayList<>();
    int affected = 1;

    @BeforeEach void setup() throws Exception {
        context.setRequestTime(Instant.parse("2026-10-22T08:00:00Z"));
        ReflectionTestUtils.setField(writer, "schema", "inv_header_test");
        TransactionSynchronizationManager.bindResource(dataSource, new ConnectionHolder(connection));
        when(connection.prepareStatement(anyString())).thenAnswer(call -> {
            StatementLog log = new StatementLog(call.getArgument(0));
            statements.add(log);
            return log.statement;
        });
    }

    @AfterEach void cleanup() {
        TransactionSynchronizationManager.unbindResourceIfPossible(dataSource);
        RequestContext.clear();
    }

    @Test void insertGiuDuCotVaAuditKhongPhuThuocThreadLocal() {
        RequestContext.clear();
        InvHeader header = header();
        header.setBillId("POS-123"); header.setCoaId(11L); header.setSobId(12L);
        header.setProductionOrderId(13L); header.setProductionOrderCode("MO-13");
        header.setInvoiceNo("INV-123"); header.setSyncStatus("READY");
        writer.insert(context, header);

        assertThat(statements).hasSize(1);
        Map<String, Object> row = statements.getFirst().inserted();
        assertThat(row).containsEntry("id", 10L).containsEntry("company_id", 137L)
                .containsEntry("status", 1).containsEntry("total_amount", new BigDecimal("123.45"))
                .containsEntry("bill_id", "POS-123").containsEntry("invoice_no", "INV-123")
                .containsEntry("coa_id", 11L).containsEntry("sob_id", 12L)
                .containsEntry("production_order_id", 13L).containsEntry("production_order_code", "MO-13")
                .containsEntry("sync_status", "READY").containsEntry("request_source_type", "DIRECT")
                .containsEntry("update_by", "approver").containsEntry("version", 0L)
                .containsEntry("modified_date", Timestamp.from(context.getRequestTime()));
        assertThat(header.getVersion()).isZero();
        assertThat(RequestContext.current().getRequester()).isNull();
    }

    @Test void updateDetachTruocSqlVaKiemTraTenantVersionTrongCungMotUpdate() throws Exception {
        InvHeader header = header();
        when(entityManager.contains(header)).thenReturn(true);
        writer.snapshot(header);
        header.setStatus(3);
        writer.update(context, header);

        var order = inOrder(entityManager, connection);
        order.verify(entityManager).detach(header);
        order.verify(connection).prepareStatement(anyString());
        assertThat(statements).hasSize(1);
        StatementLog sql = statements.getFirst();
        assertThat(sql.sql).contains("version=COALESCE(version,0)+1", "WHERE company_id=? AND id=? AND COALESCE(version,0)=?");
        assertThat(sql.last(3)).containsExactly(137L, 10L, 2L);
        assertThat(header.getVersion()).isEqualTo(3L);
        verify(entityManager, never()).merge(any());
        verify(entityManager, never()).persist(any());
    }

    @Test void postingGomStatusTongTienVaPostedTrongMotUpdate() {
        InvHeaderDTO dto = InvHeaderWriter.toDTO(header(), false);
        dto.setData(Map.of("wmsGiExecutionState", "POSTED", "snapshotMarker", "preserved"));
        writer.post(context, dto);

        assertThat(statements).hasSize(1);
        StatementLog sql = statements.getFirst();
        assertThat(sql.sql).startsWith("UPDATE inv_header_test.inv_header SET status=?,data=?,total_amount=?")
                .doesNotContain("bill_id", "coa_id", "sob_id", "create_date", "invoice_no");
        assertThat(sql.parameters.get(2).toString()).contains("POSTED", "snapshotMarker");
        assertThat(sql.last(3)).containsExactly(137L, 10L, 2L);
        assertThat(dto.getVersion()).isEqualTo(3L);
    }

    @ParameterizedTest @ValueSource(booleans = {false, true})
    void auditFallbackCoTimestampVaGiuAuditNguoiKhacNgoaiThread(boolean staleThread) {
        RequestContext.clear();
        if (staleThread) RequestContext.current().setRequester("old-thread-user");
        context.setRequestTime(null);
        writer.insert(context, header());
        assertThat(statements.getFirst().inserted().get("modified_date")).isInstanceOf(Timestamp.class);
        assertThat(statements.getFirst().inserted()).containsEntry("update_by", "approver");
        assertThat(RequestContext.current().getRequester()).isEqualTo(staleThread ? "old-thread-user" : null);
    }

    @Test void batch502HeaderChiExecuteHaiChunkVaKhongGhiLaiHeader() {
        List<InvHeaderDTO> headers = IntStream.rangeClosed(1, 502).mapToObj(id -> {
            InvHeaderDTO dto = InvHeaderWriter.toDTO(header(), true);
            dto.setId((long) id);
            return dto;
        }).toList();
        writer.saveAll(context, headers);
        assertThat(statements).hasSize(1);
        assertThat(statements.getFirst().chunkSizes).containsExactly(500, 2);
        assertThat(statements.getFirst().batches).hasSize(502);
        assertThat(headers).allSatisfy(header -> {
            assertThat(header.isNew()).isFalse();
            assertThat(header.getVersion()).isZero();
        });
    }

    @Test void trungHeaderIdBiChanTruocSql() {
        InvHeaderDTO dto = InvHeaderWriter.toDTO(header(), true);
        assertThatThrownBy(() -> writer.saveAll(context, List.of(dto, dto))).isInstanceOf(BusinessException.class);
        assertThat(statements).isEmpty();
    }

    @Test void batchKhongCoTruongCapNhatBiChanTruocSql() {
        assertThatThrownBy(() -> writer.patchAll(connection, context,
                List.of(new InvHeaderWriter.Patch(10L, 2L, Map.of()))))
                .isInstanceOf(BusinessException.class);
        assertThat(statements).isEmpty();
    }

    @Test void batchSuaDtoKhongXoaCotNguonVaKeToanKhongThuocProjection() {
        InvHeaderDTO dto = InvHeaderWriter.toDTO(header(), false);
        dto.setBillId(null);
        dto.setRequestSourceType(null);
        writer.saveAll(context, List.of(dto));

        assertThat(statements).hasSize(1);
        assertThat(statements.getFirst().sql).doesNotContain("bill_id", "coa_id", "sob_id",
                "request_source_type", "production_order_id", "sync_status", "create_by", "create_date");
        assertThat(statements.getFirst().batches).hasSize(1);
        assertThat(statements.getFirst().last(3)).containsExactly(137L, 10L, 2L);
    }

    @Test void tongTienDocBatchTraZeroChoPhieuKhongConDongVaKhongUpdateHeader() throws Exception {
        java.sql.Array ids = mock(java.sql.Array.class);
        ResultSet rows = mock(ResultSet.class);
        when(connection.createArrayOf(eq("bigint"), any())).thenReturn(ids);
        when(rows.next()).thenReturn(true, false);
        when(rows.getLong(1)).thenReturn(10L);
        when(rows.getBigDecimal(2)).thenReturn(new BigDecimal("123.45"));
        doAnswer(call -> {
            PreparedStatement query = mock(PreparedStatement.class);
            when(query.executeQuery()).thenReturn(rows);
            return query;
        }).when(connection).prepareStatement(startsWith("SELECT inv_header_id"));

        assertThat(writer.totals(connection, context, Set.of(10L, 11L)))
                .containsEntry(10L, new BigDecimal("123.45")).containsEntry(11L, BigDecimal.ZERO);
        assertThat(statements).isEmpty();
        verify(ids).free();
    }

    @Test void saiTenantBiChanTruocSql() {
        InvHeader header = header(); header.setCompanyId(999L);
        assertThatThrownBy(() -> writer.update(context, header)).isInstanceOf(BusinessException.class);
        assertThat(statements).isEmpty();
    }

    @ParameterizedTest @ValueSource(booleans = {false, true})
    void repoLuuCaHeaderVaTongTienTrongCungBatchKhongUpdateTongRieng(boolean insert) throws Exception {
        InvHeaderDTO first = InvHeaderWriter.toDTO(header(), insert);
        InvHeaderDTO empty = InvHeaderWriter.toDTO(header(), insert);
        empty.setId(11L);
        ResultSet rows = mock(ResultSet.class);
        when(rows.next()).thenReturn(true, false);
        when(rows.getLong(1)).thenReturn(10L);
        when(rows.getBigDecimal(2)).thenReturn(new BigDecimal("789.12"));
        when(connection.createArrayOf(eq("bigint"), any())).thenReturn(mock(java.sql.Array.class));
        doAnswer(call -> {
            PreparedStatement query = mock(PreparedStatement.class);
            when(query.executeQuery()).thenReturn(rows);
            return query;
        }).when(connection).prepareStatement(startsWith("SELECT inv_header_id"));

        new InvHeaderCustomRepo(writer).processSaveAllWithTotals(connection, context, List.of(first, empty));

        assertThat(first.getTotalAmount()).isEqualByComparingTo("789.12");
        assertThat(empty.getTotalAmount()).isZero();
        assertThat(statements).singleElement().satisfies(log -> {
            assertThat(log.sql).startsWith(insert ? "INSERT INTO" : "UPDATE").contains("total_amount");
            assertThat(log.batches).hasSize(2);
            assertThat(log.batches.getFirst()).containsValue(new BigDecimal("789.12"));
            assertThat(log.chunkSizes).containsExactly(2);
        });
        verify(connection).prepareStatement(startsWith("SELECT inv_header_id"));
    }

    @Test void loiDocTongTienKhongGhiHeaderDoDang() throws Exception {
        doThrow(new SQLException("total read failed")).when(connection)
                .prepareStatement(startsWith("SELECT inv_header_id"));
        assertThatThrownBy(() -> new InvHeaderCustomRepo(writer).processSaveWithTotals(
                connection, context, InvHeaderWriter.toDTO(header(), true)))
                .isInstanceOf(BusinessException.class).hasCauseInstanceOf(SQLException.class);
        assertThat(statements).isEmpty();
    }

    @Test void thieuRequesterBiChanTruocSql() {
        context.setRequester(" ");
        assertThatThrownBy(() -> writer.insert(context, header())).isInstanceOf(BusinessException.class);
        assertThat(statements).isEmpty();
    }

    @Test void versionConflictKhongTangVersionSnapshot() {
        affected = 0;
        InvHeaderDTO dto = InvHeaderWriter.toDTO(header(), false);
        assertThatThrownBy(() -> writer.post(context, dto)).isInstanceOf(BusinessException.class);
        assertThat(dto.getVersion()).isEqualTo(2L);
        assertThat(statements).hasSize(1);
    }

    @Test void legacyVersionNullSuDungGuardZero() {
        InvHeader header = header(); header.setVersion(null);
        writer.update(context, header);
        assertThat(statements.getFirst().last(3)).containsExactly(137L, 10L, 0L);
        assertThat(header.getVersion()).isEqualTo(1L);
    }

    @Test void writerLoiBuocTransactionRollbackKhongCommit() throws Exception {
        TransactionSynchronizationManager.unbindResource(dataSource);
        when(dataSource.getConnection()).thenReturn(connection);
        when(connection.getAutoCommit()).thenReturn(true);
        affected = 0;
        TransactionTemplate transaction = new TransactionTemplate(new DataSourceTransactionManager(dataSource));
        assertThatThrownBy(() -> transaction.execute(status -> {
            writer.post(context, InvHeaderWriter.toDTO(header(), false));
            return null;
        })).isInstanceOf(BusinessException.class);
        verify(connection).rollback();
        verify(connection, never()).commit();
    }

    @Test void huyPosGhiPhieuDaoVaNguonMoiHeaderMotLan() throws Exception {
        InvHeaderDTO cancel = InvHeaderWriter.toDTO(header(), true);
        cancel.setRefCode("GI-POS-ORIGINAL");
        ResultSet source = mock(ResultSet.class);
        when(source.next()).thenReturn(true, false);
        when(source.getLong(1)).thenReturn(99L);
        when(source.getObject(2, Long.class)).thenReturn(4L);
        when(connection.createArrayOf(eq("varchar"), any())).thenReturn(mock(java.sql.Array.class));
        // Kết quả SELECT nguồn của completeCancellation.
        doAnswer(call -> {
            PreparedStatement query = mock(PreparedStatement.class);
            when(query.executeQuery()).thenReturn(source);
            return query;
        }).when(connection).prepareStatement(startsWith("SELECT id,version"));
        writer.completeCancellation(connection, context, List.of(cancel));
        assertThat(statements).hasSize(2);
        assertThat(statements.get(0).batches).hasSize(1);
        assertThat(statements.get(0).inserted()).containsEntry("status", 1);
        assertThat(statements.get(1).sql).contains("SET canceled=?,status=?,");
        assertThat(statements.get(1).batches.getFirst()).containsEntry(1, true).containsEntry(2, 4);
        assertThat(statements.get(1).last(3)).containsExactly(137L, 99L, 4L);
    }

    @Test
    void draftHistoryFailureStopsHeaderSqlAndRollsBackTheCommand() throws Exception {
        TransactionSynchronizationManager.unbindResource(dataSource);
        when(dataSource.getConnection()).thenReturn(connection);
        when(connection.getAutoCommit()).thenReturn(true);
        InvHeader header = header();
        header.setTransaction("GI");
        header.setTransType("GI-OTHER");
        header.setStatus(ApplicationConstants.STATUS_NEW);
        BusinessException failure = new BusinessException(
                ApplicationConstants.ValidationCode.inv_header_historical_stock_insufficient);
        doThrow(failure).when(historicalStock).validate(eq(connection), eq(context), anyList());
        TransactionTemplate transaction = new TransactionTemplate(new DataSourceTransactionManager(dataSource));
        assertThatThrownBy(() -> transaction.execute(status -> writer.insert(context, header))).isSameAs(failure);
        assertThat(statements).isEmpty();
        verify(connection).rollback();
        verify(connection, never()).commit();
    }

    @ParameterizedTest
    @ValueSource(strings = {"GR", "GI", "ADJ-IN", "ADJ-OUT", "TRANSFER"})
    void configurationOrDuplicateFailureRollsBackBeforeWritingTheHeader(String transactionType) throws Exception {
        TransactionSynchronizationManager.unbindResource(dataSource);
        when(dataSource.getConnection()).thenReturn(connection);
        when(connection.getAutoCommit()).thenReturn(true);
        InvHeader header = header();
        header.setTransaction(transactionType);
        header.setStatus(ApplicationConstants.STATUS_NEW);
        BusinessException failure = new BusinessException(ApplicationConstants.ValidationCode.item_site_config_changed);
        doThrow(failure).when(inventoryDocuments).validate(eq(context), anyList());
        TransactionTemplate transaction = new TransactionTemplate(new DataSourceTransactionManager(dataSource));
        assertThatThrownBy(() -> transaction.execute(status -> writer.insert(context, header))).isSameAs(failure);
        assertThat(statements).isEmpty();
        verify(connection).rollback();
        verify(connection, never()).commit();
        verifyNoInteractions(historicalStock);
    }

    @Test
    void importChecks502HeadersOnceBeforeAnyBatchWrite() throws Exception {
        List<InvHeaderDTO> headers = IntStream.rangeClosed(1, 502).mapToObj(id -> {
            InvHeaderDTO dto = InvHeaderWriter.toDTO(header(), true);
            dto.setId((long) id);
            dto.setTransaction("GI");
            dto.setTransType("GI-OTHER");
            dto.setStatus(ApplicationConstants.STATUS_NEW);
            return dto;
        }).toList();
        writer.saveAll(context, headers);
        InOrder order = inOrder(inventoryDocuments, historicalStock, connection);
        order.verify(inventoryDocuments).validate(eq(context),
                argThat((List<InventoryDocumentValidator.Document> documents) ->
                        documents.size() == 502 && documents.getFirst().checkStock()));
        order.verify(historicalStock).validate(eq(connection), eq(context), argThat(documents ->
                documents.size() == 502 && documents.getFirst().transDate().equals(context.getRequestTime())));
        order.verify(connection).prepareStatement(anyString());
        verifyNoMoreInteractions(historicalStock);
        verifyNoMoreInteractions(inventoryDocuments);
        assertThat(statements.getFirst().chunkSizes).containsExactly(500, 2);
    }

    @Test
    void approvalHistoryFailureStopsFinalHeaderPosting() {
        InvHeader header = header();
        header.setTransaction("GI");
        InvHeaderDTO dto = InvHeaderWriter.toDTO(header, false);
        BusinessException failure = new BusinessException(
                ApplicationConstants.ValidationCode.inv_header_historical_stock_insufficient);
        doThrow(failure).when(historicalStock).validate(eq(context), any(HistoricalStockValidator.Document.class));
        assertThatThrownBy(() -> writer.post(context, dto)).isSameAs(failure);
        assertThat(statements).isEmpty();
    }

    @Test
    void cancellationKeepsItsOwnPlannerAndIsNotValidatedAsANewIssue() {
        InvHeader header = header();
        header.setTransaction("GI");
        header.setRefType(ApplicationConstants.RefType.DOCUMENT_CANCEL.getValue());
        writer.post(context, InvHeaderWriter.toDTO(header, false));
        verifyNoInteractions(historicalStock);
        assertThat(statements).hasSize(1);
    }

    private InvHeader header() {
        return InvHeader.builder().id(10L).companyId(137L).version(2L).status(1).code("GR-INT-TEST")
                .transCode("IN001").transType("GR-INT").transaction("GR").type("INV-08")
                .transDate(context.getRequestTime()).documentDate(context.getRequestTime()).currency("VND")
                .totalAmount(new BigDecimal("123.45")).data(Map.of("source", "kept")).build();
    }

    class StatementLog {
        final String sql;
        final Map<Integer, Object> parameters = new TreeMap<>();
        final List<Map<Integer, Object>> batches = new ArrayList<>();
        final List<Integer> chunkSizes = new ArrayList<>();
        int pending;
        final PreparedStatement statement;
        StatementLog(String sql) throws Exception {
            this.sql = sql;
            statement = mock(PreparedStatement.class);
            doAnswer(call -> { parameters.put(call.getArgument(0), call.getArgument(1)); return null; })
                    .when(statement).setObject(anyInt(), any());
            doAnswer(call -> { parameters.put(call.getArgument(0), call.getArgument(1)); return null; })
                    .when(statement).setObject(anyInt(), any(), anyInt());
            when(statement.executeUpdate()).thenAnswer(call -> affected);
            doAnswer(call -> { batches.add(new TreeMap<>(parameters)); pending++; return null; }).when(statement).addBatch();
            when(statement.executeBatch()).thenAnswer(call -> {
                chunkSizes.add(pending);
                int[] counts = new int[pending]; Arrays.fill(counts, affected); pending = 0;
                return counts;
            });
        }
        List<Object> last(int count) { return new ArrayList<>(parameters.values()).subList(parameters.size() - count, parameters.size()); }
        Map<String, Object> inserted() {
            String[] columns = sql.substring(sql.indexOf('(') + 1, sql.indexOf(')')).split(",");
            Map<String, Object> row = new LinkedHashMap<>();
            for (int index = 0; index < columns.length; index++) row.put(columns[index], parameters.get(index + 1));
            return row;
        }
    }
}
