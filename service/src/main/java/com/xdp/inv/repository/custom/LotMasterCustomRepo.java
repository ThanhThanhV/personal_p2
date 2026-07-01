package com.xdp.inv.repository.custom;

import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.dto.LotMasterDTO;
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
public class LotMasterCustomRepo extends AbstractSqlProvider {

    public String getName() {
        return LotMasterCustomRepo.class.getSimpleName();
    }

    @Override
    public StringBuilder getInsertSql() {
        StringBuilder sql = new StringBuilder();
        String textSymbol = "(" + StringUtils.generateSymbolByQuantity(28, "?") + ")";
        sql.append("INSERT INTO {db_schema}.lot_master( \n");
        sql.append("company_id, create_by, create_date, modified_date, status, update_by, version, \n");
        sql.append("id, code, trans_code, trans_type, type, inv_header_id, inv_transaction_id, index, \n");
        sql.append("item_code, site_code, warehouse_code, receiver_date, expired_date, \n");
        sql.append("location_code, location_type, quantity, available, unit, unit_cost, total_amount, description) \n");
        sql.append("VALUES ").append(textSymbol).append(" \n");

        return new StringBuilder(sql.toString().replace("{db_schema}", getDBSchema()));
    }

    @Override
    public StringBuilder getUpdateSql() {
        String sql = """
                UPDATE {db_schema}.lot_master SET \s
                update_by = ?, modified_date = ?, version = ?, status = ?, code = ?, trans_code = ?, trans_type = ?, \s
                type = ?, inv_header_id = ?, inv_transaction_id = ?, index = ?, item_code = ?, \s
                site_code = ?, warehouse_code = ?, receiver_date = ?, expired_date = ?, \s
                location_code = ?, location_type = ?, quantity = ?, available = ?,
                unit = ?, unit_cost = ?, total_amount = ?, description = ? \s
                WHERE company_id = ? AND id = ? \s
                """;

        return new StringBuilder(sql.replace("{db_schema}", getDBSchema()));
    }

    @Override
    public StringBuilder getDeleteSql() {
        String sql = "DELETE FROM {db_schema}.lot_master WHERE company_id = ? AND id = ?";
        return new StringBuilder(sql.replace("{db_schema}", getDBSchema()));
    }

    @Override
    public StringBuilder getDeleteOtherSql() {
        return null;
    }

    public void processSaveAll(Connection connection, RequestContext context, List<LotMasterDTO> records) {
        XDPBaseBatchSaver.processSaveAll(
                connection,
                context,
                records,
                getName(),
                this,
                this::insertPrePared,
                this::updatePrePared,
                LotMasterDTO::isNew, // Kiem tra dieu kien tao moi
                record -> record.setId(Optional.ofNullable(record.getId()).orElse(snowflakeId.nextId()))  // Bo sung them cua Insert neu chua co ID tu tao ID
        );
    }

    private void insertPrePared(PreparedStatement preparedStatement, RequestContext context, LotMasterDTO dto) throws SQLException {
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
        preparedStatement.setObject(9, DbSanitizer.clean(dto.getCode()));
        preparedStatement.setObject(10, DbSanitizer.clean(dto.getTransCode()));
        preparedStatement.setObject(11, DbSanitizer.clean(dto.getTransType()));
        preparedStatement.setObject(12, DbSanitizer.clean(dto.getType()));
        preparedStatement.setObject(13, dto.getInvHeaderId());
        preparedStatement.setObject(14, dto.getInvTransactionId());
        preparedStatement.setObject(15, dto.getIndex());
        preparedStatement.setObject(16, DbSanitizer.clean(dto.getItemCode()));
        preparedStatement.setObject(17, DbSanitizer.clean(dto.getSiteCode()));
        preparedStatement.setObject(18, DbSanitizer.clean(dto.getWarehouseCode()));
        preparedStatement.setObject(19, DateUtils.toTimestamp(dto.getReceiverDate()));
        preparedStatement.setObject(20, DateUtils.toTimestamp(dto.getExpiredDate()));
        preparedStatement.setObject(21, DbSanitizer.clean(dto.getLocationCode()));
        preparedStatement.setObject(22, DbSanitizer.clean(dto.getLocationType()));
        preparedStatement.setObject(23, dto.getQuantity());
        preparedStatement.setObject(24, dto.getAvailable());
        preparedStatement.setObject(25, DbSanitizer.clean(dto.getUnit()));
        preparedStatement.setObject(26, dto.getUnitCost());
        preparedStatement.setObject(27, dto.getTotalAmount());
        preparedStatement.setObject(28, DbSanitizer.clean(dto.getDescription()));
    }

    private void updatePrePared(PreparedStatement preparedStatement, RequestContext context, LotMasterDTO dto) throws SQLException {
        Timestamp now = new Timestamp(System.currentTimeMillis());

        preparedStatement.setObject(1, context.getRequester());
        preparedStatement.setObject(2, now, Types.TIMESTAMP);
        preparedStatement.setObject(3, Optional.ofNullable(dto.getVersion()).orElse(0L) + 1);
        preparedStatement.setObject(4, dto.getStatus());
        preparedStatement.setObject(5, DbSanitizer.clean(dto.getCode()));
        preparedStatement.setObject(6, DbSanitizer.clean(dto.getTransCode()));
        preparedStatement.setObject(7, DbSanitizer.clean(dto.getTransType()));
        preparedStatement.setObject(8, DbSanitizer.clean(dto.getType()));
        preparedStatement.setObject(9, dto.getInvHeaderId());
        preparedStatement.setObject(10, dto.getInvTransactionId());
        preparedStatement.setObject(11, dto.getIndex());
        preparedStatement.setObject(12, DbSanitizer.clean(dto.getItemCode()));
        preparedStatement.setObject(13, DbSanitizer.clean(dto.getSiteCode()));
        preparedStatement.setObject(14, DbSanitizer.clean(dto.getWarehouseCode()));
        preparedStatement.setObject(15, DateUtils.toTimestamp(dto.getReceiverDate()));
        preparedStatement.setObject(16, DateUtils.toTimestamp(dto.getExpiredDate()));
        preparedStatement.setObject(17, DbSanitizer.clean(dto.getLocationCode()));
        preparedStatement.setObject(18, DbSanitizer.clean(dto.getLocationType()));
        preparedStatement.setObject(19, dto.getQuantity());
        preparedStatement.setObject(20, dto.getAvailable());
        preparedStatement.setObject(21, DbSanitizer.clean(dto.getUnit()));
        preparedStatement.setObject(22, dto.getUnitCost());
        preparedStatement.setObject(23, dto.getTotalAmount());
        preparedStatement.setObject(24, DbSanitizer.clean(dto.getDescription()));
        preparedStatement.setObject(25, context.getCompanyId());
        preparedStatement.setObject(26, dto.getId());
    }

}
