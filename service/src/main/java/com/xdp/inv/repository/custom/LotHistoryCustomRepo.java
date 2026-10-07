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
        sql.append("id, inv_header_id, inv_transaction_id, lot_id, item_id, site_id, warehouse_id, location_id, location_type, \n");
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
                inv_header_id = ?, inv_transaction_id = ?, lot_id = ?, item_id = ?, site_id = ?, \s
                warehouse_id = ?, location_id = ?, location_type = ?, \s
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

        JdbcParameterBinder.bind(preparedStatement,
                context.getCompanyId(),
                Optional.ofNullable(dto.getCreateBy()).orElse(context.getRequester()),
                JdbcParameterBinder.typed(createdAt, Types.TIMESTAMP),
                JdbcParameterBinder.typed(updatedAt, Types.TIMESTAMP),
                Optional.ofNullable(dto.getStatus()).orElse(ApplicationConstants.STATE_ACTIVE),
                Optional.ofNullable(dto.getUpdateBy()).orElse(context.getRequester()),
                0,
                dto.getId(),
                dto.getInvHeaderId(),
                dto.getInvTransactionId(),
                dto.getLotId(),
                dto.getItemId(),
                dto.getSiteId(),
                dto.getWarehouseId(),
                dto.getLocationId(),
                DbSanitizer.clean(dto.getLocationType()),
                DateUtils.toTimestamp(dto.getTransDate()),
                DbSanitizer.clean(dto.getTransCode()),
                DbSanitizer.clean(dto.getTransType()),
                Optional.ofNullable(dto.getWeek()).orElse(DateUtils.getWeekCurrent()),
                DbSanitizer.clean(dto.getAction()),
                DbSanitizer.clean(dto.getCommand()),
                DbSanitizer.clean(dto.getType()),
                DbSanitizer.clean(dto.getDescription()),
                dto.getParentId(),
                DbSanitizer.clean(dto.getParentType()),
                dto.getQuantity(),
                dto.getAvailable(),
                DbSanitizer.clean(dto.getTransactionRef()),
                DbSanitizer.clean(dto.getUnit()),
                dto.getUnitCost(),
                dto.getTotalAmount(),
                toJson(dto.getOldData()));
    }

    private void updatePrePared(PreparedStatement preparedStatement, RequestContext context, LotHistoryDTO dto) throws SQLException {
        Timestamp now = new Timestamp(System.currentTimeMillis());

        JdbcParameterBinder.bind(preparedStatement,
                context.getRequester(),
                JdbcParameterBinder.typed(now, Types.TIMESTAMP),
                Optional.ofNullable(dto.getVersion()).orElse(0L) + 1,
                dto.getStatus(),
                dto.getInvHeaderId(),
                dto.getInvTransactionId(),
                dto.getLotId(),
                dto.getItemId(),
                dto.getSiteId(),
                dto.getWarehouseId(),
                dto.getLocationId(),
                DbSanitizer.clean(dto.getLocationType()),
                DateUtils.toTimestamp(dto.getTransDate()),
                DbSanitizer.clean(dto.getTransCode()),
                DbSanitizer.clean(dto.getTransType()),
                DbSanitizer.clean(dto.getAction()),
                DbSanitizer.clean(dto.getCommand()),
                DbSanitizer.clean(dto.getType()),
                DbSanitizer.clean(dto.getDescription()),
                dto.getParentId(),
                DbSanitizer.clean(dto.getParentType()),
                dto.getQuantity(),
                dto.getAvailable(),
                DbSanitizer.clean(dto.getTransactionRef()),
                DbSanitizer.clean(dto.getUnit()),
                dto.getUnitCost(),
                dto.getTotalAmount(),
                toJson(dto.getOldData()),
                context.getCompanyId(),
                dto.getId());
    }

}
