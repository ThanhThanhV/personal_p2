package com.xdp.inv.repository.custom;

import com.xdp.inv.service.header.InvHeaderWriter;
import com.xdp.inv.service.stock.HistoricalStockValidator;
import com.xdp.inv.service.stock.InventoryDocumentValidator;
import com.xdp.inv.model.InvHeader;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ValidationCode;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

class JdbcPersistenceErrorTest {
    private final javax.sql.DataSource headerDataSource = mock(javax.sql.DataSource.class);

    @org.junit.jupiter.api.AfterEach void cleanup() {
        org.springframework.transaction.support.TransactionSynchronizationManager.unbindResourceIfPossible(headerDataSource);
    }

    @ParameterizedTest
    @ValueSource(strings = {"save", "delete", "deleteOther", "header", "headers", "headerFields"})
    void loiSqlTraMaSoVaMessageKeyGiuNguyenCauseKhongLoSql(String operation) throws Exception {
        Connection connection = mock(Connection.class);
        SQLException original = new SQLException("SQL constraint details", "23505");
        when(connection.prepareStatement(anyString())).thenThrow(original);
        RequestContext context = RequestContext.of(137L, "test");
        XDPBaseSqlProvider sql = mock(XDPBaseSqlProvider.class);
        when(sql.getBatchSize()).thenReturn(100);
        when(sql.getInsertSql()).thenReturn(new StringBuilder("INSERT test"));
        when(sql.getUpdateSql()).thenReturn(new StringBuilder("UPDATE test"));
        when(sql.getDeleteSql()).thenReturn(new StringBuilder("DELETE test"));
        when(sql.getDeleteOtherSql()).thenReturn(new StringBuilder("DELETE test"));
        InvHeaderWriter writer = new InvHeaderWriter(headerDataSource,
                mock(EntityManager.class), mock(HistoricalStockValidator.class),
                mock(InventoryDocumentValidator.class));
        org.springframework.transaction.support.TransactionSynchronizationManager.bindResource(
                headerDataSource, new org.springframework.jdbc.datasource.ConnectionHolder(connection));
        InvHeaderCustomRepo headerRepo = new InvHeaderCustomRepo(writer);
        Runnable action = switch (operation) {
            case "save" -> () -> XDPBaseBatchSaver.processSaveAll(connection, context, List.of(1L), "test", sql,
                    (ps, ctx, row) -> {}, (ps, ctx, row) -> {}, row -> true, null);
            case "delete" -> () -> XDPBaseBatchSaver.processDeleteAll(connection, context, Set.of(1L), "test", sql,
                    (ps, ctx, row) -> {});
            case "deleteOther" -> () -> XDPBaseBatchSaver.processDeleteAllOther(connection, context, Set.of(1L), "test", sql,
                    (ps, ctx, row) -> {}, true);
            case "header" -> () -> headerRepo.processSave(connection, context, InvHeaderDTO.builder().id(1L).build());
            case "headers" -> () -> headerRepo.processSaveAll(connection, context, List.of(InvHeaderDTO.builder().id(1L).build()));
            case "headerFields" -> () -> headerRepo.updateFields(connection, context, InvHeader.builder().id(1L).build(),
                    Map.of("status", 1));
            default -> throw new IllegalArgumentException(operation);
        };
        org.springframework.test.util.ReflectionTestUtils.setField(writer, "schema", "scm_inv_jdbc_test");
        assertThatThrownBy(action::run).isInstanceOfSatisfying(BusinessException.class, failure -> {
            assertThat(failure.getCode()).isEqualTo(ValidationCode.inv_header_validate_persistence_failed.getCode());
            assertThat(failure.getMessage()).isEqualTo(ValidationCode.inv_header_validate_persistence_failed.getMsg());
            assertThat(failure.getCause()).isSameAs(original);
            assertThat(failure.getArgs()).isNullOrEmpty();
        });
    }

    @Test
    void batchRongTraMaSoVaGiuThamSoValidation() {
        assertThatThrownBy(() -> XDPBaseBatchSaver.processSaveAll(null, RequestContext.of(137L, "test"), List.of(),
                "InvTransaction", null, null, null, null, null))
                .isInstanceOfSatisfying(BusinessException.class, failure -> {
                    assertThat(failure.getCode()).isEqualTo(ValidationCode.not_found_data_save_with.getCode());
                    assertThat(failure.getArgs()).containsExactly("InvTransaction");
                });
    }

    @Test
    void loiKetNoiVaLuuDuLieuCoMaSoVaDuBaNgonNgu() throws Exception {
        for (String resource : List.of("language/message.properties", "language/message_vi.properties",
                "language/message_lo.properties")) {
            Properties messages = new Properties();
            try (var stream = getClass().getClassLoader().getResourceAsStream(resource)) {
                assertThat(stream).as(resource).isNotNull();
                messages.load(new InputStreamReader(stream, StandardCharsets.UTF_8));
            }
            for (ValidationCode code : List.of(ValidationCode.inv_header_validate_persistence_failed,
                    ValidationCode.inv_header_validate_datasource_unavailable)) {
                assertThat(code.getCode()).matches("\\d+");
                assertThat(messages.getProperty(code.getMsg())).as(resource).isNotBlank();
            }
        }
    }
}
