package com.xdp.inv.repository.custom;

import com.xdp.inv.dto.LotTransactionDTO;
import com.xdp.inv.dto.RequestContext;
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
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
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
public class LotTransactionCustomRepo {

    @Value("${DB_SCHEMA:scm_inv_service}")
    String dbSchema;

    final NamedParameterJdbcTemplate jdbcTemplate;

    final SnowflakeId snowflakeId = SnowflakeId.getInstance();

    final DataSource dataSource;

    private StringBuilder sqlInsertData() {
        StringBuilder sql = new StringBuilder();
        String textSymbol = "(" + com.xdp.inv.utils.StringUtils.generateSymbolByQuantity(21, "?") + ")";
        sql.append("INSERT INTO {db_schema}.lot_transaction( \n");
        sql.append("company_id, create_by, create_date, modified_date, status, update_by, version, \n");
        sql.append("id, inv_header, inv_transaction_id, lot_id, item_id, site_id, warehouse_id, \n");
        sql.append("unit, quantity, unit_cost, trans_code, expired_date, reason, action) \n");
        sql.append("VALUES ").append(textSymbol).append(" \n");

        return new StringBuilder(sql.toString().replace("{db_schema}", dbSchema));
    }

    private StringBuilder sqlUpdateData() {
        String sql = """
                UPDATE {db_schema}.lot_transaction SET \s
                update_by = ?, modified_date = ?, version = ?, status = ?, inv_header = ?, inv_transaction_id = ?, \s
                lot_id = ?, item_id = ?, site_id = ?, warehouse_id = ?, unit = ?, \s
                quantity = ?, unit_cost = ?, trans_code = ?, expired_date = ?, reason = ?, action = ? \s
                WHERE company_id = ? AND id = ? \s
                """;

        return new StringBuilder(sql.replace("{db_schema}", dbSchema));
    }

    public void processSaveAll(Connection connection, RequestContext context, List<LotTransactionDTO> DTOs) {
        if (ObjectUtils.isEmpty(DTOs)) {
            log.error("---> LotTransactionCustomRepo.processSaveAll() ---> not_found_data_save");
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

                for (LotTransactionDTO dto : DTOs) {
                    PreparedStatement ps = dto.isNew() ? psInsert : psUpdate;

                    if (dto.isNew()) {
                        dto.setId(Optional.ofNullable(dto.getId()).orElse(snowflakeId.nextId()));
                        insertPrePared(ps, context, dto);
                    } else {
                        updatePrePared(ps, context, dto);
                    }

                    ps.addBatch();
                    count++;

                    if (count % batchSize == 0) {
                        ps.executeBatch();
                    }
                }

                psInsert.executeBatch();
                psUpdate.executeBatch();

                log.info("---> LotTransactionCustomRepo.processSaveAll() ---> Count: {}", count);
            }
        } catch (SQLException e) {
            String message = Optional.ofNullable(e.getNextException())
                    .map(SQLException::getMessage)
                    .orElse(e.getMessage());
            String messageDetail = MessageContext.getMessage("common.data.error.when_save", new Object[]{message});
            log.error("---> LotTransactionCustomRepo.processSaveAll() ---> Error: {}", messageDetail);
            throw new BusinessException("1997", messageDetail, e.getMessage());
        } finally {
            // DataSourceUtils.releaseConnection(connection, dataSource);
        }
    }

    private void insertPrePared(PreparedStatement preparedStatement, RequestContext context, LotTransactionDTO dto) throws SQLException {
        preparedStatement.setObject(1, context.getCompanyId());
        preparedStatement.setObject(2, context.getRequester());
        preparedStatement.setObject(3, new Date(), Types.TIMESTAMP);
        preparedStatement.setObject(4, new Date(), Types.TIMESTAMP);
        preparedStatement.setObject(5, Optional.ofNullable(dto.getStatus()).orElse(ApplicationConstants.STATE_ACTIVE));
        preparedStatement.setObject(6, context.getRequester());
        preparedStatement.setObject(7, 0);
        preparedStatement.setObject(8, dto.getId());
        preparedStatement.setObject(9, dto.getInvHeader());
        preparedStatement.setObject(10, dto.getInvTransactionId());
        preparedStatement.setObject(11, dto.getLotId());
        preparedStatement.setObject(12, dto.getItemId());
        preparedStatement.setObject(13, dto.getSiteId());
        preparedStatement.setObject(14, dto.getWarehouseId());
        preparedStatement.setObject(15, dto.getUnit());
        preparedStatement.setObject(16, dto.getQuantity());
        preparedStatement.setObject(17, dto.getUnitCost());
        preparedStatement.setObject(18, dto.getTransCode());
        preparedStatement.setObject(19, dto.getExpiredDate(), Types.TIMESTAMP);
        preparedStatement.setObject(20, dto.getReason());
        preparedStatement.setObject(21, dto.getAction());
    }

    private void updatePrePared(PreparedStatement preparedStatement, RequestContext context, LotTransactionDTO dto) throws SQLException {
        preparedStatement.setObject(1, context.getRequester());
        preparedStatement.setObject(2, new Date(), Types.TIMESTAMP);
        preparedStatement.setObject(3, Optional.ofNullable(dto.getVersion()).orElse(0L) + 1);
        preparedStatement.setObject(4, dto.getStatus());
        preparedStatement.setObject(5, dto.getInvHeader());
        preparedStatement.setObject(6, dto.getInvTransactionId());
        preparedStatement.setObject(7, dto.getLotId());
        preparedStatement.setObject(8, dto.getItemId());
        preparedStatement.setObject(9, dto.getSiteId());
        preparedStatement.setObject(10, dto.getWarehouseId());
        preparedStatement.setObject(11, dto.getUnit());
        preparedStatement.setObject(12, dto.getQuantity());
        preparedStatement.setObject(13, dto.getUnitCost());
        preparedStatement.setObject(14, dto.getTransCode());
        preparedStatement.setObject(15, dto.getExpiredDate(), Types.TIMESTAMP);
        preparedStatement.setObject(16, dto.getReason());
        preparedStatement.setObject(17, dto.getAction());
        preparedStatement.setObject(18, context.getCompanyId());
        preparedStatement.setObject(19, dto.getId());
    }

    private StringBuilder sqlDeleteData() {
        String sql = "DELETE FROM {db_schema}.lot_transaction WHERE company_id = ? AND id = ?";
        return new StringBuilder(sql.replace("{db_schema}", dbSchema));
    }

    public void deleteByIds(RequestContext context, Set<Long> ids) {
        if (ObjectUtils.isEmpty(ids)) {
            log.error("---> LotTransactionCustomRepo.deleteByIds() ---> not_found_data_delete");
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
                log.info("---> BudgetTransactionCustomRepo.deleteByIds() ---> Count: {}", count);
            }

        } catch (SQLException e) {
            String message = Optional.ofNullable(e.getNextException())
                    .map(SQLException::getMessage)
                    .orElse(e.getMessage());
            String messageDetail = MessageContext.getMessage("common.data.error.when_delete", new Object[]{message});
            log.error("---> LotTransactionCustomRepo.deleteByIds() ---> Error: {}", messageDetail);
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
