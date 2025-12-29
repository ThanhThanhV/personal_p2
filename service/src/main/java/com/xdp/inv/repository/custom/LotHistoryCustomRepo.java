package com.xdp.inv.repository.custom;

import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.dto.LotHistoryDTO;
import com.xdp.scm_inv.sdk.utils.DateUtils;
import com.xdp.scm_inv.sdk.utils.StringUtils;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.sql.*;
import java.util.Date;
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
        String textSymbol = "(" + StringUtils.generateSymbolByQuantity(29, "?") + ")";
        sql.append("INSERT INTO {db_schema}.lot_history( \n");
        sql.append("company_id, create_by, create_date, modified_date, status, update_by, version, \n");
        sql.append("id, inv_header_id, inv_transaction_id, lot_master_id, item_id, \n");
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
                inv_header_id = ?, inv_transaction_id = ?, lot_master_id = ?, item_id = ?, \s
                trans_date = ?, trans_code = ?, trans_type = ?, action = ?, command = ?, type = ?, description = ?, \s
                parent_id = ?, parent_type = ?, quantity = ?, available = ?, transaction_ref = ?, \s
                unit = ?, unit_cost = ?, total_amount, old_data = ? \s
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
        preparedStatement.setObject(2, context.getRequester());
        preparedStatement.setObject(3, createdAt, Types.TIMESTAMP);
        preparedStatement.setObject(4, updatedAt, Types.TIMESTAMP);
        preparedStatement.setObject(5, Optional.ofNullable(dto.getStatus()).orElse(ApplicationConstants.STATE_ACTIVE));
        preparedStatement.setObject(6, context.getRequester());
        preparedStatement.setObject(7, 0);
        preparedStatement.setObject(8, dto.getId());
        preparedStatement.setObject(9, dto.getInvHeaderId());
        preparedStatement.setObject(10, dto.getInvTransactionId());
        preparedStatement.setObject(11, dto.getLotMasterId());
        preparedStatement.setObject(12, dto.getItemId());
        preparedStatement.setObject(13, dto.getTransDate(), Types.TIMESTAMP);
        preparedStatement.setObject(14, dto.getTransCode());
        preparedStatement.setObject(15, dto.getTransType());
        preparedStatement.setObject(16, DateUtils.getWeekCurrent());
        preparedStatement.setObject(17, dto.getAction());
        preparedStatement.setObject(18, dto.getCommand());
        preparedStatement.setObject(19, dto.getType());
        preparedStatement.setObject(20, dto.getDescription());
        preparedStatement.setObject(21, dto.getParentId());
        preparedStatement.setObject(22, dto.getParentType());
        preparedStatement.setObject(23, dto.getQuantity());
        preparedStatement.setObject(24, dto.getAvailable());
        preparedStatement.setObject(25, dto.getTransactionRef());
        preparedStatement.setObject(26, dto.getUnit());
        preparedStatement.setObject(27, dto.getUnitCost());
        preparedStatement.setObject(28, dto.getTotalAmount());
        preparedStatement.setObject(29, toJson(dto.getOldData()));
    }

    private void updatePrePared(PreparedStatement preparedStatement, RequestContext context, LotHistoryDTO dto) throws SQLException {
        preparedStatement.setObject(1, context.getRequester());
        preparedStatement.setObject(2, new Date(), Types.TIMESTAMP);
        preparedStatement.setObject(3, Optional.ofNullable(dto.getVersion()).orElse(0L) + 1);
        preparedStatement.setObject(4, dto.getStatus());
        preparedStatement.setObject(5, dto.getInvHeaderId());
        preparedStatement.setObject(6, dto.getInvTransactionId());
        preparedStatement.setObject(7, dto.getLotMasterId());
        preparedStatement.setObject(8, dto.getItemId());
        preparedStatement.setObject(9, dto.getTransDate(), Types.TIMESTAMP);
        preparedStatement.setObject(10, dto.getTransCode());
        preparedStatement.setObject(11, dto.getTransType());
        preparedStatement.setObject(12, dto.getAction());
        preparedStatement.setObject(13, dto.getCommand());
        preparedStatement.setObject(14, dto.getType());
        preparedStatement.setObject(15, dto.getDescription());
        preparedStatement.setObject(16, dto.getParentId());
        preparedStatement.setObject(17, dto.getParentType());
        preparedStatement.setObject(18, dto.getQuantity());
        preparedStatement.setObject(19, dto.getAvailable());
        preparedStatement.setObject(20, dto.getTransactionRef());
        preparedStatement.setObject(21, dto.getUnit());
        preparedStatement.setObject(22, dto.getUnitCost());
        preparedStatement.setObject(23, dto.getTotalAmount());
        preparedStatement.setObject(24, toJson(dto.getOldData()));
        preparedStatement.setObject(25, context.getCompanyId());
        preparedStatement.setObject(26, dto.getId());
    }

}
