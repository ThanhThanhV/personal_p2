package com.xdp.inv.repository.custom;

import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.StringUtils;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.utils.MessageContext;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.ObjectUtils;
import org.springframework.stereotype.Service;

import java.sql.*;
import java.util.Date;
import java.util.List;
import java.util.Optional;

@Service
@RequiredArgsConstructor
@Slf4j
@FieldDefaults(level = AccessLevel.PRIVATE)
public class InvTransactionCustomRepo extends AbstractSqlProvider {

    public String getName() {
        return InvTransactionCustomRepo.class.getSimpleName();
    }

    @Override
    public StringBuilder getInsertSql() {
        StringBuilder sql = new StringBuilder();
        String textSymbol = "(" + StringUtils.generateSymbolByQuantity(32, "?") + ")";
        sql.append("INSERT INTO {db_schema}.inv_transaction( \n");
        sql.append("company_id, create_by, create_date, modified_date, status, update_by, version, \n");
        sql.append("id, code, inv_header_id, lot_id, item_id, item_code, site_id, warehouse_id, \n");
        sql.append("credit, debit, coa_id, sob_id, location_id, location_path, location_type, ref_id, ref_code, ref_header_code, quantity, \n");
        sql.append("unit, unit_cost, total_amount, adjust_diff_amount, state, description) \n");
        sql.append("VALUES ").append(textSymbol).append(" \n");

        return new StringBuilder(sql.toString().replace("{db_schema}", getDBSchema()));
    }

    @Override
    public StringBuilder getUpdateSql() {
        String sql = """
                UPDATE {db_schema}.inv_transaction SET \s
                update_by = ?, modified_date = ?, version = ?, status = ?, lot_id = ?, item_id = ?, item_code = ?, \s
                site_id = ?, warehouse_id = ?, credit = ?, debit = ?, coa_id = ?, sob_id = ?, location_id = ?, location_path = ?, location_type = ?, \s
                ref_id = ?, ref_code = ?, ref_header_code = ?, quantity = ?, unit = ?, unit_cost = ?,
                total_amount = ?, adjust_diff_amount = ?, state = ?, description = ? \s
                WHERE company_id = ? AND id = ? \s
                """;

        return new StringBuilder(sql.replace("{db_schema}", getDBSchema()));
    }

    @Override
    public StringBuilder getDeleteSql() {
        String sql = "DELETE FROM {db_schema}.inv_transaction WHERE company_id = ? AND id = ?";
        return new StringBuilder(sql.replace("{db_schema}", getDBSchema()));
    }

    @Override
    public StringBuilder getDeleteOtherSql() {
        return null;
    }

    public void processSaveAll(Connection connection, RequestContext context, List<InvTransactionDTO> records) {
        XDPBaseBatchSaver.processSaveAll(
                connection,
                context,
                records,
                getName(),
                this,
                this::insertPrePared,
                this::updatePrePared,
                InvTransactionDTO::isNew, // Kiem tra dieu kien tao moi
                record -> record.setId(Optional.ofNullable(record.getId()).orElse(snowflakeId.nextId()))  // Bo sung them cua Insert neu chua co ID tu tao ID
        );
    }

    private void insertPrePared(PreparedStatement preparedStatement, RequestContext context, InvTransactionDTO dto) throws SQLException {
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
        preparedStatement.setObject(9, dto.getCode());
        preparedStatement.setObject(10, dto.getInvHeaderId());
        preparedStatement.setObject(11, dto.getLotId());
        preparedStatement.setObject(12, dto.getItemId());
        preparedStatement.setObject(13, dto.getItemCode());
        preparedStatement.setObject(14, dto.getSiteId());
        preparedStatement.setObject(15, dto.getWarehouseId());
        preparedStatement.setObject(16, dto.getCredit());
        preparedStatement.setObject(17, dto.getDebit());
        preparedStatement.setObject(18, dto.getCoaId());
        preparedStatement.setObject(19, dto.getSobId());
        preparedStatement.setObject(20, dto.getLocationId());
        preparedStatement.setObject(21, dto.getLocationPath());
        preparedStatement.setObject(22, dto.getLocationType());
        preparedStatement.setObject(23, dto.getRefId());
        preparedStatement.setObject(24, dto.getRefCode());
        preparedStatement.setObject(25, dto.getRefHeaderCode());
        preparedStatement.setObject(26, dto.getQuantity());
        preparedStatement.setObject(27, dto.getUnit());
        preparedStatement.setObject(28, dto.getUnitCost());
        preparedStatement.setObject(29, dto.getTotalAmount());
        preparedStatement.setObject(30, dto.getAdjustDiffAmount());
        preparedStatement.setObject(31, dto.getState());
        preparedStatement.setObject(32, dto.getDescription());
    }

    private void updatePrePared(PreparedStatement preparedStatement, RequestContext context, InvTransactionDTO dto) throws SQLException {
        preparedStatement.setObject(1, context.getRequester());
        preparedStatement.setObject(2, new Date(), Types.TIMESTAMP);
        preparedStatement.setObject(3, Optional.ofNullable(dto.getVersion()).orElse(0L) + 1);
        preparedStatement.setObject(4, dto.getStatus());
        preparedStatement.setObject(5, dto.getLotId());
        preparedStatement.setObject(6, dto.getItemId());
        preparedStatement.setObject(7, dto.getItemCode());
        preparedStatement.setObject(8, dto.getSiteId());
        preparedStatement.setObject(9, dto.getWarehouseId());
        preparedStatement.setObject(10, dto.getCredit());
        preparedStatement.setObject(11, dto.getDebit());
        preparedStatement.setObject(12, dto.getCoaId());
        preparedStatement.setObject(13, dto.getSobId());
        preparedStatement.setObject(14, dto.getLocationId());
        preparedStatement.setObject(15, dto.getLocationPath());
        preparedStatement.setObject(16, dto.getLocationType());
        preparedStatement.setObject(17, dto.getRefId());
        preparedStatement.setObject(18, dto.getRefCode());
        preparedStatement.setObject(19, dto.getRefHeaderCode());
        preparedStatement.setObject(20, dto.getQuantity());
        preparedStatement.setObject(21, dto.getUnit());
        preparedStatement.setObject(22, dto.getUnitCost());
        preparedStatement.setObject(23, dto.getTotalAmount());
        preparedStatement.setObject(24, dto.getAdjustDiffAmount());
        preparedStatement.setObject(25, dto.getState());
        preparedStatement.setObject(26, dto.getDescription());
        preparedStatement.setObject(27, context.getCompanyId());
        preparedStatement.setObject(28, dto.getId());
    }

    public StringBuilder getUpdateSqlByLot() {
        String sql = """
                UPDATE {db_schema}.inv_transaction SET \s
                update_by = ?, modified_date = ?, version = ?, status = ?, lot_id = ? \s
                WHERE company_id = ? AND id = ? \s
                """;

        return new StringBuilder(sql.replace("{db_schema}", getDBSchema()));
    }

    public void processUpdateByLot(Connection connection, RequestContext context, List<InvTransactionDTO> records) {
        if (ObjectUtils.isEmpty(records)) {
            throw new BusinessException(ApplicationConstants.ValidationCode.not_found_data_save);
        }

        // Connection connection = null;
        try {
            // connection = DataSourceUtils.getConnection(dataSource);
            try (PreparedStatement psUpdate = connection.prepareStatement(getUpdateSqlByLot().toString())) {
                int count = 0;
                int batchSize = 3500;

                for (InvTransactionDTO dto : records) {
                    updateLotPrePared(psUpdate, context, dto);
                    psUpdate.addBatch();
                    count++;

                    if (count % batchSize == 0) {
                        psUpdate.executeBatch();
                    }
                }

                psUpdate.executeBatch();
                log.info("---> InvTransactionCustomRepo.updateLotByIds() ---> Count: {}", count);
            }

        } catch (SQLException e) {
            String message = Optional.ofNullable(e.getNextException())
                    .map(SQLException::getMessage)
                    .orElse(e.getMessage());
            String messageDetail = MessageContext.getMessage(ApplicationConstants.ValidationCode.data_save_error_when_save.getMsg(), new Object[]{message});
            log.error("---> InvTransactionCustomRepo.updateLotByIds() ---> Error: {}", messageDetail);
            throw new BusinessException("1997", messageDetail, e.getMessage());
        } finally {
            // DataSourceUtils.releaseConnection(connection, dataSource);
        }
    }

    private void updateLotPrePared(PreparedStatement preparedStatement, RequestContext context, InvTransactionDTO dto) throws SQLException {
        preparedStatement.setObject(1, context.getRequester());
        preparedStatement.setObject(2, new Date(), Types.TIMESTAMP);
        preparedStatement.setObject(3, Optional.ofNullable(dto.getVersion()).orElse(0L) + 1);
        preparedStatement.setObject(4, dto.getStatus());
        preparedStatement.setObject(5, dto.getLotId());
        preparedStatement.setObject(6, context.getCompanyId());
        preparedStatement.setObject(7, dto.getId());
    }

}
