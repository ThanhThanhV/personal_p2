package com.xdp.inv.repository.custom;

import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.dto.InvOperationLineDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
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
public class InvOperationLineCustomRepo extends AbstractSqlProvider {

    public String getName() {
        return InvOperationLineCustomRepo.class.getSimpleName();
    }

    @Override
    public StringBuilder getInsertSql() {
        StringBuilder sql = new StringBuilder();
        String textSymbol = "(" + StringUtils.generateSymbolByQuantity(15, "?") + ")";
        sql.append("INSERT INTO {db_schema}.inv_operation_line( \n");
        sql.append("company_id, create_by, create_date, modified_date, status, update_by, version, \n");
        sql.append("id, operation_code, item_code, from_location_code, to_location_code, target_quantity, actual_quantity, lot_code) \n");
        sql.append("VALUES ").append(textSymbol).append(" \n");

        return new StringBuilder(sql.toString().replace("{db_schema}", getDBSchema()));
    }

    @Override
    public StringBuilder getUpdateSql() {
        String sql = """
                UPDATE {db_schema}.inv_operation_line SET \s
                update_by = ?, modified_date = ?, version = ?, status = ?, \s
                operation_code = ?, item_code = ?, from_location_code = ?, to_location_code = ?, \s
                target_quantity = ?, actual_quantity = ?, lot_code = ? \s
                WHERE company_id = ? AND id = ? \s
                """;

        return new StringBuilder(sql.replace("{db_schema}", getDBSchema()));
    }

    @Override
    public StringBuilder getDeleteSql() {
        String sql = "DELETE FROM {db_schema}.inv_operation_line WHERE company_id = ? AND id = ?";
        return new StringBuilder(sql.replace("{db_schema}", getDBSchema()));
    }

    @Override
    public StringBuilder getDeleteOtherSql() {
        return null;
    }

    public void processSaveAll(Connection connection, RequestContext context, List<InvOperationLineDTO> records) {
        XDPBaseBatchSaver.processSaveAll(
                connection,
                context,
                records,
                getName(),
                this,
                this::insertPrePared,
                this::updatePrePared,
                InvOperationLineDTO::isNew,
                record -> record.setId(Optional.ofNullable(record.getId()).orElse(snowflakeId.nextId()))
        );
    }

    private void insertPrePared(PreparedStatement preparedStatement, RequestContext context, InvOperationLineDTO dto) throws SQLException {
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
        preparedStatement.setObject(9, dto.getOperationCode());
        preparedStatement.setObject(10, dto.getItemCode());
        preparedStatement.setObject(11, dto.getFromLocationCode());
        preparedStatement.setObject(12, dto.getToLocationCode());
        preparedStatement.setObject(13, dto.getTargetQuantity());
        preparedStatement.setObject(14, dto.getActualQuantity());
        preparedStatement.setObject(15, dto.getLotCode());
    }

    private void updatePrePared(PreparedStatement preparedStatement, RequestContext context, InvOperationLineDTO dto) throws SQLException {
        Timestamp now = new Timestamp(System.currentTimeMillis());

        preparedStatement.setObject(1, context.getRequester());
        preparedStatement.setObject(2, now, Types.TIMESTAMP);
        preparedStatement.setObject(3, Optional.ofNullable(dto.getVersion()).orElse(0L) + 1);
        preparedStatement.setObject(4, dto.getStatus());
        preparedStatement.setObject(5, dto.getOperationCode());
        preparedStatement.setObject(6, dto.getItemCode());
        preparedStatement.setObject(7, dto.getFromLocationCode());
        preparedStatement.setObject(8, dto.getToLocationCode());
        preparedStatement.setObject(9, dto.getTargetQuantity());
        preparedStatement.setObject(10, dto.getActualQuantity());
        preparedStatement.setObject(11, dto.getLotCode());
        preparedStatement.setObject(12, context.getCompanyId());
        preparedStatement.setObject(13, dto.getId());
    }
}
