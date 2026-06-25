package com.xdp.inv.repository.custom;

import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.DbSanitizer;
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
import java.time.Instant;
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
        String textSymbol = "(" + StringUtils.generateSymbolByQuantity(36, "?") + ")";
        sql.append("INSERT INTO {db_schema}.inv_transaction( \n");
        sql.append("company_id, create_by, create_date, modified_date, status, update_by, version, \n");
        sql.append("id, code, inv_header_id, lot_id, item_id, item_code, site_id, warehouse_id, \n");
        sql.append("credit, debit, coa_id, sob_id, location_id, location_path, location_type, ref_id, ref_code, ref_header_code, quantity, \n");
        sql.append("unit, unit_cost, total_amount, adjust_diff_amount, state, description, \n");
        sql.append("lot_code, site_code, warehouse_code, location_code) \n");
        sql.append("VALUES ").append(textSymbol).append(" \n");

        return new StringBuilder(sql.toString().replace("{db_schema}", getDBSchema()));
    }

    @Override
    public StringBuilder getUpdateSql() {
        String sql = """
                UPDATE {db_schema}.inv_transaction SET \s
                update_by = ?, modified_date = ?, version = ?, status = ?, lot_id = ?, item_id = ?, item_code = ?, \s
                site_id = ?, warehouse_id = ?, credit = ?, debit = ?, coa_id = ?, sob_id = ?, location_id = ?, location_path = ?, location_type = ?, \s
                ref_id = ?, ref_code = ?, ref_header_code = ?, quantity = ?, unit = ?, unit_cost = ?, \s
                total_amount = ?, adjust_diff_amount = ?, state = ?, description = ?, \s
                lot_code = ?, site_code = ?, warehouse_code = ?, location_code = ? \s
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

    private void insertPrePared(PreparedStatement ps, RequestContext context, InvTransactionDTO dto) throws SQLException {
        Timestamp createdAt = new Timestamp(System.currentTimeMillis());
        Timestamp updatedAt = new Timestamp(createdAt.getTime() + 1);

        ps.setObject(1, context.getCompanyId());
        ps.setObject(2, DbSanitizer.clean(Optional.ofNullable(dto.getCreateBy()).orElse(context.getRequester())));
        ps.setObject(3, createdAt, Types.TIMESTAMP);
        ps.setObject(4, updatedAt, Types.TIMESTAMP);
        ps.setObject(5, Optional.ofNullable(dto.getStatus()).orElse(ApplicationConstants.STATE_ACTIVE));
        ps.setObject(6, DbSanitizer.clean(Optional.ofNullable(dto.getUpdateBy()).orElse(context.getRequester())));
        ps.setObject(7, 0);
        ps.setObject(8, dto.getId());
        ps.setObject(9, DbSanitizer.clean(dto.getCode()));
        ps.setObject(10, dto.getInvHeaderId());
        ps.setObject(11, dto.getLotId());
        ps.setObject(12, dto.getItemId());
        ps.setObject(13, DbSanitizer.clean(dto.getItemCode()));
        ps.setObject(14, dto.getSiteId());
        ps.setObject(15, dto.getWarehouseId());
        ps.setObject(16, DbSanitizer.clean(dto.getCredit()));
        ps.setObject(17, DbSanitizer.clean(dto.getDebit()));
        ps.setObject(18, dto.getCoaId());
        ps.setObject(19, dto.getSobId());
        ps.setObject(20, dto.getLocationId());
        ps.setObject(21, DbSanitizer.clean(dto.getLocationPath()));
        ps.setObject(22, DbSanitizer.clean(dto.getLocationType()));
        ps.setObject(23, dto.getRefId());
        ps.setObject(24, DbSanitizer.clean(dto.getRefCode()));
        ps.setObject(25, DbSanitizer.clean(dto.getRefHeaderCode()));
        ps.setObject(26, dto.getQuantity());
        ps.setObject(27, DbSanitizer.clean(dto.getUnit()));
        ps.setObject(28, dto.getUnitCost());
        ps.setObject(29, dto.getTotalAmount());
        ps.setObject(30, dto.getAdjustDiffAmount());
        ps.setObject(31, DbSanitizer.clean(dto.getState()));
        ps.setObject(32, DbSanitizer.clean(dto.getDescription()));
        // Code columns
        ps.setObject(33, DbSanitizer.clean(dto.getLotCode()));
        ps.setObject(34, DbSanitizer.clean(dto.getSiteCode()));
        ps.setObject(35, DbSanitizer.clean(dto.getWarehouseCode()));
        ps.setObject(36, DbSanitizer.clean(dto.getLocationCode()));
    }

    private void updatePrePared(PreparedStatement ps, RequestContext context, InvTransactionDTO dto) throws SQLException {
        Timestamp now = new Timestamp(System.currentTimeMillis());

        ps.setObject(1, DbSanitizer.clean(context.getRequester()));
        ps.setObject(2, now, Types.TIMESTAMP);
        ps.setObject(3, Optional.ofNullable(dto.getVersion()).orElse(0L) + 1);
        ps.setObject(4, dto.getStatus());
        ps.setObject(5, dto.getLotId());
        ps.setObject(6, dto.getItemId());
        ps.setObject(7, DbSanitizer.clean(dto.getItemCode()));
        ps.setObject(8, dto.getSiteId());
        ps.setObject(9, dto.getWarehouseId());
        ps.setObject(10, DbSanitizer.clean(dto.getCredit()));
        ps.setObject(11, DbSanitizer.clean(dto.getDebit()));
        ps.setObject(12, dto.getCoaId());
        ps.setObject(13, dto.getSobId());
        ps.setObject(14, dto.getLocationId());
        ps.setObject(15, DbSanitizer.clean(dto.getLocationPath()));
        ps.setObject(16, DbSanitizer.clean(dto.getLocationType()));
        ps.setObject(17, dto.getRefId());
        ps.setObject(18, DbSanitizer.clean(dto.getRefCode()));
        ps.setObject(19, DbSanitizer.clean(dto.getRefHeaderCode()));
        ps.setObject(20, dto.getQuantity());
        ps.setObject(21, DbSanitizer.clean(dto.getUnit()));
        ps.setObject(22, dto.getUnitCost());
        ps.setObject(23, dto.getTotalAmount());
        ps.setObject(24, dto.getAdjustDiffAmount());
        ps.setObject(25, DbSanitizer.clean(dto.getState()));
        ps.setObject(26, DbSanitizer.clean(dto.getDescription()));
        // Code columns
        ps.setObject(27, DbSanitizer.clean(dto.getLotCode()));
        ps.setObject(28, DbSanitizer.clean(dto.getSiteCode()));
        ps.setObject(29, DbSanitizer.clean(dto.getWarehouseCode()));
        ps.setObject(30, DbSanitizer.clean(dto.getLocationCode()));
        // Where clause params
        ps.setObject(31, context.getCompanyId());
        ps.setObject(32, dto.getId());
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
        Timestamp now = new Timestamp(System.currentTimeMillis());

        preparedStatement.setObject(1, context.getRequester());
        preparedStatement.setObject(2, now, Types.TIMESTAMP);
        preparedStatement.setObject(3, Optional.ofNullable(dto.getVersion()).orElse(0L) + 1);
        preparedStatement.setObject(4, dto.getStatus());
        preparedStatement.setObject(5, dto.getLotId());
        preparedStatement.setObject(6, context.getCompanyId());
        preparedStatement.setObject(7, dto.getId());
    }

}
