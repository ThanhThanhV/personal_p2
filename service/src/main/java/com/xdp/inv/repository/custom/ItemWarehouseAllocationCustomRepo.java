package com.xdp.inv.repository.custom;

import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.dto.ItemWarehouseAllocationDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.DbSanitizer;
import com.xdp.scm_inv.sdk.utils.StringUtils;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.sql.*;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

@Service
@RequiredArgsConstructor
@Slf4j
@FieldDefaults(level = AccessLevel.PRIVATE)
public class ItemWarehouseAllocationCustomRepo extends AbstractSqlProvider {

    public String getName() {
        return ItemWarehouseAllocationCustomRepo.class.getSimpleName();
    }

    @Override
    public StringBuilder getInsertSql() {
        StringBuilder sql = new StringBuilder();
        String textSymbol = "(" + StringUtils.generateSymbolByQuantity(22, "?") + ")";
        sql.append("INSERT INTO {db_schema}.item_warehouse_allocation( \n");
        sql.append("company_id, create_by, create_date, modified_date, status, update_by, version, \n");
        sql.append("id, ref_id, item_warehouse_id, warehouse_id, location_id, location_type, site_id, item_id, \n");
        sql.append("type, header_id, transaction_id, reserved_quantity, executed_quantity, remaining_quantity, state) \n");
        sql.append("VALUES ").append(textSymbol).append(" \n");

        return new StringBuilder(sql.toString().replace("{db_schema}", getDBSchema()));
    }

    @Override
    public StringBuilder getUpdateSql() {
        String sql = """
                UPDATE {db_schema}.item_warehouse_allocation SET \s
                update_by = ?, modified_date = ?, version = ?, status = ?, \s
                ref_id = ?, item_warehouse_id = ?, warehouse_id = ?, location_id = ?, \s
                location_type = ?, site_id = ?, item_id = ?, \s
                type = ?, header_id = ?, transaction_id = ?, reserved_quantity = ?, \s
                executed_quantity = ?, remaining_quantity = ?, state = ? \s
                WHERE company_id = ? AND id = ? \s
                """;

        return new StringBuilder(sql.replace("{db_schema}", getDBSchema()));
    }

    @Override
    public StringBuilder getDeleteSql() {
        String sql = "DELETE FROM {db_schema}.item_warehouse_allocation WHERE company_id = ? AND id = ?";
        return new StringBuilder(sql.replace("{db_schema}", getDBSchema()));
    }

    @Override
    public StringBuilder getDeleteOtherSql() {
        return null;
    }

    public void processSaveAll(Connection connection, RequestContext context, List<ItemWarehouseAllocationDTO> records) {
        XDPBaseBatchSaver.processSaveAll(
                connection,
                context,
                records,
                getName(),
                this,
                this::insertPrePared,
                this::updatePrePared,
                ItemWarehouseAllocationDTO::isNew, // Kiem tra dieu kien tao moi
                record -> record.setId(Optional.ofNullable(record.getId()).orElse(snowflakeId.nextId())) // Bo sung them cua Insert neu chua co ID tu tao ID
        );
    }

    private void insertPrePared(PreparedStatement preparedStatement, RequestContext context, ItemWarehouseAllocationDTO dto) throws SQLException {
        Timestamp createdAt = new Timestamp(System.currentTimeMillis());
        Timestamp updatedAt = new Timestamp(createdAt.getTime() + 1);

        JdbcParameterBinder.bind(preparedStatement,
                context.getCompanyId(),
                Optional.ofNullable(dto.getCreateBy()).orElse(context.getRequester()),
                JdbcParameterBinder.typed(createdAt, Types.TIMESTAMP),
                JdbcParameterBinder.typed(updatedAt, Types.TIMESTAMP),
                Optional.ofNullable(dto.getStatus()).orElse(ApplicationConstants.STATE_ACTIVE),
                Optional.ofNullable(dto.getUpdateBy()).orElse(context.getRequester()),
                0,
                dto.getId(),
                dto.getRefId(),
                dto.getItemWarehouseId(),
                dto.getWarehouseId(),
                dto.getLocationId(),
                DbSanitizer.clean(dto.getLocationType()),
                dto.getSiteId(),
                dto.getItemId(),
                DbSanitizer.clean(dto.getType()),
                dto.getHeaderId(),
                dto.getTransactionId(),
                dto.getReservedQuantity(),
                dto.getExecutedQuantity(),
                dto.getRemainingQuantity(),
                DbSanitizer.clean(dto.getState()));
    }

    private void updatePrePared(PreparedStatement preparedStatement, RequestContext context, ItemWarehouseAllocationDTO dto) throws SQLException {
        Timestamp now = new Timestamp(System.currentTimeMillis());

        JdbcParameterBinder.bind(preparedStatement,
                context.getRequester(),
                JdbcParameterBinder.typed(now, Types.TIMESTAMP),
                Optional.ofNullable(dto.getVersion()).orElse(0L) + 1,
                dto.getStatus(),
                dto.getRefId(),
                dto.getItemWarehouseId(),
                dto.getWarehouseId(),
                dto.getLocationId(),
                DbSanitizer.clean(dto.getLocationType()),
                dto.getSiteId(),
                dto.getItemId(),
                DbSanitizer.clean(dto.getType()),
                dto.getHeaderId(),
                dto.getTransactionId(),
                dto.getReservedQuantity(),
                dto.getExecutedQuantity(),
                dto.getRemainingQuantity(),
                DbSanitizer.clean(dto.getState()),
                context.getCompanyId(),
                dto.getId());
    }

}
