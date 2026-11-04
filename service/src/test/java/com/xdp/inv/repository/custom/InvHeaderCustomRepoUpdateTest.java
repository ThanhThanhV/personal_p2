package com.xdp.inv.repository.custom;

import com.xdp.inv.service.header.InvHeaderWriter;
import com.xdp.inv.service.stock.HistoricalStockValidator;
import com.xdp.inv.service.stock.InventoryDocumentValidator;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.AfterEach;
import org.springframework.jdbc.datasource.ConnectionHolder;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.Timestamp;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.verify;
import static org.assertj.core.api.Assertions.assertThat;

class InvHeaderCustomRepoUpdateTest {

    private final javax.sql.DataSource dataSource = mock(javax.sql.DataSource.class);
    private final InvHeaderWriter headerWriter = new InvHeaderWriter(dataSource,
            mock(EntityManager.class), mock(HistoricalStockValidator.class), mock(InventoryDocumentValidator.class));
    private final InvHeaderCustomRepo repository = new InvHeaderCustomRepo(headerWriter);
    private final Connection connection = mock(Connection.class);
    private final PreparedStatement statement = mock(PreparedStatement.class);

    @BeforeEach
    void setUp() throws Exception {
        ReflectionTestUtils.setField(headerWriter, "schema", "scm_inv_service");
        TransactionSynchronizationManager.bindResource(dataSource, new ConnectionHolder(connection));
        when(connection.prepareStatement(anyString())).thenReturn(statement);
    }

    @AfterEach void cleanup() {
        TransactionSynchronizationManager.unbindResourceIfPossible(dataSource);
    }

    @Test
    void duyetGrGhiAuditTuThamSoDuDtoVaThreadContextKhongCoAudit() throws Exception {
        RequestContext.clear();
        RequestContext context = RequestContext.of(137L, "approver");
        InvHeaderDTO header = InvHeaderDTO.builder().id(696931933394944L).companyId(137L)
                .transaction("GR").transType("GR-INT").version(1L)
                .status(ApplicationConstants.STATUS_APPROVED).build();
        when(statement.executeUpdate()).thenReturn(1);
        try {
            // GR duyệt tay dùng JDBC: audit phải lấy từ tham số, không phụ thuộc DTO hay ThreadLocal.
            repository.updateStatus(connection, context, header);

            verify(statement).setObject(1, ApplicationConstants.STATUS_APPROVED);
            verify(statement).setObject(2, "approver");
            ArgumentCaptor<Timestamp> modifiedDate = ArgumentCaptor.forClass(Timestamp.class);
            verify(statement).setObject(org.mockito.ArgumentMatchers.eq(3), modifiedDate.capture(), org.mockito.ArgumentMatchers.eq(java.sql.Types.TIMESTAMP));
            assertThat(modifiedDate.getValue()).isNotNull();
            verify(statement).setObject(4, 137L);
            verify(statement).setObject(5, header.getId());
            verify(statement).setObject(6, 1L);
            assertThat(RequestContext.current().getRequester()).isNull();
            assertThat(RequestContext.current().getRequestTime()).isNull();
        } finally {
            RequestContext.clear();
        }
    }

    @Test
    void capNhatKhongTrungBanGhiNaoPhaiBaoLoi() throws Exception {
        when(statement.executeUpdate()).thenReturn(0);
        InvHeaderDTO header = InvHeaderDTO.builder()
                .id(677134909626880L)
                .version(1L)
                .status(ApplicationConstants.STATUS_APPROVED)
                .build();

        BusinessException exception = assertThrows(
                BusinessException.class,
                () -> repository.updateFields(
                        connection,
                        RequestContext.of(137L, "tester"),
                        header,
                        Map.of("status", ApplicationConstants.STATUS_APPROVED)
                )
        );

        assertEquals(
                ApplicationConstants.ValidationCode.inv_header_validate_update_failed.getCode(),
                exception.getCode()
        );
    }

    @Test
    void thieuDinhDanhHeaderPhaiBaoLoiChuan() {
        InvHeaderDTO header = InvHeaderDTO.builder()
                .status(ApplicationConstants.STATUS_APPROVED)
                .build();

        BusinessException exception = assertThrows(
                BusinessException.class,
                () -> repository.updateFields(
                        connection,
                        RequestContext.of(137L, "tester"),
                        header,
                        Map.of("status", ApplicationConstants.STATUS_APPROVED)
                )
        );

        assertEquals(
                ApplicationConstants.ValidationCode.inv_header_validate_update_invalid.getCode(),
                exception.getCode()
        );
    }
}
