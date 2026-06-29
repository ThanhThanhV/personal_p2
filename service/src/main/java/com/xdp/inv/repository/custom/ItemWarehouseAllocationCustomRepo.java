package com.xdp.inv.repository.custom;

import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.dto.ItemWarehouseAllocationDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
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
        String textSymbol = "(" + StringUtils.generateSymbolByQuantity(26, "?") + ")";
        sql.append("INSERT INTO {db_schema}.item_warehouse_allocation( \n");
        sql.append("company_id, create_by, create_date, modified_date, status, update_by, version, \n");
        sql.append("id, ref_id, item_warehouse_id, warehouse_id, warehouse_code, location_id, location_code, location_type, site_id, site_code, item_id, item_code, \n");
        sql.append("type, header_id, transaction_id, reserved_quantity, executed_quantity, remaining_quantity, state) \n");
        sql.append("VALUES ").append(textSymbol).append(" \n");

        return new StringBuilder(sql.toString().replace("{db_schema}", getDBSchema()));
    }

    @Override
    public StringBuilder getUpdateSql() {
        String sql = """
                UPDATE {db_schema}.item_warehouse_allocation SET \s
                update_by = ?, modified_date = ?, version = ?, status = ?, \s
                ref_id = ?, item_warehouse_id = ?, warehouse_id = ?, warehouse_code = ?, location_id = ?, location_code = ?, \s
                location_type = ?, site_id = ?, site_code = ?, item_id = ?, item_code = ?, \s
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

        preparedStatement.setObject(1, context.getCompanyId());
        preparedStatement.setObject(2, Optional.ofNullable(dto.getCreateBy()).orElse(context.getRequester()));
        preparedStatement.setObject(3, createdAt, Types.TIMESTAMP);
        preparedStatement.setObject(4, updatedAt, Types.TIMESTAMP);
        preparedStatement.setObject(5, Optional.ofNullable(dto.getStatus()).orElse(ApplicationConstants.STATE_ACTIVE));
        preparedStatement.setObject(6, Optional.ofNullable(dto.getUpdateBy()).orElse(context.getRequester()));
        preparedStatement.setObject(7, 0);
        preparedStatement.setObject(8, dto.getId());
        preparedStatement.setObject(9, dto.getRefId());
        preparedStatement.setObject(10, dto.getItemWarehouseId());
        preparedStatement.setObject(11, dto.getWarehouseCode());
        preparedStatement.setObject(12, dto.getWarehouseCode());
        preparedStatement.setObject(13, dto.getLocationCode());
        preparedStatement.setObject(14, dto.getLocationCode());
        preparedStatement.setObject(15, dto.getLocationType());
        preparedStatement.setObject(16, dto.getSiteCode());
        preparedStatement.setObject(17, dto.getSiteCode());
        preparedStatement.setObject(18, dto.getItemCode());
        preparedStatement.setObject(19, dto.getItemCode());
        preparedStatement.setObject(20, dto.getType());
        preparedStatement.setObject(21, dto.getHeaderId());
        preparedStatement.setObject(22, dto.getTransactionId());
        preparedStatement.setObject(23, dto.getReservedQuantity());
        preparedStatement.setObject(24, dto.getExecutedQuantity());
        preparedStatement.setObject(25, dto.getRemainingQuantity());
        preparedStatement.setObject(26, dto.getState());
    }

    private void updatePrePared(PreparedStatement preparedStatement, RequestContext context, ItemWarehouseAllocationDTO dto) throws SQLException {
        Timestamp now = new Timestamp(System.currentTimeMillis());

        preparedStatement.setObject(1, context.getRequester());
        preparedStatement.setObject(2, now, Types.TIMESTAMP);
        preparedStatement.setObject(3, Optional.ofNullable(dto.getVersion()).orElse(0L) + 1);
        preparedStatement.setObject(4, dto.getStatus());
        preparedStatement.setObject(5, dto.getRefId());
        preparedStatement.setObject(6, dto.getItemWarehouseId());
        preparedStatement.setObject(7, dto.getWarehouseCode());
        preparedStatement.setObject(8, dto.getWarehouseCode());
        preparedStatement.setObject(9, dto.getLocationCode());
        preparedStatement.setObject(10, dto.getLocationCode());
        preparedStatement.setObject(11, dto.getLocationType());
        preparedStatement.setObject(12, dto.getSiteCode());
        preparedStatement.setObject(13, dto.getSiteCode());
        preparedStatement.setObject(14, dto.getItemCode());
        preparedStatement.setObject(15, dto.getItemCode());
        preparedStatement.setObject(16, dto.getType());
        preparedStatement.setObject(17, dto.getHeaderId());
        preparedStatement.setObject(18, dto.getTransactionId());
        preparedStatement.setObject(19, dto.getReservedQuantity());
        preparedStatement.setObject(20, dto.getExecutedQuantity());
        preparedStatement.setObject(21, dto.getRemainingQuantity());
        preparedStatement.setObject(22, dto.getState());
        preparedStatement.setObject(23, context.getCompanyId());
        preparedStatement.setObject(24, dto.getId());
    }

}
