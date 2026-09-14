package com.xdp.inv.repository.custom;

import com.xdp.inv.model.SerialInventory;
import com.xdp.inv.model.SerialTransaction;
import com.xdp.inv.model.Serial;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.tenant.TenantManager;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ValidationCode;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.datasource.DataSourceUtils;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Types;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

import static com.xdp.inv.utils.ValidateUtils.resolveMessage;

@Repository
@RequiredArgsConstructor
public class SerialInventoryCustomRepo {

    private final TenantManager tenantManager;
    private final DataSource dataSource;

    @Value("${DB_SCHEMA:scm_inv_service}")
    private String dbSchema;

    /** Lay pool supplier chua duoc phieu nao claim theo tung item trong mot query. */
    public List<Serial> findUnclaimedSupplierSerials(
            RequestContext context,
            Map<Long, Integer> requiredByItem
    ) {
        if (requiredByItem.isEmpty()) {
            return List.of();
        }
        requireTransaction();
        setTenant(context);
        Connection connection = DataSourceUtils.getConnection(dataSource);
        String values = String.join(", ", java.util.Collections.nCopies(
                requiredByItem.size(), "(?, ?)"));
        String sql = """
                WITH requested(item_id, required_quantity) AS (VALUES %s)
                SELECT serial.*
                FROM requested
                CROSS JOIN LATERAL (
                    SELECT candidate.*
                    FROM %s.serial candidate
                    WHERE candidate.company_id = ?
                      AND candidate.item_id = requested.item_id
                      AND candidate.source_type = ?
                      AND candidate.state = ?
                      AND candidate.source_transaction_id IS NULL
                    ORDER BY candidate.create_date, candidate.id
                    LIMIT requested.required_quantity
                ) serial
                ORDER BY serial.item_id, serial.create_date, serial.id
                """.formatted(values, dbSchema);
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            int parameter = 1;
            for (Map.Entry<Long, Integer> entry : requiredByItem.entrySet()) {
                statement.setObject(parameter++, entry.getKey(), Types.BIGINT);
                statement.setInt(parameter++, entry.getValue());
            }
            statement.setObject(parameter++, context.getCompanyId(), Types.BIGINT);
            statement.setString(parameter++, ApplicationConstants.SerialSourceType.SUPPLIER.getValue());
            statement.setString(parameter++, ApplicationConstants.SerialState.DRAFT.getValue());
            try (ResultSet resultSet = statement.executeQuery()) {
                List<Serial> result = new ArrayList<>();
                while (resultSet.next()) {
                    result.add(mapSerial(resultSet));
                }
                return result;
            }
        } catch (SQLException exception) {
            throw new DataAccessResourceFailureException(
                    resolveMessage(ValidationCode.serial_validate_inventory_read_failed), exception);
        } finally {
            DataSourceUtils.releaseConnection(connection, dataSource);
        }
    }

    /** Claim master supplier bang dieu kien nguyen tu, khong lock pessimistic. */
    public int claimSupplierSerials(RequestContext context, List<Serial> serials) {
        String sql = """
                UPDATE %s.serial
                SET source_transaction_id = ?, source_transaction_code = ?,
                    update_by = ?, modified_date = NOW(), version = version + 1
                WHERE company_id = ? AND id = ? AND item_id = ?
                  AND source_type = ? AND state = ?
                  AND source_transaction_id IS NULL AND version = ?
                """.formatted(dbSchema);
        return executeCountedBatch(context, sql, serials, (statement, serial) -> {
            int parameter = 1;
            statement.setObject(parameter++, serial.getSourceTransactionId(), Types.BIGINT);
            statement.setString(parameter++, serial.getSourceTransactionCode());
            statement.setString(parameter++, context.getRequester());
            statement.setObject(parameter++, context.getCompanyId(), Types.BIGINT);
            statement.setObject(parameter++, serial.getId(), Types.BIGINT);
            statement.setObject(parameter++, serial.getItemId(), Types.BIGINT);
            statement.setString(parameter++, ApplicationConstants.SerialSourceType.SUPPLIER.getValue());
            statement.setString(parameter++, ApplicationConstants.SerialState.DRAFT.getValue());
            statement.setObject(parameter++, Optional.ofNullable(serial.getVersion()).orElse(0L));
        });
    }

    /** Tra master supplier ve pool khi GR draft bi sua hoac huy. */
    public int releaseSupplierSerials(RequestContext context, List<Serial> serials) {
        String sql = """
                UPDATE %s.serial
                SET source_transaction_id = NULL, source_transaction_code = NULL,
                    update_by = ?, modified_date = NOW(), version = version + 1
                WHERE company_id = ? AND id = ? AND source_transaction_id = ?
                  AND source_type = ? AND state = ? AND version = ?
                """.formatted(dbSchema);
        return executeCountedBatch(context, sql, serials, (statement, serial) -> {
            int parameter = 1;
            statement.setString(parameter++, context.getRequester());
            statement.setObject(parameter++, context.getCompanyId(), Types.BIGINT);
            statement.setObject(parameter++, serial.getId(), Types.BIGINT);
            statement.setObject(parameter++, serial.getSourceTransactionId(), Types.BIGINT);
            statement.setString(parameter++, ApplicationConstants.SerialSourceType.SUPPLIER.getValue());
            statement.setString(parameter++, ApplicationConstants.SerialState.DRAFT.getValue());
            statement.setObject(parameter++, Optional.ofNullable(serial.getVersion()).orElse(0L));
        });
    }

    /**
     * Lay du serial kha dung cho nhieu vi tri trong mot lan goi.
     * Moi vi tri chi tai dung so luong can va loai serial dang bi giu o DRAFT ngay tai SQL.
     */
    public List<SerialInventory> findAvailableInventories(
            RequestContext context,
            List<AvailabilityRequest> requests
    ) {
        if (requests.isEmpty()) {
            return List.of();
        }
        if (!TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException(resolveMessage(ValidationCode.serial_validate_transaction_required));
        }
        setTenant(context);
        Connection connection = DataSourceUtils.getConnection(dataSource);
        try {
            return findAvailableInventories(connection, context, requests);
        } catch (SQLException exception) {
            throw new DataAccessResourceFailureException(
                    resolveMessage(ValidationCode.serial_validate_inventory_read_failed), exception);
        } finally {
            DataSourceUtils.releaseConnection(connection, dataSource);
        }
    }

    private List<SerialInventory> findAvailableInventories(
            Connection connection,
            RequestContext context,
            List<AvailabilityRequest> requests
    ) throws SQLException {
        String values = String.join(", ", java.util.Collections.nCopies(
                requests.size(), "(?, ?, ?, ?, ?, ?)"));
        String sql = """
                WITH requested(item_id, lot_id, site_id, warehouse_id, location_id, required_quantity) AS (
                    VALUES %s
                )
                SELECT inventory.id, inventory.company_id, inventory.serial_id, inventory.item_id,
                       inventory.lot_id, inventory.site_id, inventory.warehouse_id,
                       inventory.location_id, inventory.state, inventory.quantity
                FROM requested
                CROSS JOIN LATERAL (
                    SELECT candidate.*
                    FROM %s.serial_inventory candidate
                    WHERE candidate.company_id = ?
                      AND candidate.item_id = requested.item_id
                      AND candidate.lot_id IS NOT DISTINCT FROM requested.lot_id
                      AND candidate.site_id IS NOT DISTINCT FROM requested.site_id
                      AND candidate.warehouse_id IS NOT DISTINCT FROM requested.warehouse_id
                      AND candidate.location_id IS NOT DISTINCT FROM requested.location_id
                      AND candidate.state = ?
                      AND NOT EXISTS (
                          SELECT 1
                          FROM %s.serial_transaction reservation
                          WHERE reservation.company_id = candidate.company_id
                            AND reservation.serial_id = candidate.serial_id
                            AND reservation.state = ?
                      )
                    ORDER BY candidate.id
                    LIMIT requested.required_quantity
                ) inventory
                ORDER BY inventory.id
                """.formatted(values, dbSchema, dbSchema);
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            int parameter = 1;
            for (AvailabilityRequest request : requests) {
                statement.setObject(parameter++, request.itemId(), Types.BIGINT);
                statement.setObject(parameter++, request.lotId(), Types.BIGINT);
                statement.setObject(parameter++, request.siteId(), Types.BIGINT);
                statement.setObject(parameter++, request.warehouseId(), Types.BIGINT);
                statement.setObject(parameter++, request.locationId(), Types.BIGINT);
                statement.setInt(parameter++, request.quantity());
            }
            statement.setObject(parameter++, context.getCompanyId(), Types.BIGINT);
            statement.setString(parameter++, ApplicationConstants.SerialInventoryState.AVAILABLE.getValue());
            statement.setString(parameter++, ApplicationConstants.SerialState.DRAFT.getValue());
            try (ResultSet resultSet = statement.executeQuery()) {
                List<SerialInventory> inventories = new ArrayList<>();
                while (resultSet.next()) {
                    inventories.add(mapInventory(resultSet));
                }
                return inventories;
            }
        }
    }

    private SerialInventory mapInventory(ResultSet resultSet) throws SQLException {
        return SerialInventory.builder()
                .id(resultSet.getLong("id"))
                .companyId(resultSet.getLong("company_id"))
                .serialId(resultSet.getLong("serial_id"))
                .itemId(resultSet.getLong("item_id"))
                .lotId(resultSet.getObject("lot_id", Long.class))
                .siteId(resultSet.getObject("site_id", Long.class))
                .warehouseId(resultSet.getObject("warehouse_id", Long.class))
                .locationId(resultSet.getObject("location_id", Long.class))
                .state(resultSet.getString("state"))
                .quantity(resultSet.getBigDecimal("quantity"))
                .build();
    }

    private Serial mapSerial(ResultSet resultSet) throws SQLException {
        return Serial.builder()
                .id(resultSet.getLong("id"))
                .companyId(resultSet.getLong("company_id"))
                .itemId(resultSet.getLong("item_id"))
                .itemCode(resultSet.getString("item_code"))
                .serialCode(resultSet.getString("serial_code"))
                .supplierSerialCode(resultSet.getString("supplier_serial_code"))
                .sourceType(resultSet.getString("source_type"))
                .sourceTransactionId(resultSet.getObject("source_transaction_id", Long.class))
                .sourceTransactionCode(resultSet.getString("source_transaction_code"))
                .state(resultSet.getString("state"))
                .version(resultSet.getLong("version"))
                .build();
    }

    /**
     * Xoa ton serial theo snapshot da doc bang JDBC batch tren cung transaction.
     * Vong lap chi bind parameter; database chi execute batch mot lan.
     */
    public int deleteAvailableAtPositions(
            RequestContext context,
            List<SerialInventory> inventories
    ) {
        if (inventories.isEmpty()) {
            return 0;
        }
        if (!TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException(resolveMessage(ValidationCode.serial_validate_transaction_required));
        }

        setTenant(context);
        Connection connection = DataSourceUtils.getConnection(dataSource);
        String sql = """
                DELETE FROM %s.serial_inventory
                WHERE company_id = ?
                  AND id = ?
                  AND serial_id = ?
                  AND item_id = ?
                  AND lot_id IS NOT DISTINCT FROM ?
                  AND site_id IS NOT DISTINCT FROM ?
                  AND warehouse_id IS NOT DISTINCT FROM ?
                  AND location_id IS NOT DISTINCT FROM ?
                  AND state = ?
                  AND quantity = 1
                """.formatted(dbSchema);
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            for (SerialInventory inventory : inventories) {
                bind(statement, context.getCompanyId(), inventory);
                statement.addBatch();
            }
            return countAffected(statement.executeBatch());
        } catch (SQLException exception) {
            throw new DataAccessResourceFailureException(
                    resolveMessage(ValidationCode.serial_validate_inventory_delete_failed), exception);
        } finally {
            DataSourceUtils.releaseConnection(connection, dataSource);
        }
    }

    /** Cap nhat vi tri dich theo JDBC batch va tra tong so dong cap nhat thanh cong. */
    public int moveAvailableInventories(
            RequestContext context,
            List<InventoryMove> moves
    ) {
        if (moves.isEmpty()) {
            return 0;
        }
        if (!TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException(resolveMessage(ValidationCode.serial_validate_transaction_required));
        }
        setTenant(context);
        Connection connection = DataSourceUtils.getConnection(dataSource);
        String sql = """
                UPDATE %s.serial_inventory
                SET lot_id = ?, site_id = ?, warehouse_id = ?, location_id = ?,
                    update_by = ?, modified_date = NOW(), version = version + 1
                WHERE company_id = ?
                  AND id = ?
                  AND serial_id = ?
                  AND item_id = ?
                  AND lot_id IS NOT DISTINCT FROM ?
                  AND site_id IS NOT DISTINCT FROM ?
                  AND warehouse_id IS NOT DISTINCT FROM ?
                  AND location_id IS NOT DISTINCT FROM ?
                  AND state = ?
                  AND quantity = 1
                """.formatted(dbSchema);
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            for (InventoryMove move : moves) {
                int parameter = 1;
                statement.setObject(parameter++, move.targetLotId(), Types.BIGINT);
                statement.setObject(parameter++, move.targetSiteId(), Types.BIGINT);
                statement.setObject(parameter++, move.targetWarehouseId(), Types.BIGINT);
                statement.setObject(parameter++, move.targetLocationId(), Types.BIGINT);
                statement.setString(parameter++, context.getRequester());
                statement.setObject(parameter++, context.getCompanyId(), Types.BIGINT);
                statement.setObject(parameter++, move.id(), Types.BIGINT);
                statement.setObject(parameter++, move.serialId(), Types.BIGINT);
                statement.setObject(parameter++, move.itemId(), Types.BIGINT);
                statement.setObject(parameter++, move.sourceLotId(), Types.BIGINT);
                statement.setObject(parameter++, move.sourceSiteId(), Types.BIGINT);
                statement.setObject(parameter++, move.sourceWarehouseId(), Types.BIGINT);
                statement.setObject(parameter++, move.sourceLocationId(), Types.BIGINT);
                statement.setString(parameter++, ApplicationConstants.SerialInventoryState.AVAILABLE.getValue());
                statement.addBatch();
            }
            return countAffected(statement.executeBatch());
        } catch (SQLException exception) {
            throw new DataAccessResourceFailureException(
                    resolveMessage(ValidationCode.serial_validate_inventory_update_failed), exception);
        } finally {
            DataSourceUtils.releaseConnection(connection, dataSource);
        }
    }

    /** Ghi serial master moi theo JDBC batch. */
    public void insertSerials(RequestContext context, List<Serial> serials) {
        if (serials.isEmpty()) {
            return;
        }
        guardSerialCodeNamespace(context, serials);
        String sql = """
                INSERT INTO %s.serial (
                    id, company_id, item_id, item_code, serial_code, supplier_serial_code,
                    source_type, source_transaction_id, source_transaction_code, state,
                    create_by, update_by, create_date, modified_date, status, version
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, NOW(), NOW(), 1, 0)
                """.formatted(dbSchema);
        executeBatch(context, sql, serials, (statement, serial) -> {
            int parameter = 1;
            statement.setObject(parameter++, serial.getId(), Types.BIGINT);
            statement.setObject(parameter++, context.getCompanyId(), Types.BIGINT);
            statement.setObject(parameter++, serial.getItemId(), Types.BIGINT);
            statement.setString(parameter++, serial.getItemCode());
            statement.setString(parameter++, serial.getSerialCode());
            statement.setString(parameter++, serial.getSupplierSerialCode());
            statement.setString(parameter++, serial.getSourceType());
            statement.setObject(parameter++, serial.getSourceTransactionId(), Types.BIGINT);
            statement.setString(parameter++, serial.getSourceTransactionCode());
            statement.setString(parameter++, serial.getState());
            statement.setString(parameter++, context.getRequester());
            statement.setString(parameter++, context.getRequester());
        });
    }

    /** Chuyen serial master tu DRAFT sang ACTIVE theo JDBC batch. */
    public int activateSerials(RequestContext context, List<Serial> serials) {
        guardSerialCodeNamespace(context, serials);
        String sql = """
                UPDATE %s.serial
                SET serial_code = ?, supplier_serial_code = ?, state = ?,
                    update_by = ?, modified_date = NOW(), version = version + 1
                WHERE company_id = ? AND id = ? AND state = ? AND version = ?
                """.formatted(dbSchema);
        return executeCountedBatch(context, sql, serials, (statement, serial) -> {
            int parameter = 1;
            statement.setString(parameter++, serial.getSerialCode());
            statement.setString(parameter++, serial.getSupplierSerialCode());
            statement.setString(parameter++, ApplicationConstants.SerialState.ACTIVE.getValue());
            statement.setString(parameter++, context.getRequester());
            statement.setObject(parameter++, context.getCompanyId(), Types.BIGINT);
            statement.setObject(parameter++, serial.getId(), Types.BIGINT);
            statement.setString(parameter++, ApplicationConstants.SerialState.DRAFT.getValue());
            statement.setObject(parameter++, Optional.ofNullable(serial.getVersion()).orElse(0L));
        });
    }

    /** Gan ma serial nha cung cap cho cac master DRAFT theo JDBC batch. */
    public int updateDraftSerialIdentities(RequestContext context, List<Serial> serials) {
        guardSerialCodeNamespace(context, serials);
        String sql = """
                UPDATE %s.serial
                SET serial_code = ?, supplier_serial_code = ?,
                    update_by = ?, modified_date = NOW(), version = version + 1
                WHERE company_id = ? AND id = ? AND state = ? AND source_type = ?
                  AND version = ?
                """.formatted(dbSchema);
        return executeCountedBatch(context, sql, serials, (statement, serial) -> {
            int parameter = 1;
            statement.setString(parameter++, serial.getSerialCode());
            statement.setString(parameter++, serial.getSupplierSerialCode());
            statement.setString(parameter++, context.getRequester());
            statement.setObject(parameter++, context.getCompanyId(), Types.BIGINT);
            statement.setObject(parameter++, serial.getId(), Types.BIGINT);
            statement.setString(parameter++, ApplicationConstants.SerialState.DRAFT.getValue());
            statement.setString(parameter++, ApplicationConstants.SerialSourceType.SUPPLIER.getValue());
            statement.setObject(parameter++, Optional.ofNullable(serial.getVersion()).orElse(0L));
        });
    }

    /** Xoa ma cu truoc khi import lai de cac serial trong cung phieu co the doi cho ma. */
    public int clearDraftSerialIdentities(RequestContext context, List<Serial> serials) {
        String sql = """
                UPDATE %s.serial
                SET serial_code = NULL, supplier_serial_code = NULL,
                    update_by = ?, modified_date = NOW(), version = version + 1
                WHERE company_id = ? AND id = ? AND state = ? AND source_type = ?
                  AND version = ?
                """.formatted(dbSchema);
        return executeCountedBatch(context, sql, serials, (statement, serial) -> {
            int parameter = 1;
            statement.setString(parameter++, context.getRequester());
            statement.setObject(parameter++, context.getCompanyId(), Types.BIGINT);
            statement.setObject(parameter++, serial.getId(), Types.BIGINT);
            statement.setString(parameter++, ApplicationConstants.SerialState.DRAFT.getValue());
            statement.setString(parameter++, ApplicationConstants.SerialSourceType.SUPPLIER.getValue());
            statement.setObject(parameter++, Optional.ofNullable(serial.getVersion()).orElse(0L));
        });
    }

    /** Chuyen history serial tu DRAFT sang ACTIVE theo JDBC batch. */
    public int activateSerialTransactions(
            RequestContext context,
            List<SerialTransaction> histories
    ) {
        String sql = """
                UPDATE %s.serial_transaction
                SET site_id = ?, warehouse_id = ?, location_id = ?, lot_id = ?, state = ?,
                    update_by = ?, modified_date = NOW(), version = version + 1
                WHERE company_id = ? AND id = ? AND state = ?
                """.formatted(dbSchema);
        return executeCountedBatch(context, sql, histories, (statement, history) -> {
            int parameter = 1;
            statement.setObject(parameter++, history.getSiteId(), Types.BIGINT);
            statement.setObject(parameter++, history.getWarehouseId(), Types.BIGINT);
            statement.setObject(parameter++, history.getLocationId(), Types.BIGINT);
            statement.setObject(parameter++, history.getLotId(), Types.BIGINT);
            statement.setString(parameter++, ApplicationConstants.SerialState.ACTIVE.getValue());
            statement.setString(parameter++, context.getRequester());
            statement.setObject(parameter++, context.getCompanyId(), Types.BIGINT);
            statement.setObject(parameter++, history.getId(), Types.BIGINT);
            statement.setString(parameter++, ApplicationConstants.SerialState.DRAFT.getValue());
        });
    }

    /** Ghi ton serial khoi phuc theo JDBC batch, khong insert tung dong. */
    public void insertInventories(
            RequestContext context,
            List<SerialInventory> inventories
    ) {
        if (inventories.isEmpty()) {
            return;
        }
        String sql = """
                INSERT INTO %s.serial_inventory (
                    id, company_id, item_id, location_id, lot_id, quantity,
                    serial_id, site_id, state, warehouse_id,
                    create_by, update_by, create_date, modified_date, status, version
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, NOW(), NOW(), 1, 0)
                """.formatted(dbSchema);
        executeBatch(context, sql, inventories, (statement, inventory) -> {
            int parameter = 1;
            statement.setObject(parameter++, inventory.getId(), Types.BIGINT);
            statement.setObject(parameter++, context.getCompanyId(), Types.BIGINT);
            statement.setObject(parameter++, inventory.getItemId(), Types.BIGINT);
            statement.setObject(parameter++, inventory.getLocationId(), Types.BIGINT);
            statement.setObject(parameter++, inventory.getLotId(), Types.BIGINT);
            statement.setBigDecimal(parameter++, inventory.getQuantity());
            statement.setObject(parameter++, inventory.getSerialId(), Types.BIGINT);
            statement.setObject(parameter++, inventory.getSiteId(), Types.BIGINT);
            statement.setString(parameter++, inventory.getState());
            statement.setObject(parameter++, inventory.getWarehouseId(), Types.BIGINT);
            statement.setString(parameter++, context.getRequester());
            statement.setString(parameter++, context.getRequester());
        });
    }

    /** Ghi lich su dao serial theo JDBC batch, khong insert tung dong. */
    public void insertSerialTransactions(
            RequestContext context,
            List<SerialTransaction> histories
    ) {
        if (histories.isEmpty()) {
            return;
        }
        String sql = """
                INSERT INTO %s.serial_transaction (
                    id, company_id, header_id, item_id, location_id, lot_id, quantity,
                    serial_id, site_id, state, to_location_id, to_lot_id, to_site_id,
                    to_warehouse_id, transaction_id, warehouse_id,
                    transformation_id, transformation_type, relation_type,
                    related_serial_id, reference_code, reason,
                    create_by, update_by, create_date, modified_date, status, version
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, NOW(), NOW(), 1, 0)
                """.formatted(dbSchema);
        executeBatch(context, sql, histories, (statement, history) -> {
            int parameter = 1;
            statement.setObject(parameter++, history.getId(), Types.BIGINT);
            statement.setObject(parameter++, context.getCompanyId(), Types.BIGINT);
            statement.setObject(parameter++, history.getHeaderId(), Types.BIGINT);
            statement.setObject(parameter++, history.getItemId(), Types.BIGINT);
            statement.setObject(parameter++, history.getLocationId(), Types.BIGINT);
            statement.setObject(parameter++, history.getLotId(), Types.BIGINT);
            statement.setBigDecimal(parameter++, history.getQuantity());
            statement.setObject(parameter++, history.getSerialId(), Types.BIGINT);
            statement.setObject(parameter++, history.getSiteId(), Types.BIGINT);
            statement.setString(parameter++, history.getState());
            statement.setObject(parameter++, history.getToLocationId(), Types.BIGINT);
            statement.setObject(parameter++, history.getToLotId(), Types.BIGINT);
            statement.setObject(parameter++, history.getToSiteId(), Types.BIGINT);
            statement.setObject(parameter++, history.getToWarehouseId(), Types.BIGINT);
            statement.setObject(parameter++, history.getTransactionId(), Types.BIGINT);
            statement.setObject(parameter++, history.getWarehouseId(), Types.BIGINT);
            statement.setObject(parameter++, history.getTransformationId(), Types.BIGINT);
            statement.setString(parameter++, history.getTransformationType());
            statement.setString(parameter++, history.getRelationType());
            statement.setObject(parameter++, history.getRelatedSerialId(), Types.BIGINT);
            statement.setString(parameter++, history.getReferenceCode());
            statement.setString(parameter++, history.getReason());
            statement.setString(parameter++, context.getRequester());
            statement.setString(parameter++, context.getRequester());
        });
    }

    /**
     * Khoa logic cac serial theo thu tu tang dan trong mot lan round-trip.
     * Day la PostgreSQL advisory transaction lock, khong phai JPA PESSIMISTIC_WRITE.
     */
    public void lockSerialIds(RequestContext context, Set<Long> serialIds) {
        if (serialIds.isEmpty()) {
            return;
        }
        requireTransaction();
        setTenant(context);
        Connection connection = DataSourceUtils.getConnection(dataSource);
        String sql = """
                SELECT pg_advisory_xact_lock(
                    hashtextextended(?::text || ':' || serial_id::text, 0))
                FROM unnest(CAST(? AS bigint[])) serial_id
                ORDER BY serial_id
                """;
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setObject(1, context.getCompanyId(), Types.BIGINT);
            statement.setArray(2, connection.createArrayOf(
                    "bigint", serialIds.stream().sorted().toArray(Long[]::new)));
            statement.executeQuery();
        } catch (SQLException exception) {
            throw new DataAccessResourceFailureException(
                    resolveMessage(ValidationCode.serial_validate_inventory_read_failed), exception);
        } finally {
            DataSourceUtils.releaseConnection(connection, dataSource);
        }
    }

    /**
     * Doi chieu lai toan bo reservation sau khi caller da khoa tap serial.
     * Mot query kiem tra master, ton hien tai, vi tri va reservation DRAFT khac.
     */
    public boolean areOutboundReservationsAvailable(
            RequestContext context,
            List<SerialTransaction> reservations
    ) {
        if (reservations.isEmpty()) {
            return true;
        }
        requireTransaction();
        setTenant(context);
        Connection connection = DataSourceUtils.getConnection(dataSource);
        String values = String.join(", ", java.util.Collections.nCopies(
                reservations.size(), "(?, ?, ?, ?, ?, ?)"));
        String sql = """
                WITH requested(serial_id, item_id, lot_id, site_id, warehouse_id, location_id) AS (
                    VALUES %s
                )
                SELECT COUNT(*)
                FROM requested
                JOIN %s.serial master
                  ON master.company_id = ?
                 AND master.id = requested.serial_id
                 AND master.state = ?
                JOIN %s.serial_inventory inventory
                  ON inventory.company_id = master.company_id
                 AND inventory.serial_id = master.id
                 AND inventory.item_id = requested.item_id
                 AND inventory.lot_id IS NOT DISTINCT FROM requested.lot_id
                 AND inventory.site_id IS NOT DISTINCT FROM requested.site_id
                 AND inventory.warehouse_id IS NOT DISTINCT FROM requested.warehouse_id
                 AND inventory.location_id IS NOT DISTINCT FROM requested.location_id
                 AND inventory.state = ?
                 AND inventory.quantity = 1
                WHERE NOT EXISTS (
                    SELECT 1
                    FROM %s.serial_transaction draft
                    WHERE draft.company_id = master.company_id
                      AND draft.serial_id = master.id
                      AND draft.state = ?
                )
                """.formatted(values, dbSchema, dbSchema, dbSchema);
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            int parameter = 1;
            for (SerialTransaction reservation : reservations) {
                statement.setObject(parameter++, reservation.getSerialId(), Types.BIGINT);
                statement.setObject(parameter++, reservation.getItemId(), Types.BIGINT);
                statement.setObject(parameter++, reservation.getLotId(), Types.BIGINT);
                statement.setObject(parameter++, reservation.getSiteId(), Types.BIGINT);
                statement.setObject(parameter++, reservation.getWarehouseId(), Types.BIGINT);
                statement.setObject(parameter++, reservation.getLocationId(), Types.BIGINT);
            }
            statement.setObject(parameter++, context.getCompanyId(), Types.BIGINT);
            statement.setString(parameter++, ApplicationConstants.SerialState.ACTIVE.getValue());
            statement.setString(parameter++, ApplicationConstants.SerialInventoryState.AVAILABLE.getValue());
            statement.setString(parameter, ApplicationConstants.SerialState.DRAFT.getValue());
            try (ResultSet resultSet = statement.executeQuery()) {
                return resultSet.next() && resultSet.getLong(1) == reservations.size();
            }
        } catch (SQLException exception) {
            throw new DataAccessResourceFailureException(
                    resolveMessage(ValidationCode.serial_validate_inventory_read_failed), exception);
        } finally {
            DataSourceUtils.releaseConnection(connection, dataSource);
        }
    }

    /**
     * Khoa reference cua lan doi/tach/gop va kiem tra retry trong cung transaction.
     * Reference chi duoc gan cho mot transformation ID cua cung company va type.
     */
    public boolean transformationReferenceExists(
            RequestContext context,
            String transformationType,
            String normalizedReference
    ) {
        requireTransaction();
        setTenant(context);
        Connection connection = DataSourceUtils.getConnection(dataSource);
        String lockSql = """
                SELECT pg_advisory_xact_lock(hashtextextended(
                    ?::text || ':' || ? || ':' || ?, 0))
                """;
        String existsSql = """
                SELECT EXISTS (
                    SELECT 1
                    FROM %s.serial_transaction existing
                    WHERE existing.company_id = ?
                      AND existing.transformation_type = ?
                      AND UPPER(BTRIM(existing.reference_code)) = ?
                      AND existing.transformation_id IS NOT NULL
                )
                """.formatted(dbSchema);
        try (PreparedStatement lock = connection.prepareStatement(lockSql);
             PreparedStatement exists = connection.prepareStatement(existsSql)) {
            lock.setObject(1, context.getCompanyId(), Types.BIGINT);
            lock.setString(2, transformationType);
            lock.setString(3, normalizedReference);
            lock.executeQuery();

            exists.setObject(1, context.getCompanyId(), Types.BIGINT);
            exists.setString(2, transformationType);
            exists.setString(3, normalizedReference);
            try (ResultSet resultSet = exists.executeQuery()) {
                return resultSet.next() && resultSet.getBoolean(1);
            }
        } catch (SQLException exception) {
            throw new DataAccessResourceFailureException(
                    resolveMessage(ValidationCode.serial_validate_inventory_read_failed), exception);
        } finally {
            DataSourceUtils.releaseConnection(connection, dataSource);
        }
    }

    /** Khoa va doi chieu namespace ma truoc khi insert/update ca batch. */
    private void guardSerialCodeNamespace(RequestContext context, List<Serial> serials) {
        Set<String> codes = normalizedCodes(serials);
        lockSerialCodes(context, codes);
        validateSerialCodeNamespace(context, serials, codes);
    }

    /** Khoa toan bo ma cua mot batch theo cung thu tu de tranh deadlock cheo namespace. */
    private void lockSerialCodes(RequestContext context, Set<String> codes) {
        if (codes.isEmpty()) {
            return;
        }
        requireTransaction();
        setTenant(context);
        Connection connection = DataSourceUtils.getConnection(dataSource);
        String sql = """
                SELECT pg_advisory_xact_lock(
                    hashtextextended(?::text || ':' || code, 0))
                FROM unnest(CAST(? AS text[])) code
                ORDER BY code
                """;
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setObject(1, context.getCompanyId(), Types.BIGINT);
            statement.setArray(2, connection.createArrayOf(
                    "text", codes.stream().sorted().toArray(String[]::new)));
            statement.executeQuery();
        } catch (SQLException exception) {
            throw new DataAccessResourceFailureException(
                    resolveMessage(ValidationCode.serial_validate_inventory_read_failed), exception);
        } finally {
            DataSourceUtils.releaseConnection(connection, dataSource);
        }
    }

    /** Kiem tra trung cheo serialCode/supplierSerialCode sau khi da khoa ma. */
    private void validateSerialCodeNamespace(
            RequestContext context,
            List<Serial> serials,
            Set<String> codes
    ) {
        if (codes.isEmpty()) {
            return;
        }
        validateBatchCodeOwnership(serials);
        Set<Long> serialIds = serials.stream()
                .map(Serial::getId)
                .filter(Objects::nonNull)
                .collect(java.util.stream.Collectors.toSet());
        requireTransaction();
        setTenant(context);
        Connection connection = DataSourceUtils.getConnection(dataSource);
        String sql = """
                SELECT EXISTS (
                    SELECT 1
                    FROM %s.serial existing
                    WHERE existing.company_id = ?
                      AND NOT (existing.id = ANY(CAST(? AS bigint[])))
                      AND (
                          UPPER(BTRIM(existing.serial_code)) = ANY(CAST(? AS text[]))
                          OR UPPER(BTRIM(existing.supplier_serial_code)) = ANY(CAST(? AS text[]))
                      )
                )
                """.formatted(dbSchema);
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            String[] requestedCodes = codes.toArray(String[]::new);
            statement.setObject(1, context.getCompanyId(), Types.BIGINT);
            statement.setArray(2, connection.createArrayOf(
                    "bigint", serialIds.stream().sorted().toArray(Long[]::new)));
            statement.setArray(3, connection.createArrayOf("text", requestedCodes));
            statement.setArray(4, connection.createArrayOf("text", requestedCodes));
            try (ResultSet resultSet = statement.executeQuery()) {
                if (resultSet.next() && resultSet.getBoolean(1)) {
                    throw namespaceConflict();
                }
            }
        } catch (SQLException exception) {
            throw new DataAccessResourceFailureException(
                    resolveMessage(ValidationCode.serial_validate_inventory_read_failed), exception);
        } finally {
            DataSourceUtils.releaseConnection(connection, dataSource);
        }
    }

    private void validateBatchCodeOwnership(List<Serial> serials) {
        Map<String, Object> ownerByCode = new HashMap<>();
        for (Serial serial : serials) {
            Object owner = serial.getId() != null ? serial.getId() : serial;
            registerCodeOwner(ownerByCode, owner, serial.getSerialCode());
            registerCodeOwner(ownerByCode, owner, serial.getSupplierSerialCode());
        }
    }

    private void registerCodeOwner(
            Map<String, Object> ownerByCode,
            Object owner,
            String rawCode
    ) {
        if (rawCode == null || rawCode.isBlank()) {
            return;
        }
        String code = rawCode.trim().toUpperCase(Locale.ROOT);
        Object previous = ownerByCode.putIfAbsent(code, owner);
        if (previous != null && !Objects.equals(previous, owner)) {
            throw namespaceConflict();
        }
    }

    private Set<String> normalizedCodes(List<Serial> serials) {
        Set<String> codes = new LinkedHashSet<>();
        for (Serial serial : serials) {
            addNormalizedCode(codes, serial.getSerialCode());
            addNormalizedCode(codes, serial.getSupplierSerialCode());
        }
        return codes;
    }

    private void addNormalizedCode(Set<String> codes, String rawCode) {
        if (rawCode != null && !rawCode.isBlank()) {
            codes.add(rawCode.trim().toUpperCase(Locale.ROOT));
        }
    }

    private DataIntegrityViolationException namespaceConflict() {
        return new DataIntegrityViolationException(
                resolveMessage(ValidationCode.serial_validate_namespace_ambiguous));
    }

    private void bind(
            PreparedStatement statement,
            Long companyId,
            SerialInventory inventory
    ) throws SQLException {
        int parameter = 1;
        statement.setObject(parameter++, companyId, Types.BIGINT);
        statement.setObject(parameter++, inventory.getId(), Types.BIGINT);
        statement.setObject(parameter++, inventory.getSerialId(), Types.BIGINT);
        statement.setObject(parameter++, inventory.getItemId(), Types.BIGINT);
        statement.setObject(parameter++, inventory.getLotId(), Types.BIGINT);
        statement.setObject(parameter++, inventory.getSiteId(), Types.BIGINT);
        statement.setObject(parameter++, inventory.getWarehouseId(), Types.BIGINT);
        statement.setObject(parameter++, inventory.getLocationId(), Types.BIGINT);
        statement.setString(parameter++, ApplicationConstants.SerialInventoryState.AVAILABLE.getValue());
    }

    private int countAffected(int[] results) {
        int affected = 0;
        for (int result : results) {
            if (result == Statement.SUCCESS_NO_INFO) {
                affected++;
            } else if (result > 0) {
                affected += result;
            }
        }
        return affected;
    }

    private <T> void executeBatch(
            RequestContext context,
            String sql,
            List<T> rows,
            SerialStatementBinder<T> binder
    ) {
        requireTransaction();
        setTenant(context);
        Connection connection = DataSourceUtils.getConnection(dataSource);
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            for (T row : rows) {
                binder.bind(statement, row);
                statement.addBatch();
            }
            statement.executeBatch();
        } catch (SQLException exception) {
            if (isUniqueViolation(exception)) {
                throw new org.springframework.dao.DataIntegrityViolationException(
                        resolveMessage(ValidationCode.serial_validate_persistence_duplicate), exception);
            }
            throw new DataAccessResourceFailureException(
                    resolveMessage(ValidationCode.serial_validate_persistence_write_failed), exception);
        } finally {
            DataSourceUtils.releaseConnection(connection, dataSource);
        }
    }

    private <T> int executeCountedBatch(
            RequestContext context,
            String sql,
            List<T> rows,
            SerialStatementBinder<T> binder
    ) {
        if (rows.isEmpty()) {
            return 0;
        }
        requireTransaction();
        setTenant(context);
        Connection connection = DataSourceUtils.getConnection(dataSource);
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            for (T row : rows) {
                binder.bind(statement, row);
                statement.addBatch();
            }
            return countAffected(statement.executeBatch());
        } catch (SQLException exception) {
            if (isUniqueViolation(exception)) {
                throw new org.springframework.dao.DataIntegrityViolationException(
                        resolveMessage(ValidationCode.serial_validate_persistence_duplicate), exception);
            }
            throw new DataAccessResourceFailureException(
                    resolveMessage(ValidationCode.serial_validate_persistence_update_failed), exception);
        } finally {
            DataSourceUtils.releaseConnection(connection, dataSource);
        }
    }

    private boolean isUniqueViolation(SQLException exception) {
        SQLException current = exception;
        while (current != null) {
            if ("23505".equals(current.getSQLState())) {
                return true;
            }
            current = current.getNextException();
        }
        return false;
    }

    private void requireTransaction() {
        if (!TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException(resolveMessage(ValidationCode.serial_validate_transaction_required));
        }
    }

    private void setTenant(RequestContext context) {
        try {
            tenantManager.setCurrentTenant(context.getCompanyId().toString());
        } catch (Exception exception) {
            throw new IllegalStateException(
                    resolveMessage(ValidationCode.serial_validate_datasource_unavailable), exception);
        }
    }
}
