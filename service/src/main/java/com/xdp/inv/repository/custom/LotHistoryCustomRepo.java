package com.xdp.inv.repository.custom;

import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.dto.LotHistoryDTO;
import com.xdp.inv.utils.ApplicationConstants;
import com.xdp.lib.utils.SnowflakeId;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.ObjectUtils;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.datasource.DataSourceUtils;
import org.springframework.stereotype.Service;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Types;
import java.util.*;

@Service
@RequiredArgsConstructor
@Slf4j
@FieldDefaults(level = AccessLevel.PRIVATE)
public class LotHistoryCustomRepo implements XDPBaseSqlProvider {

    @Value("${DB_SCHEMA:scm_inv_service}")
    String dbSchema;

    final SnowflakeId snowflakeId = SnowflakeId.getInstance();

    final DataSource dataSource;

    @Override
    public StringBuilder getInsertSql() {
        StringBuilder sql = new StringBuilder();
        String textSymbol = "(" + com.xdp.inv.utils.StringUtils.generateSymbolByQuantity(23, "?") + ")";
        sql.append("INSERT INTO {db_schema}.lot_history( \n");
        sql.append("company_id, create_by, create_date, modified_date, status, update_by, version, \n");
        sql.append("id, lot_master_id, item_id, trans_date, trans_code, action, command, type, description, \n");
        sql.append("parent_id, parent_type, quantity, transaction_ref, unit, unit_cost, total_amount) \n");
        sql.append("VALUES ").append(textSymbol).append(" \n");

        return new StringBuilder(sql.toString().replace("{db_schema}", dbSchema));
    }

    @Override
    public StringBuilder getUpdateSql() {
        String sql = """
                UPDATE {db_schema}.lot_history SET \s
                update_by = ?, modified_date = ?, version = ?, status = ?, lot_master_id = ?, item_id = ?, \s
                trans_date = ?, trans_code = ?, action = ?, command = ?, type = ?, description = ?, \s
                parent_id = ?, parent_type = ?, quantity = ?, transaction_ref = ?, \s
                unit = ?, unit_cost = ?, total_amount \s
                WHERE company_id = ? AND id = ? \s
                """;

        return new StringBuilder(sql.replace("{db_schema}", dbSchema));
    }

    @Override
    public StringBuilder getDeleteSql() {
        String sql = "DELETE FROM {db_schema}.lot_history WHERE company_id = ? AND id = ?";
        return new StringBuilder(sql.replace("{db_schema}", dbSchema));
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
                LotHistoryCustomRepo.class.getSimpleName(),
                this,
                this::insertPrePared,
                this::updatePrePared,
                LotHistoryDTO::isNew, // Kiem tra dieu kien tao moi
                record -> record.setId(Optional.ofNullable(record.getId()).orElse(snowflakeId.nextId())) // Bo sung them cua Insert neu chua co ID tu tao ID
        );
    }

    public void deleteByIds(RequestContext context, Set<Long> ids) {
        Connection connection = null;
        try {
            connection = DataSourceUtils.getConnection(dataSource);

            XDPBaseBatchSaver.processDeleteAll(
                    connection,
                    context,
                    ids,
                    LotHistoryCustomRepo.class.getSimpleName(),
                    this,
                    this::deletePrepared
            );
        } finally {
            DataSourceUtils.releaseConnection(connection, dataSource);
        }
    }

    private void insertPrePared(PreparedStatement preparedStatement, RequestContext context, LotHistoryDTO dto) throws SQLException {
        preparedStatement.setObject(1, context.getCompanyId());
        preparedStatement.setObject(2, context.getRequester());
        preparedStatement.setObject(3, new Date(), Types.TIMESTAMP);
        preparedStatement.setObject(4, new Date(), Types.TIMESTAMP);
        preparedStatement.setObject(5, Optional.ofNullable(dto.getStatus()).orElse(ApplicationConstants.STATE_ACTIVE));
        preparedStatement.setObject(6, context.getRequester());
        preparedStatement.setObject(7, 0);
        preparedStatement.setObject(8, dto.getId());
        preparedStatement.setObject(9, dto.getLotMasterId());
        preparedStatement.setObject(10, dto.getItemId());
        preparedStatement.setObject(11, dto.getTransDate(), Types.TIMESTAMP);
        preparedStatement.setObject(12, dto.getTransCode());
        preparedStatement.setObject(13, dto.getAction());
        preparedStatement.setObject(14, dto.getCommand());
        preparedStatement.setObject(15, dto.getType());
        preparedStatement.setObject(16, dto.getDescription());
        preparedStatement.setObject(17, dto.getParentId());
        preparedStatement.setObject(18, dto.getParentType());
        preparedStatement.setObject(19, dto.getQuantity());
        preparedStatement.setObject(20, dto.getTransactionRef());
        preparedStatement.setObject(21, dto.getUnit());
        preparedStatement.setObject(22, dto.getUnitCost());
        preparedStatement.setObject(23, dto.getTotalAmount());
    }

    private void updatePrePared(PreparedStatement preparedStatement, RequestContext context, LotHistoryDTO dto) throws SQLException {
        preparedStatement.setObject(1, context.getRequester());
        preparedStatement.setObject(2, new Date(), Types.TIMESTAMP);
        preparedStatement.setObject(3, Optional.ofNullable(dto.getVersion()).orElse(0L) + 1);
        preparedStatement.setObject(4, dto.getStatus());
        preparedStatement.setObject(5, dto.getLotMasterId());
        preparedStatement.setObject(6, dto.getItemId());
        preparedStatement.setObject(7, dto.getTransDate(), Types.TIMESTAMP);
        preparedStatement.setObject(8, dto.getTransCode());
        preparedStatement.setObject(9, dto.getAction());
        preparedStatement.setObject(10, dto.getCommand());
        preparedStatement.setObject(11, dto.getType());
        preparedStatement.setObject(12, dto.getDescription());
        preparedStatement.setObject(13, dto.getParentId());
        preparedStatement.setObject(14, dto.getParentType());
        preparedStatement.setObject(15, dto.getQuantity());
        preparedStatement.setObject(16, dto.getTransactionRef());
        preparedStatement.setObject(17, dto.getUnit());
        preparedStatement.setObject(18, dto.getUnitCost());
        preparedStatement.setObject(19, dto.getTotalAmount());
        preparedStatement.setObject(20, context.getCompanyId());
        preparedStatement.setObject(21, dto.getId());
    }

    private void deletePrepared(PreparedStatement ps, RequestContext context, Long id) throws SQLException {
        ps.setLong(1, context.getCompanyId());
        ps.setLong(2, id);
    }

}
