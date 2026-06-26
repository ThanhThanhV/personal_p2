package com.xdp.inv.repository.custom;

import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.dto.ItemWarehouseHistoryDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.DateUtils;
import com.xdp.scm_inv.sdk.utils.StringUtils;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.sql.*;
import java.util.List;
import java.util.Optional;

@Service
@RequiredArgsConstructor
@Slf4j
@FieldDefaults(level = AccessLevel.PRIVATE)
public class ItemWarehouseHistoryCustomRepo extends AbstractSqlProvider {

    public String getName() {
        return ItemWarehouseHistoryCustomRepo.class.getSimpleName();
    }

    @Override
    public StringBuilder getInsertSql() {
        StringBuilder sql = new StringBuilder();
        String textSymbol = "(" + StringUtils.generateSymbolByQuantity(35, "?") + ")";
        sql.append("INSERT INTO {db_schema}.item_warehouse_history( \n");
        sql.append("company_id, create_by, create_date, modified_date, status, update_by, version, \n");
        sql.append("id, item_warehouse_id, warehouse_id, location_id, location_type, site_id, item_id, \n");
        sql.append("warehouse_code, location_code, site_code, item_code, inv_header_id, \n");
        sql.append("inv_transaction_id, lot_transaction_id, trans_date, \n");
        sql.append("unit, quantity, available, on_hand, allocated, allocated_so, allocated_gi, \n");
        sql.append("type, cancelled, week, action, command, old_data) \n");
        sql.append("VALUES ").append(textSymbol).append(" \n");

        return new StringBuilder(sql.toString().replace("{db_schema}", getDBSchema()));
    }

    @Override
    public StringBuilder getUpdateSql() {
        String sql = """
                UPDATE {db_schema}.item_warehouse_history SET \s
                update_by = ?, modified_date = ?, version = ?, status = ?, \s
                item_warehouse_id = ?, warehouse_id = ?, location_id = ?, location_type = ?, site_id = ?, item_id = ?, \s
                warehouse_code = ?, location_code = ?, site_code = ?, item_code = ?, \s
                inv_header_id = ?, inv_transaction_id = ?, lot_transaction_id = ?, trans_date = ?, \s
                unit = ?, quantity = ?, available = ?, on_hand = ?, \s
                allocated = ?, allocated_so = ?, allocated_gi = ?, \s
                type = ?, cancelled = ?, action = ?, command = ?, old_data = ? \s
                WHERE company_id = ? AND id = ? \s
                """;

        return new StringBuilder(sql.replace("{db_schema}", getDBSchema()));
    }

    @Override
    public StringBuilder getDeleteSql() {
        String sql = "DELETE FROM {db_schema}.item_warehouse_history WHERE company_id = ? AND id = ?";
        return new StringBuilder(sql.replace("{db_schema}", getDBSchema()));
    }

    @Override
    public StringBuilder getDeleteOtherSql() {
        return null;
    }

    public void processSaveAll(Connection connection, RequestContext context, List<ItemWarehouseHistoryDTO> records) {
        XDPBaseBatchSaver.processSaveAll(
                connection,
                context,
                records,
                getName(),
                this,
                this::insertPrePared,
                this::updatePrePared,
                ItemWarehouseHistoryDTO::isNew, // Kiem tra dieu kien tao moi
                record -> record.setId(Optional.ofNullable(record.getId()).orElse(snowflakeId.nextId()))  // Bo sung them cua Insert neu chua co ID tu tao ID
        );
    }

    private void insertPrePared(PreparedStatement preparedStatement, RequestContext context, ItemWarehouseHistoryDTO dto) throws SQLException {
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
        preparedStatement.setObject(9, dto.getItemWarehouseId());
        preparedStatement.setObject(10, dto.getWarehouseCode());
        preparedStatement.setObject(11, dto.getLocationCode());
        preparedStatement.setObject(12, dto.getLocationType());
        preparedStatement.setObject(13, dto.getSiteCode());
        preparedStatement.setObject(14, dto.getItemCode());
        preparedStatement.setObject(15, dto.getWarehouseCode());
        preparedStatement.setObject(16, dto.getLocationCode());
        preparedStatement.setObject(17, dto.getSiteCode());
        preparedStatement.setObject(18, dto.getItemCode());
        preparedStatement.setObject(19, dto.getInvHeaderId());
        preparedStatement.setObject(20, dto.getInvTransactionId());
        preparedStatement.setObject(21, dto.getLotTransactionId());
        preparedStatement.setObject(22, DateUtils.toTimestamp(dto.getTransDate()));
        preparedStatement.setObject(23, dto.getUnit());
        preparedStatement.setObject(24, dto.getQuantity());
        preparedStatement.setObject(25, dto.getAvailable());
        preparedStatement.setObject(26, dto.getOnHand());
        preparedStatement.setObject(27, dto.getAllocated());
        preparedStatement.setObject(28, dto.getAllocatedSo());
        preparedStatement.setObject(29, dto.getAllocatedGi());
        preparedStatement.setObject(30, dto.getType());
        preparedStatement.setObject(31, dto.getCancelled());
        preparedStatement.setObject(32, Optional.ofNullable(dto.getWeek()).orElse(DateUtils.getWeekCurrent()));
        preparedStatement.setObject(33, dto.getAction());
        preparedStatement.setObject(34, dto.getCommand());
        preparedStatement.setObject(35, toJson(dto.getOldData()));
    }

    private void updatePrePared(PreparedStatement preparedStatement, RequestContext context, ItemWarehouseHistoryDTO dto) throws SQLException {
        Timestamp now = new Timestamp(System.currentTimeMillis());

        preparedStatement.setObject(1, context.getRequester());
        preparedStatement.setObject(2, now, Types.TIMESTAMP);
        preparedStatement.setObject(3, Optional.ofNullable(dto.getVersion()).orElse(0L) + 1);
        preparedStatement.setObject(4, dto.getStatus());
        preparedStatement.setObject(5, dto.getItemWarehouseId());
        preparedStatement.setObject(6, dto.getWarehouseCode());
        preparedStatement.setObject(7, dto.getLocationCode());
        preparedStatement.setObject(8, dto.getLocationType());
        preparedStatement.setObject(9, dto.getSiteCode());
        preparedStatement.setObject(10, dto.getItemCode());
        preparedStatement.setObject(11, dto.getWarehouseCode());
        preparedStatement.setObject(12, dto.getLocationCode());
        preparedStatement.setObject(13, dto.getSiteCode());
        preparedStatement.setObject(14, dto.getItemCode());
        preparedStatement.setObject(15, dto.getInvHeaderId());
        preparedStatement.setObject(16, dto.getInvTransactionId());
        preparedStatement.setObject(17, dto.getLotTransactionId());
        preparedStatement.setObject(18, DateUtils.toTimestamp(dto.getTransDate()));
        preparedStatement.setObject(19, dto.getUnit());
        preparedStatement.setObject(20, dto.getQuantity());
        preparedStatement.setObject(21, dto.getAvailable());
        preparedStatement.setObject(22, dto.getOnHand());
        preparedStatement.setObject(23, dto.getAllocated());
        preparedStatement.setObject(24, dto.getAllocatedSo());
        preparedStatement.setObject(25, dto.getAllocatedGi());
        preparedStatement.setObject(26, dto.getType());
        preparedStatement.setObject(27, dto.getCancelled());
        preparedStatement.setObject(28, dto.getAction());
        preparedStatement.setObject(29, dto.getCommand());
        preparedStatement.setObject(30, toJson(dto.getOldData()));
        preparedStatement.setObject(31, context.getCompanyId());
        preparedStatement.setObject(32, dto.getId());
    }

}
