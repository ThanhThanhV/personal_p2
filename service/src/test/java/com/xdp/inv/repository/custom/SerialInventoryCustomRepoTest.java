package com.xdp.inv.repository.custom;

import com.xdp.inv.model.SerialTransaction;
import com.xdp.inv.model.Serial;
import com.xdp.inv.model.SerialInventory;
import com.xdp.inv.repository.custom.InventoryMove;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.tenant.TenantManager;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ValidationCode;
import jakarta.persistence.Column;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.dao.DataIntegrityViolationException;

import javax.sql.DataSource;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Types;
import java.util.List;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class SerialInventoryCustomRepoTest {

    @AfterEach
    void clearTransactionFlag() {
        TransactionSynchronizationManager.setActualTransactionActive(false);
    }

    @Test
    void serialCodeBatBuocTaiEntityVaBiChanTruocKhiGhiJdbc() throws Exception {
        Column mapping = Serial.class.getDeclaredField("serialCode").getAnnotation(Column.class);
        assertFalse(mapping.nullable());

        TenantManager tenantManager = mock(TenantManager.class);
        DataSource dataSource = mock(DataSource.class);
        SerialInventoryCustomRepo repository =
                new SerialInventoryCustomRepo(tenantManager, dataSource);
        Serial invalid = Serial.builder().id(1L).itemId(300L).itemCode("PHONE-01")
                .sourceType("system").state("DRAFT").build();

        BusinessException exception = assertThrows(BusinessException.class,
                () -> repository.insertSerials(
                        RequestContext.of(137L, "test"), List.of(invalid)));

        assertEquals(ValidationCode.serial_validate_receipt_system_code_required.getCode(),
                exception.getCode());
        verifyNoInteractions(dataSource);
    }

    @Test
    void writesLargeHistoryInOneBatchInsteadOfExecutingPerRow() throws Exception {
        TenantManager tenantManager = mock(TenantManager.class);
        DataSource dataSource = mock(DataSource.class);
        Connection connection = mock(Connection.class);
        PreparedStatement statement = mock(PreparedStatement.class);
        when(dataSource.getConnection()).thenReturn(connection);
        when(connection.prepareStatement(contains("serial_transaction")))
                .thenReturn(statement);
        SerialInventoryCustomRepo repository =
                new SerialInventoryCustomRepo(tenantManager, dataSource);
        ReflectionTestUtils.setField(repository, "dbSchema", "scm_inv_service");
        TransactionSynchronizationManager.setActualTransactionActive(true);

        List<SerialTransaction> histories = IntStream.range(0, 3_501)
                .<SerialTransaction>mapToObj(index -> SerialTransaction.builder()
                        .id(10_000L + index).companyId(137L).headerId(100L)
                        .transactionId(200L).itemId(300L).serialId(20_000L + index)
                        .quantity(BigDecimal.ONE).state("CANCELLED").build())
                .toList();

        repository.insertSerialTransactions(
                RequestContext.of(137L, "test"), histories);

        verify(statement, times(3_501)).addBatch();
        verify(statement, times(1)).executeBatch();
    }

    @Test
    void readsLargePositionRequestInOneQueryInsteadOfQueryingPerPosition() throws Exception {
        TenantManager tenantManager = mock(TenantManager.class);
        DataSource dataSource = mock(DataSource.class);
        Connection connection = mock(Connection.class);
        PreparedStatement statement = mock(PreparedStatement.class);
        ResultSet resultSet = mock(ResultSet.class);
        when(dataSource.getConnection()).thenReturn(connection);
        when(connection.prepareStatement(anyString())).thenReturn(statement);
        when(statement.executeQuery()).thenReturn(resultSet);
        when(resultSet.next()).thenReturn(false);
        SerialInventoryCustomRepo repository =
                new SerialInventoryCustomRepo(tenantManager, dataSource);
        ReflectionTestUtils.setField(repository, "dbSchema", "scm_inv_service");
        TransactionSynchronizationManager.setActualTransactionActive(true);

        List<AvailabilityRequest> requests =
                IntStream.range(0, 3_501)
                        .mapToObj(index -> new AvailabilityRequest(
                                100L + index, null, 10L, 20L, 30L, 1))
                        .toList();

        repository.findAvailableInventories(RequestContext.of(137L, "test"), requests);

        verify(connection, times(1)).prepareStatement(anyString());
        verify(statement, times(1)).executeQuery();
    }

    @Test
    void updatesTransferInventoryInOneJdbcBatch() throws Exception {
        TenantManager tenantManager = mock(TenantManager.class);
        DataSource dataSource = mock(DataSource.class);
        Connection connection = mock(Connection.class);
        PreparedStatement statement = mock(PreparedStatement.class);
        when(dataSource.getConnection()).thenReturn(connection);
        when(connection.prepareStatement(contains("UPDATE scm_inv_service.serial_inventory")))
                .thenReturn(statement);
        when(statement.executeBatch()).thenReturn(new int[2]);
        SerialInventoryCustomRepo repository =
                new SerialInventoryCustomRepo(tenantManager, dataSource);
        ReflectionTestUtils.setField(repository, "dbSchema", "scm_inv_service");
        TransactionSynchronizationManager.setActualTransactionActive(true);

        List<InventoryMove> moves = IntStream.range(0, 2)
                .mapToObj(index -> new InventoryMove(
                        10_000L + index, 20_000L + index, 300L,
                        10L, 20L, 30L, 40L,
                        11L, 21L, 31L, 41L))
                .toList();

        repository.moveAvailableInventories(
                RequestContext.of(137L, "test"), moves);

        verify(statement, times(2)).addBatch();
        verify(statement, times(1)).executeBatch();
        verify(statement, times(2)).setObject(10, 10L, Types.BIGINT);
        verify(statement, times(2)).setObject(11, 20L, Types.BIGINT);
        verify(statement, times(2)).setObject(12, 30L, Types.BIGINT);
        verify(statement, times(2)).setObject(13, 40L, Types.BIGINT);
    }

    @Test
    void updatesLargeSupplierImportInOneJdbcBatch() throws Exception {
        TenantManager tenantManager = mock(TenantManager.class);
        DataSource dataSource = mock(DataSource.class);
        Connection connection = mock(Connection.class);
        PreparedStatement statement = mock(PreparedStatement.class);
        PreparedStatement lockStatement = mock(PreparedStatement.class);
        PreparedStatement validationStatement = mock(PreparedStatement.class);
        ResultSet validationResult = mock(ResultSet.class);
        when(dataSource.getConnection()).thenReturn(connection);
        when(connection.prepareStatement(contains("pg_advisory_xact_lock")))
                .thenReturn(lockStatement);
        when(connection.prepareStatement(contains("SELECT EXISTS")))
                .thenReturn(validationStatement);
        when(connection.prepareStatement(contains("UPDATE scm_inv_service.serial")))
                .thenReturn(statement);
        when(validationStatement.executeQuery()).thenReturn(validationResult);
        when(validationResult.next()).thenReturn(true);
        when(validationResult.getBoolean(1)).thenReturn(false);
        when(statement.executeBatch()).thenReturn(new int[3_501]);
        SerialInventoryCustomRepo repository =
                new SerialInventoryCustomRepo(tenantManager, dataSource);
        ReflectionTestUtils.setField(repository, "dbSchema", "scm_inv_service");
        TransactionSynchronizationManager.setActualTransactionActive(true);

        List<Serial> serials = IntStream.range(0, 3_501)
                .<Serial>mapToObj(index -> Serial.builder()
                        .id(10_000L + index).companyId(137L)
                        .serialCode("SUP-" + index)
                        .supplierSerialCode("SUP-" + index)
                        .sourceType("supplier").state("DRAFT").build())
                .toList();

        repository.updateDraftSerialIdentities(
                RequestContext.of(137L, "test"), serials);

        verify(statement, times(3_501)).addBatch();
        verify(statement, times(1)).executeBatch();
        verify(statement, times(3_501)).setString(7, "supplier");
        verify(statement, times(3_501)).setObject(8, 0L);
    }

    @Test
    void activatesReceiptSerialUsingOptimisticVersion() throws Exception {
        TenantManager tenantManager = mock(TenantManager.class);
        DataSource dataSource = mock(DataSource.class);
        Connection connection = mock(Connection.class);
        PreparedStatement statement = mock(PreparedStatement.class);
        PreparedStatement lockStatement = mock(PreparedStatement.class);
        PreparedStatement validationStatement = mock(PreparedStatement.class);
        ResultSet validationResult = mock(ResultSet.class);
        when(dataSource.getConnection()).thenReturn(connection);
        when(connection.prepareStatement(contains("pg_advisory_xact_lock")))
                .thenReturn(lockStatement);
        when(connection.prepareStatement(contains("SELECT EXISTS")))
                .thenReturn(validationStatement);
        when(connection.prepareStatement(contains("UPDATE scm_inv_service.serial")))
                .thenReturn(statement);
        when(validationStatement.executeQuery()).thenReturn(validationResult);
        when(validationResult.next()).thenReturn(true);
        when(validationResult.getBoolean(1)).thenReturn(false);
        when(statement.executeBatch()).thenReturn(new int[]{1});
        SerialInventoryCustomRepo repository =
                new SerialInventoryCustomRepo(tenantManager, dataSource);
        ReflectionTestUtils.setField(repository, "dbSchema", "scm_inv_service");
        TransactionSynchronizationManager.setActualTransactionActive(true);
        Serial serial = Serial.builder().id(10_000L).companyId(137L)
                .serialCode("SUP-001").supplierSerialCode("SUP-001")
                .sourceType("supplier").state("ACTIVE").version(7L).build();

        repository.activateSerials(
                RequestContext.of(137L, "test"), List.of(serial));

        verify(statement).setObject(8, 7L);
        verify(statement).executeBatch();
    }

    @Test
    void rejectsCrossNamespaceDuplicateInsideSameBatchBeforeInsert() throws Exception {
        TenantManager tenantManager = mock(TenantManager.class);
        DataSource dataSource = mock(DataSource.class);
        Connection connection = mock(Connection.class);
        PreparedStatement lockStatement = mock(PreparedStatement.class);
        when(dataSource.getConnection()).thenReturn(connection);
        when(connection.prepareStatement(contains("pg_advisory_xact_lock")))
                .thenReturn(lockStatement);
        SerialInventoryCustomRepo repository =
                new SerialInventoryCustomRepo(tenantManager, dataSource);
        ReflectionTestUtils.setField(repository, "dbSchema", "scm_inv_service");
        TransactionSynchronizationManager.setActualTransactionActive(true);
        List<Serial> serials = List.of(
                Serial.builder().id(1L).serialCode("SERIAL-001")
                        .supplierSerialCode("NCC-001").build(),
                Serial.builder().id(2L).serialCode("NCC-001").build());

        assertThrows(DataIntegrityViolationException.class,
                () -> repository.insertSerials(RequestContext.of(137L, "test"), serials));

        verify(connection, times(1)).prepareStatement(contains("pg_advisory_xact_lock"));
        verify(connection, times(0)).prepareStatement(contains("INSERT INTO"));
    }

    @Test
    void rejectsCrossNamespaceCodeOwnedByExistingSerialAfterLock() throws Exception {
        TenantManager tenantManager = mock(TenantManager.class);
        DataSource dataSource = mock(DataSource.class);
        Connection connection = mock(Connection.class);
        PreparedStatement lockStatement = mock(PreparedStatement.class);
        PreparedStatement validationStatement = mock(PreparedStatement.class);
        ResultSet validationResult = mock(ResultSet.class);
        when(dataSource.getConnection()).thenReturn(connection);
        when(connection.prepareStatement(contains("pg_advisory_xact_lock")))
                .thenReturn(lockStatement);
        when(connection.prepareStatement(contains("SELECT EXISTS")))
                .thenReturn(validationStatement);
        when(validationStatement.executeQuery()).thenReturn(validationResult);
        when(validationResult.next()).thenReturn(true);
        when(validationResult.getBoolean(1)).thenReturn(true);
        SerialInventoryCustomRepo repository =
                new SerialInventoryCustomRepo(tenantManager, dataSource);
        ReflectionTestUtils.setField(repository, "dbSchema", "scm_inv_service");
        TransactionSynchronizationManager.setActualTransactionActive(true);
        List<Serial> serials = List.of(
                Serial.builder().id(1L).serialCode("SERIAL-001")
                        .supplierSerialCode("NCC-001").build());

        assertThrows(DataIntegrityViolationException.class,
                () -> repository.insertSerials(RequestContext.of(137L, "test"), serials));

        verify(lockStatement, times(1)).executeQuery();
        verify(validationStatement, times(1)).executeQuery();
        verify(connection, times(0)).prepareStatement(contains("INSERT INTO"));
    }

    @Test
    void checksAllOutboundReservationsInOneQuery() throws Exception {
        TenantManager tenantManager = mock(TenantManager.class);
        DataSource dataSource = mock(DataSource.class);
        Connection connection = mock(Connection.class);
        PreparedStatement statement = mock(PreparedStatement.class);
        ResultSet resultSet = mock(ResultSet.class);
        when(dataSource.getConnection()).thenReturn(connection);
        when(connection.prepareStatement(contains("WITH requested"))).thenReturn(statement);
        when(statement.executeQuery()).thenReturn(resultSet);
        when(resultSet.next()).thenReturn(true);
        when(resultSet.getLong(1)).thenReturn(3_501L);
        SerialInventoryCustomRepo repository =
                new SerialInventoryCustomRepo(tenantManager, dataSource);
        ReflectionTestUtils.setField(repository, "dbSchema", "scm_inv_service");
        TransactionSynchronizationManager.setActualTransactionActive(true);
        List<SerialTransaction> reservations = IntStream.range(0, 3_501)
                .<SerialTransaction>mapToObj(index -> SerialTransaction.builder()
                        .serialId(10_000L + index).itemId(20L).lotId(30L)
                        .siteId(40L).warehouseId(50L).locationId(60L).build())
                .toList();

        assertTrue(repository.areOutboundReservationsAvailable(
                RequestContext.of(137L, "test"), reservations));

        verify(connection, times(1)).prepareStatement(contains("WITH requested"));
        verify(statement, times(1)).executeQuery();
    }

    @Test
    void locksAndChecksTransformationReferenceInCode() throws Exception {
        TenantManager tenantManager = mock(TenantManager.class);
        DataSource dataSource = mock(DataSource.class);
        Connection connection = mock(Connection.class);
        PreparedStatement lockStatement = mock(PreparedStatement.class);
        PreparedStatement existsStatement = mock(PreparedStatement.class);
        ResultSet resultSet = mock(ResultSet.class);
        when(dataSource.getConnection()).thenReturn(connection);
        when(connection.prepareStatement(contains("pg_advisory_xact_lock")))
                .thenReturn(lockStatement);
        when(connection.prepareStatement(contains("SELECT EXISTS")))
                .thenReturn(existsStatement);
        when(existsStatement.executeQuery()).thenReturn(resultSet);
        when(resultSet.next()).thenReturn(true);
        when(resultSet.getBoolean(1)).thenReturn(false);
        SerialInventoryCustomRepo repository =
                new SerialInventoryCustomRepo(tenantManager, dataSource);
        ReflectionTestUtils.setField(repository, "dbSchema", "scm_inv_service");
        TransactionSynchronizationManager.setActualTransactionActive(true);

        assertFalse(repository.transformationReferenceExists(
                RequestContext.of(137L, "test"), "REPLACE", "RMA-001"));

        verify(lockStatement, times(1)).executeQuery();
        verify(existsStatement, times(1)).executeQuery();
    }
}
