package com.xdp.inv.repository.custom;

import com.xdp.lib.dto.RequestContext;
import com.xdp.inv.wms.request.dto.WmsRequestLineDTO;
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
public class WmsRequestLineCustomRepo extends AbstractSqlProvider {

    public String getName() {
        return WmsRequestLineCustomRepo.class.getSimpleName();
    }

    @Override
    public StringBuilder getInsertSql() {
        StringBuilder sql = new StringBuilder();
        String textSymbol = "(" + StringUtils.generateSymbolByQuantity(16, "?") + ")";
        sql.append("INSERT INTO {db_schema}.wms_request_line( \n");
        sql.append("company_id, create_by, create_date, modified_date, status, update_by, version, \n");
        sql.append("id, request_code, item_code, req_quantity, executed_quantity, unit, warehouse_code, location_code, lot_code) \n");
        sql.append("VALUES ").append(textSymbol).append(" \n");

        return new StringBuilder(sql.toString().replace("{db_schema}", getDBSchema()));
    }

    @Override
    public StringBuilder getUpdateSql() {
        String sql = """
                UPDATE {db_schema}.wms_request_line SET \s
                update_by = ?, modified_date = ?, version = ?, status = ?, \s
                request_code = ?, item_code = ?, req_quantity = ?, executed_quantity = ?, \s
                unit = ?, warehouse_code = ?, location_code = ?, lot_code = ? \s
                WHERE company_id = ? AND id = ? \s
                """;

        return new StringBuilder(sql.replace("{db_schema}", getDBSchema()));
    }

    @Override
    public StringBuilder getDeleteSql() {
        String sql = "DELETE FROM {db_schema}.wms_request_line WHERE company_id = ? AND id = ?";
        return new StringBuilder(sql.replace("{db_schema}", getDBSchema()));
    }

    @Override
    public StringBuilder getDeleteOtherSql() {
        return null;
    }

    public void processSaveAll(Connection connection, RequestContext context, List<WmsRequestLineDTO> records) {
        XDPBaseBatchSaver.processSaveAll(
                connection,
                context,
                records,
                getName(),
                this,
                this::insertPrePared,
                this::updatePrePared,
                WmsRequestLineDTO::isNew,
                record -> record.setId(Optional.ofNullable(record.getId()).orElse(snowflakeId.nextId()))
        );
    }

    private void insertPrePared(PreparedStatement preparedStatement, RequestContext context, WmsRequestLineDTO dto) throws SQLException {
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
        preparedStatement.setObject(9, dto.getRequestCode());
        preparedStatement.setObject(10, dto.getItemCode());
        preparedStatement.setObject(11, dto.getReqQuantity());
        preparedStatement.setObject(12, dto.getExecutedQuantity());
        preparedStatement.setObject(13, dto.getUnit());
        preparedStatement.setObject(14, dto.getWarehouseCode());
        preparedStatement.setObject(15, dto.getLocationCode());
        preparedStatement.setObject(16, dto.getLotCode());
    }

    private void updatePrePared(PreparedStatement preparedStatement, RequestContext context, WmsRequestLineDTO dto) throws SQLException {
        Timestamp now = new Timestamp(System.currentTimeMillis());

        preparedStatement.setObject(1, context.getRequester());
        preparedStatement.setObject(2, now, Types.TIMESTAMP);
        preparedStatement.setObject(3, Optional.ofNullable(dto.getVersion()).orElse(0L) + 1);
        preparedStatement.setObject(4, dto.getStatus());
        preparedStatement.setObject(5, dto.getRequestCode());
        preparedStatement.setObject(6, dto.getItemCode());
        preparedStatement.setObject(7, dto.getReqQuantity());
        preparedStatement.setObject(8, dto.getExecutedQuantity());
        preparedStatement.setObject(9, dto.getUnit());
        preparedStatement.setObject(10, dto.getWarehouseCode());
        preparedStatement.setObject(11, dto.getLocationCode());
        preparedStatement.setObject(12, dto.getLotCode());
        preparedStatement.setObject(13, context.getCompanyId());
        preparedStatement.setObject(14, dto.getId());
    }
}
