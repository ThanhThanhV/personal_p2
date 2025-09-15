package com.xdp.inv.repository.custom;

import com.xdp.inv.dto.RequestContext;
import com.xdp.inv.model.LotHistory;
import com.xdp.inv.utils.ApplicationConstants;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.utils.MessageContext;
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
import java.util.Date;
import java.util.List;
import java.util.Optional;
import java.util.Set;

@Service
@RequiredArgsConstructor
@Slf4j
@FieldDefaults(level = AccessLevel.PRIVATE)
public class LotHistoryCustomRepo {

    @Value("${DB_SCHEMA:scm_inv_service}")
    String dbSchema;

    final SnowflakeId snowflakeId = SnowflakeId.getInstance();

    final DataSource dataSource;

    private StringBuilder sqlInsertData() {
        StringBuilder sql = new StringBuilder();
        String textSymbol = "(" + com.xdp.inv.utils.StringUtils.generateSymbolByQuantity(23, "?") + ")";
        sql.append("INSERT INTO {db_schema}.lot_history( \n");
        sql.append("company_id, create_by, create_date, modified_date, status, update_by, version, \n");
        sql.append("id, lot_master_id, item_id, trans_date, trans_code, action, command, type, description, \n");
        sql.append("parent_id, parent_type, quantity, transaction_ref, unit, unit_cost, total_amount) \n");
        sql.append("VALUES ").append(textSymbol).append(" \n");

        return new StringBuilder(sql.toString().replace("{db_schema}", dbSchema));
    }

    private StringBuilder sqlUpdateData() {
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

    public void processSaveAll(Connection connection, RequestContext context, List<LotHistory> entities) {
        if (ObjectUtils.isEmpty(entities)) {
            log.error("---> LotHistoryCustomRepo.processSaveAll() ---> not_found_data_save");
            throw new BusinessException(ApplicationConstants.ValidationCode.not_found_data_save);
        }

        // Connection connection = null;
        try {
            // connection = DataSourceUtils.getConnection(dataSource);
            try (
                    PreparedStatement psInsert = connection.prepareStatement(sqlInsertData().toString());
                    PreparedStatement psUpdate = connection.prepareStatement(sqlUpdateData().toString())
            ) {
                int count = 0;
                int batchSize = 3500;

                for (LotHistory entity : entities) {
                    PreparedStatement ps = entity.isNew() ? psInsert : psUpdate;

                    if (entity.isNew()) {
                        entity.setId(Optional.ofNullable(entity.getId()).orElse(snowflakeId.nextId()));
                        insertPrePared(ps, context, entity);
                    } else {
                        updatePrePared(ps, context, entity);
                    }

                    ps.addBatch();
                    count++;

                    if (count % batchSize == 0) {
                        ps.executeBatch();
                    }
                }

                psInsert.executeBatch();
                psUpdate.executeBatch();

                log.info("---> LotHistoryCustomRepo.processSaveAll() ---> Count: {}", count);
            }
        } catch (SQLException e) {
            String message = Optional.ofNullable(e.getNextException())
                    .map(SQLException::getMessage)
                    .orElse(e.getMessage());
            String messageDetail = MessageContext.getMessage("common.data.error.when_save", new Object[]{message});
            log.error("---> LotHistoryCustomRepo.processSaveAll() ---> Error: {}", messageDetail);
            throw new BusinessException("1997", messageDetail, e.getMessage());
        } finally {
            // DataSourceUtils.releaseConnection(connection, dataSource);
        }
    }

    private void insertPrePared(PreparedStatement preparedStatement, RequestContext context, LotHistory entity) throws SQLException {
        preparedStatement.setObject(1, context.getCompanyId());
        preparedStatement.setObject(2, context.getRequester());
        preparedStatement.setObject(3, new Date(), Types.TIMESTAMP);
        preparedStatement.setObject(4, new Date(), Types.TIMESTAMP);
        preparedStatement.setObject(5, Optional.ofNullable(entity.getStatus()).orElse(ApplicationConstants.STATE_ACTIVE));
        preparedStatement.setObject(6, context.getRequester());
        preparedStatement.setObject(7, 0);
        preparedStatement.setObject(8, entity.getId());
        preparedStatement.setObject(9, entity.getLotMasterId());
        preparedStatement.setObject(10, entity.getItemId());
        preparedStatement.setObject(11, entity.getTransDate(), Types.TIMESTAMP);
        preparedStatement.setObject(12, entity.getTransCode());
        preparedStatement.setObject(13, entity.getAction());
        preparedStatement.setObject(14, entity.getCommand());
        preparedStatement.setObject(15, entity.getType());
        preparedStatement.setObject(16, entity.getDescription());
        preparedStatement.setObject(17, entity.getParentId());
        preparedStatement.setObject(18, entity.getParentType());
        preparedStatement.setObject(19, entity.getQuantity());
        preparedStatement.setObject(20, entity.getTransactionRef());
        preparedStatement.setObject(21, entity.getUnit());
        preparedStatement.setObject(22, entity.getUnitCost());
        preparedStatement.setObject(23, entity.getTotalAmount());
    }

    private void updatePrePared(PreparedStatement preparedStatement, RequestContext context, LotHistory entity) throws SQLException {
        preparedStatement.setObject(1, context.getRequester());
        preparedStatement.setObject(2, new Date(), Types.TIMESTAMP);
        preparedStatement.setObject(3, Optional.ofNullable(entity.getVersion()).orElse(0L) + 1);
        preparedStatement.setObject(4, entity.getStatus());
        preparedStatement.setObject(5, entity.getLotMasterId());
        preparedStatement.setObject(6, entity.getItemId());
        preparedStatement.setObject(7, entity.getTransDate(), Types.TIMESTAMP);
        preparedStatement.setObject(8, entity.getTransCode());
        preparedStatement.setObject(9, entity.getAction());
        preparedStatement.setObject(10, entity.getCommand());
        preparedStatement.setObject(11, entity.getType());
        preparedStatement.setObject(12, entity.getDescription());
        preparedStatement.setObject(13, entity.getParentId());
        preparedStatement.setObject(14, entity.getParentType());
        preparedStatement.setObject(15, entity.getQuantity());
        preparedStatement.setObject(16, entity.getTransactionRef());
        preparedStatement.setObject(17, entity.getUnit());
        preparedStatement.setObject(18, entity.getUnitCost());
        preparedStatement.setObject(19, entity.getTotalAmount());
        preparedStatement.setObject(20, context.getCompanyId());
        preparedStatement.setObject(21, entity.getId());
    }

    private StringBuilder sqlDeleteData() {
        String sql = "DELETE FROM {db_schema}.lot_history WHERE company_id = ? AND id = ?";
        return new StringBuilder(sql.replace("{db_schema}", dbSchema));
    }

    public void deleteByIds(RequestContext context, Set<Long> ids) {
        if (ObjectUtils.isEmpty(ids)) {
            log.error("---> LotHistoryCustomRepo.deleteByIds() ---> not_found_data_delete");
            throw new BusinessException(ApplicationConstants.ValidationCode.not_found_data_delete);
        }

        Connection connection = null;
        try {
            connection = DataSourceUtils.getConnection(dataSource);
            try (PreparedStatement psDelete = connection.prepareStatement(sqlDeleteData().toString())) {
                int count = 0;
                int batchSize = 3500;

                for (Long id : ids) {
                    deletePrepared(psDelete, context, id);
                    psDelete.addBatch();
                    count++;

                    if (count % batchSize == 0) {
                        psDelete.executeBatch();
                    }
                }

                psDelete.executeBatch();
                log.info("---> LotHistoryCustomRepo.deleteByIds() ---> Count: {}", count);
            }

        } catch (SQLException e) {
            String message = Optional.ofNullable(e.getNextException())
                    .map(SQLException::getMessage)
                    .orElse(e.getMessage());
            String messageDetail = MessageContext.getMessage("common.data.error.when_delete", new Object[]{message});
            log.error("---> LotHistoryCustomRepo.deleteByIds() ---> Error: {}", messageDetail);
            throw new BusinessException("1997", messageDetail, e.getMessage());
        } finally {
            DataSourceUtils.releaseConnection(connection, dataSource);
        }
    }

    private void deletePrepared(PreparedStatement ps, RequestContext context, Long id) throws SQLException {
        ps.setLong(1, context.getCompanyId());
        ps.setLong(2, id);
    }

}
