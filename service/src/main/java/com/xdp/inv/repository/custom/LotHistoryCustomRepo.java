package com.xdp.inv.repository.custom;

import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.dto.LotHistoryDTO;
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
public class LotHistoryCustomRepo extends AbstractSqlProvider {

    public String getName() {
        return LotHistoryCustomRepo.class.getSimpleName();
    }

    @Override
    public StringBuilder getInsertSql() {
        StringBuilder sql = new StringBuilder();
        String textSymbol = "(" + StringUtils.generateSymbolByQuantity(38, "?") + ")";
        sql.append("INSERT INTO {db_schema}.lot_history( \n");
        sql.append("company_id, create_by, create_date, modified_date, status, update_by, version, \n");
        sql.append("id, inv_header_id, inv_transaction_id, lot_master_id, lot_code, item_id, item_code, site_id, site_code, warehouse_id, warehouse_code, location_id, location_code, location_type, \n");
        sql.append("trans_date, trans_code, trans_type, week, action, command, type, description, \n");
        sql.append("parent_id, parent_type, quantity, available, transaction_ref, unit, unit_cost, total_amount, old_data) \n");
        sql.append("VALUES ").append(textSymbol).append(" \n");

        return new StringBuilder(sql.toString().replace("{db_schema}", getDBSchema()));
    }

    @Override
    public StringBuilder getUpdateSql() {
        String sql = """
                UPDATE {db_schema}.lot_history SET \s
                update_by = ?, modified_date = ?, version = ?, status = ?, \s
                inv_header_id = ?, inv_transaction_id = ?, lot_master_id = ?, lot_code = ?, item_id = ?, item_code = ?, site_id = ?, site_code = ?, \s
                warehouse_id = ?, warehouse_code = ?, location_id = ?, location_code = ?, location_type = ?, \s
                trans_date = ?, trans_code = ?, trans_type = ?, action = ?, command = ?, type = ?, description = ?, \s
                parent_id = ?, parent_type = ?, quantity = ?, available = ?, transaction_ref = ?, \s
                unit = ?, unit_cost = ?, total_amount = ?, old_data = ? \s
                WHERE company_id = ? AND id = ? \s
                """;

        return new StringBuilder(sql.replace("{db_schema}", getDBSchema()));
    }

    @Override
    public StringBuilder getDeleteSql() {
        String sql = "DELETE FROM {db_schema}.lot_history WHERE company_id = ? AND id = ?";
        return new StringBuilder(sql.replace("{db_schema}", getDBSchema()));
    }

    @Override
    public StringBuilder getDeleteOtherSql() {
        return null;
    }

    public void processSaveAll(Connection connection, RequestContext context, List<LotHistoryDTO> records) {
        XDPBaseBatchSaver.processSaveAll(
                connection,
                context,
                records,
                getName(),
                this,
                this::insertPrePared,
                this::updatePrePared,
                LotHistoryDTO::isNew, // Kiem tra dieu kien tao moi
                record -> record.setId(Optional.ofNullable(record.getId()).orElse(snowflakeId.nextId())) // Bo sung them cua Insert neu chua co ID tu tao ID
        );
    }

    private void insertPrePared(PreparedStatement preparedStatement, RequestContext context, LotHistoryDTO dto) throws SQLException {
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
        preparedStatement.setObject(9, dto.getInvHeaderId());
        preparedStatement.setObject(10, dto.getInvTransactionId());
        preparedStatement.setObject(11, dto.getLotMasterId());
        preparedStatement.setObject(12, dto.getLotCode());
        preparedStatement.setObject(13, dto.getItemCode());
        preparedStatement.setObject(14, dto.getItemCode());
        preparedStatement.setObject(15, dto.getSiteCode());
        preparedStatement.setObject(16, dto.getSiteCode());
        preparedStatement.setObject(17, dto.getWarehouseCode());
        preparedStatement.setObject(18, dto.getWarehouseCode());
        preparedStatement.setObject(19, dto.getLocationCode());
        preparedStatement.setObject(20, dto.getLocationCode());
        preparedStatement.setObject(21, dto.getLocationType());
        preparedStatement.setObject(22, DateUtils.toTimestamp(dto.getTransDate()));
        preparedStatement.setObject(23, dto.getTransCode());
        preparedStatement.setObject(24, dto.getTransType());
        preparedStatement.setObject(25, Optional.ofNullable(dto.getWeek()).orElse(DateUtils.getWeekCurrent()));
        preparedStatement.setObject(26, dto.getAction());
        preparedStatement.setObject(27, dto.getCommand());
        preparedStatement.setObject(28, dto.getType());
        preparedStatement.setObject(29, dto.getDescription());
        preparedStatement.setObject(30, dto.getParentId());
        preparedStatement.setObject(31, dto.getParentType());
        preparedStatement.setObject(32, dto.getQuantity());
        preparedStatement.setObject(33, dto.getAvailable());
        preparedStatement.setObject(34, dto.getTransactionRef());
        preparedStatement.setObject(35, dto.getUnit());
        preparedStatement.setObject(36, dto.getUnitCost());
        preparedStatement.setObject(37, dto.getTotalAmount());
        preparedStatement.setObject(38, toJson(dto.getOldData()));
    }

    private void updatePrePared(PreparedStatement preparedStatement, RequestContext context, LotHistoryDTO dto) throws SQLException {
        Timestamp now = new Timestamp(System.currentTimeMillis());

        preparedStatement.setObject(1, context.getRequester());
        preparedStatement.setObject(2, now, Types.TIMESTAMP);
        preparedStatement.setObject(3, Optional.ofNullable(dto.getVersion()).orElse(0L) + 1);
        preparedStatement.setObject(4, dto.getStatus());
        preparedStatement.setObject(5, dto.getInvHeaderId());
        preparedStatement.setObject(6, dto.getInvTransactionId());
        preparedStatement.setObject(7, dto.getLotMasterId());
        preparedStatement.setObject(8, dto.getLotCode());
        preparedStatement.setObject(9, dto.getItemCode());
        preparedStatement.setObject(10, dto.getItemCode());
        preparedStatement.setObject(11, dto.getSiteCode());
        preparedStatement.setObject(12, dto.getSiteCode());
        preparedStatement.setObject(13, dto.getWarehouseCode());
        preparedStatement.setObject(14, dto.getWarehouseCode());
        preparedStatement.setObject(15, dto.getLocationCode());
        preparedStatement.setObject(16, dto.getLocationCode());
        preparedStatement.setObject(17, dto.getLocationType());
        preparedStatement.setObject(18, DateUtils.toTimestamp(dto.getTransDate()));
        preparedStatement.setObject(19, dto.getTransCode());
        preparedStatement.setObject(20, dto.getTransType());
        preparedStatement.setObject(21, dto.getAction());
        preparedStatement.setObject(22, dto.getCommand());
        preparedStatement.setObject(23, dto.getType());
        preparedStatement.setObject(24, dto.getDescription());
        preparedStatement.setObject(25, dto.getParentId());
        preparedStatement.setObject(26, dto.getParentType());
        preparedStatement.setObject(27, dto.getQuantity());
        preparedStatement.setObject(28, dto.getAvailable());
        preparedStatement.setObject(29, dto.getTransactionRef());
        preparedStatement.setObject(30, dto.getUnit());
        preparedStatement.setObject(31, dto.getUnitCost());
        preparedStatement.setObject(32, dto.getTotalAmount());
        preparedStatement.setObject(33, toJson(dto.getOldData()));
        preparedStatement.setObject(34, context.getCompanyId());
        preparedStatement.setObject(35, dto.getId());
    }

}
