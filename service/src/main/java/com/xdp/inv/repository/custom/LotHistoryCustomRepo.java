package com.xdp.inv.repository.custom;

import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.dto.LotHistoryDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.DateUtils;
import com.xdp.scm_inv.sdk.utils.DbSanitizer;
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
        String textSymbol = "(" + StringUtils.generateSymbolByQuantity(33, "?") + ")";
        sql.append("INSERT INTO {db_schema}.lot_history( \n");
        sql.append("company_id, create_by, create_date, modified_date, status, update_by, version, \n");
        sql.append("id, inv_header_id, inv_transaction_id, lot_code, item_code, site_code, warehouse_code, location_code, location_type, \n");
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
                inv_header_id = ?, inv_transaction_id = ?, lot_code = ?, item_code = ?, site_code = ?, \s
                warehouse_code = ?, location_code = ?, location_type = ?, \s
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
        preparedStatement.setObject(11, DbSanitizer.clean(dto.getLotCode()));
        preparedStatement.setObject(12, DbSanitizer.clean(dto.getItemCode()));
        preparedStatement.setObject(13, DbSanitizer.clean(dto.getSiteCode()));
        preparedStatement.setObject(14, DbSanitizer.clean(dto.getWarehouseCode()));
        preparedStatement.setObject(15, DbSanitizer.clean(dto.getLocationCode()));
        preparedStatement.setObject(16, DbSanitizer.clean(dto.getLocationType()));
        preparedStatement.setObject(17, DateUtils.toTimestamp(dto.getTransDate()));
        preparedStatement.setObject(18, DbSanitizer.clean(dto.getTransCode()));
        preparedStatement.setObject(19, DbSanitizer.clean(dto.getTransType()));
        preparedStatement.setObject(20, Optional.ofNullable(dto.getWeek()).orElse(DateUtils.getWeekCurrent()));
        preparedStatement.setObject(21, DbSanitizer.clean(dto.getAction()));
        preparedStatement.setObject(22, DbSanitizer.clean(dto.getCommand()));
        preparedStatement.setObject(23, DbSanitizer.clean(dto.getType()));
        preparedStatement.setObject(24, DbSanitizer.clean(dto.getDescription()));
        preparedStatement.setObject(25, dto.getParentId());
        preparedStatement.setObject(26, DbSanitizer.clean(dto.getParentType()));
        preparedStatement.setObject(27, dto.getQuantity());
        preparedStatement.setObject(28, dto.getAvailable());
        preparedStatement.setObject(29, DbSanitizer.clean(dto.getTransactionRef()));
        preparedStatement.setObject(30, DbSanitizer.clean(dto.getUnit()));
        preparedStatement.setObject(31, dto.getUnitCost());
        preparedStatement.setObject(32, dto.getTotalAmount());
        preparedStatement.setObject(33, toJson(dto.getOldData()));
    }

    private void updatePrePared(PreparedStatement preparedStatement, RequestContext context, LotHistoryDTO dto) throws SQLException {
        Timestamp now = new Timestamp(System.currentTimeMillis());

        preparedStatement.setObject(1, context.getRequester());
        preparedStatement.setObject(2, now, Types.TIMESTAMP);
        preparedStatement.setObject(3, Optional.ofNullable(dto.getVersion()).orElse(0L) + 1);
        preparedStatement.setObject(4, dto.getStatus());
        preparedStatement.setObject(5, dto.getInvHeaderId());
        preparedStatement.setObject(6, dto.getInvTransactionId());
        preparedStatement.setObject(7, DbSanitizer.clean(dto.getLotCode()));
        preparedStatement.setObject(8, DbSanitizer.clean(dto.getItemCode()));
        preparedStatement.setObject(9, DbSanitizer.clean(dto.getSiteCode()));
        preparedStatement.setObject(10, DbSanitizer.clean(dto.getWarehouseCode()));
        preparedStatement.setObject(11, DbSanitizer.clean(dto.getLocationCode()));
        preparedStatement.setObject(12, DbSanitizer.clean(dto.getLocationType()));
        preparedStatement.setObject(13, DateUtils.toTimestamp(dto.getTransDate()));
        preparedStatement.setObject(14, DbSanitizer.clean(dto.getTransCode()));
        preparedStatement.setObject(15, DbSanitizer.clean(dto.getTransType()));
        preparedStatement.setObject(16, DbSanitizer.clean(dto.getAction()));
        preparedStatement.setObject(17, DbSanitizer.clean(dto.getCommand()));
        preparedStatement.setObject(18, DbSanitizer.clean(dto.getType()));
        preparedStatement.setObject(19, DbSanitizer.clean(dto.getDescription()));
        preparedStatement.setObject(20, dto.getParentId());
        preparedStatement.setObject(21, DbSanitizer.clean(dto.getParentType()));
        preparedStatement.setObject(22, dto.getQuantity());
        preparedStatement.setObject(23, dto.getAvailable());
        preparedStatement.setObject(24, DbSanitizer.clean(dto.getTransactionRef()));
        preparedStatement.setObject(25, DbSanitizer.clean(dto.getUnit()));
        preparedStatement.setObject(26, dto.getUnitCost());
        preparedStatement.setObject(27, dto.getTotalAmount());
        preparedStatement.setObject(28, toJson(dto.getOldData()));
        preparedStatement.setObject(29, context.getCompanyId());
        preparedStatement.setObject(30, dto.getId());
    }

}
