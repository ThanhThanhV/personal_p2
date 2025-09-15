package com.xdp.inv.repository.custom;

import com.xdp.inv.dto.RequestContext;
import com.xdp.inv.model.LotMaster;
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
public class LotMasterCustomRepo {

    @Value("${DB_SCHEMA:scm_inv_service}")
    String dbSchema;

    final SnowflakeId snowflakeId = SnowflakeId.getInstance();

    final DataSource dataSource;

    private StringBuilder sqlInsertData() {
        StringBuilder sql = new StringBuilder();
        String textSymbol = "(" + com.xdp.inv.utils.StringUtils.generateSymbolByQuantity(25, "?") + ")";
        sql.append("INSERT INTO {db_schema}.lot_master( \n");
        sql.append("company_id, create_by, create_date, modified_date, status, update_by, version, \n");
        sql.append("id, code, trans_code, type, inv_header, inv_transaction_id, index, \n");
        sql.append("item_code, item_id, site_id, warehouse_id, receiver_date, expired_date, \n");
        sql.append("quantity, available, unit, unit_cost, total_amount) \n");
        sql.append("VALUES ").append(textSymbol).append(" \n");

        return new StringBuilder(sql.toString().replace("{db_schema}", dbSchema));
    }

    private StringBuilder sqlUpdateData() {
        String sql = """
                UPDATE {db_schema}.lot_master SET \s
                update_by = ?, modified_date = ?, version = ?, status = ?, code = ?, trans_code = ?, \s
                type = ?, inv_header = ?, inv_transaction_id = ?, index = ?, item_code = ?, item_id = ?, \s
                site_id = ?, warehouse_id = ?, receiver_date = ?, expired_date = ?, \s
                quantity = ?, available = ?, unit = ?, unit_cost = ?, total_amount = ? \s
                WHERE company_id = ? AND id = ? \s
                """;

        return new StringBuilder(sql.replace("{db_schema}", dbSchema));
    }

    public void processSaveAll(Connection connection, RequestContext context, List<LotMaster> entities) {
        if (ObjectUtils.isEmpty(entities)) {
            log.error("---> LotMasterCustomRepo.processSaveAll() ---> not_found_data_save");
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

                for (LotMaster entity : entities) {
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

                log.info("---> LotMasterCustomRepo.processSaveAll() ---> Count: {}", count);
            }
        } catch (SQLException e) {
            String message = Optional.ofNullable(e.getNextException())
                    .map(SQLException::getMessage)
                    .orElse(e.getMessage());
            String messageDetail = MessageContext.getMessage("common.data.error.when_save", new Object[]{message});
            log.error("---> LotMasterCustomRepo.processSaveAll() ---> Error: {}", messageDetail);
            throw new BusinessException("1997", messageDetail, e.getMessage());
        } finally {
            // DataSourceUtils.releaseConnection(connection, dataSource);
        }
    }

    private void insertPrePared(PreparedStatement preparedStatement, RequestContext context, LotMaster entity) throws SQLException {
        preparedStatement.setObject(1, context.getCompanyId());
        preparedStatement.setObject(2, context.getRequester());
        preparedStatement.setObject(3, new Date(), Types.TIMESTAMP);
        preparedStatement.setObject(4, new Date(), Types.TIMESTAMP);
        preparedStatement.setObject(5, Optional.ofNullable(entity.getStatus()).orElse(ApplicationConstants.STATE_ACTIVE));
        preparedStatement.setObject(6, context.getRequester());
        preparedStatement.setObject(7, 0);
        preparedStatement.setObject(8, entity.getId());
        preparedStatement.setObject(9, entity.getCode());
        preparedStatement.setObject(10, entity.getTransCode());
        preparedStatement.setObject(11, entity.getType());
        preparedStatement.setObject(12, entity.getInvHeader());
        preparedStatement.setObject(13, entity.getInvTransactionId());
        preparedStatement.setObject(14, entity.getIndex());
        preparedStatement.setObject(15, entity.getItemCode());
        preparedStatement.setObject(16, entity.getItemId());
        preparedStatement.setObject(17, entity.getSiteId());
        preparedStatement.setObject(18, entity.getWarehouseId());
        preparedStatement.setObject(19, entity.getReceiverDate(), Types.TIMESTAMP);
        preparedStatement.setObject(20, entity.getExpiredDate(), Types.TIMESTAMP);
        preparedStatement.setObject(21, entity.getQuantity());
        preparedStatement.setObject(22, entity.getAvailable());
        preparedStatement.setObject(23, entity.getUnit());
        preparedStatement.setObject(24, entity.getUnitCost());
        preparedStatement.setObject(25, entity.getTotalAmount());
    }

    private void updatePrePared(PreparedStatement preparedStatement, RequestContext context, LotMaster entity) throws SQLException {
        preparedStatement.setObject(1, context.getRequester());
        preparedStatement.setObject(2, new Date(), Types.TIMESTAMP);
        preparedStatement.setObject(3, Optional.ofNullable(entity.getVersion()).orElse(0L) + 1);
        preparedStatement.setObject(4, entity.getStatus());
        preparedStatement.setObject(5, entity.getCode());
        preparedStatement.setObject(6, entity.getTransCode());
        preparedStatement.setObject(7, entity.getType());
        preparedStatement.setObject(8, entity.getInvHeader());
        preparedStatement.setObject(9, entity.getInvTransactionId());
        preparedStatement.setObject(10, entity.getIndex());
        preparedStatement.setObject(11, entity.getItemCode());
        preparedStatement.setObject(12, entity.getItemId());
        preparedStatement.setObject(13, entity.getSiteId());
        preparedStatement.setObject(14, entity.getWarehouseId());
        preparedStatement.setObject(15, entity.getReceiverDate(), Types.TIMESTAMP);
        preparedStatement.setObject(16, entity.getExpiredDate(), Types.TIMESTAMP);
        preparedStatement.setObject(17, entity.getQuantity());
        preparedStatement.setObject(18, entity.getAvailable());
        preparedStatement.setObject(19, entity.getUnit());
        preparedStatement.setObject(20, entity.getUnitCost());
        preparedStatement.setObject(21, entity.getTotalAmount());
        preparedStatement.setObject(22, context.getCompanyId());
        preparedStatement.setObject(23, entity.getId());
    }

    private StringBuilder sqlDeleteData() {
        String sql = "DELETE FROM {db_schema}.lot_master WHERE company_id = ? AND id = ?";
        return new StringBuilder(sql.replace("{db_schema}", dbSchema));
    }

    public void deleteByIds(RequestContext context, Set<Long> ids) {
        if (ObjectUtils.isEmpty(ids)) {
            log.error("---> LotMasterCustomRepo.deleteByIds() ---> not_found_data_delete");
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
                log.info("---> LotMasterCustomRepo.deleteByIds() ---> Count: {}", count);
            }

        } catch (SQLException e) {
            String message = Optional.ofNullable(e.getNextException())
                    .map(SQLException::getMessage)
                    .orElse(e.getMessage());
            String messageDetail = MessageContext.getMessage("common.data.error.when_delete", new Object[]{message});
            log.error("---> LotMasterCustomRepo.deleteByIds() ---> Error: {}", messageDetail);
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
