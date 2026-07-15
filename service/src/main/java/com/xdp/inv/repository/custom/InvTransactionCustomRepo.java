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
        String textSymbol = "(" + StringUtils.generateSymbolByQuantity(35, "?") + ")";
        sql.append("INSERT INTO {db_schema}.inv_transaction( \n");
        sql.append("company_id, create_by, create_date, modified_date, status, update_by, version, \n");
        sql.append("id, code, inv_header_id, lot_code, item_code, site_code, warehouse_code, \n");
        sql.append("credit, debit, coa_id, sob_id, location_code, location_path, location_type, ref_id, ref_code, ref_header_code, quantity, \n");
        sql.append("unit, item_packaging_id, packaging_code, packaging_barcode, packaging_selection_source, \n");
        sql.append("unit_cost, total_amount, adjust_diff_amount, state, description) \n");
        sql.append("VALUES ").append(textSymbol).append(" \n");

        return new StringBuilder(sql.toString().replace("{db_schema}", getDBSchema()));
    }

    @Override
    public StringBuilder getUpdateSql() {
        String sql = """
                UPDATE {db_schema}.inv_transaction SET \s
                update_by = ?, modified_date = ?, version = ?, status = ?, lot_code = ?, item_code = ?, \s
                site_code = ?, warehouse_code = ?, credit = ?, debit = ?, coa_id = ?, sob_id = ?, location_code = ?, location_path = ?, location_type = ?, \s
                ref_id = ?, ref_code = ?, ref_header_code = ?, quantity = ?, unit = ?,
                item_packaging_id = ?, packaging_code = ?, packaging_barcode = ?, packaging_selection_source = ?, unit_cost = ?,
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
        ps.setObject(11, DbSanitizer.clean(dto.getLotCode()));
        ps.setObject(12, DbSanitizer.clean(dto.getItemCode()));
        ps.setObject(13, DbSanitizer.clean(dto.getSiteCode()));
        ps.setObject(14, DbSanitizer.clean(dto.getWarehouseCode()));
        ps.setObject(15, DbSanitizer.clean(dto.getCredit()));
        ps.setObject(16, DbSanitizer.clean(dto.getDebit()));
        ps.setObject(17, dto.getCoaId());
        ps.setObject(18, dto.getSobId());
        ps.setObject(19, DbSanitizer.clean(dto.getLocationCode()));
        ps.setObject(20, DbSanitizer.clean(dto.getLocationPath()));
        ps.setObject(21, DbSanitizer.clean(dto.getLocationType()));
        ps.setObject(22, dto.getRefId());
        ps.setObject(23, DbSanitizer.clean(dto.getRefCode()));
        ps.setObject(24, DbSanitizer.clean(dto.getRefHeaderCode()));
        ps.setObject(25, dto.getQuantity());
        ps.setObject(26, DbSanitizer.clean(dto.getUnit()));
        ps.setObject(27, dto.getItemPackagingId());
        ps.setObject(28, DbSanitizer.clean(dto.getPackagingCode()));
        ps.setObject(29, DbSanitizer.clean(dto.getPackagingBarcode()));
        ps.setObject(30, DbSanitizer.clean(dto.getPackagingSelectionSource()));
        ps.setObject(31, dto.getUnitCost());
        ps.setObject(32, dto.getTotalAmount());
        ps.setObject(33, dto.getAdjustDiffAmount());
        ps.setObject(34, DbSanitizer.clean(dto.getState()));
        ps.setObject(35, DbSanitizer.clean(dto.getDescription()));
    }

    private void updatePrePared(PreparedStatement ps, RequestContext context, InvTransactionDTO dto) throws SQLException {
        Timestamp now = new Timestamp(System.currentTimeMillis());

        ps.setObject(1, DbSanitizer.clean(context.getRequester()));
        ps.setObject(2, now, Types.TIMESTAMP);
        ps.setObject(3, Optional.ofNullable(dto.getVersion()).orElse(0L) + 1);
        ps.setObject(4, dto.getStatus());
        ps.setObject(5, DbSanitizer.clean(dto.getLotCode()));
        ps.setObject(6, DbSanitizer.clean(dto.getItemCode()));
        ps.setObject(7, DbSanitizer.clean(dto.getSiteCode()));
        ps.setObject(8, DbSanitizer.clean(dto.getWarehouseCode()));
        ps.setObject(9, DbSanitizer.clean(dto.getCredit()));
        ps.setObject(10, DbSanitizer.clean(dto.getDebit()));
        ps.setObject(11, dto.getCoaId());
        ps.setObject(12, dto.getSobId());
        ps.setObject(13, DbSanitizer.clean(dto.getLocationCode()));
        ps.setObject(14, DbSanitizer.clean(dto.getLocationPath()));
        ps.setObject(15, DbSanitizer.clean(dto.getLocationType()));
        ps.setObject(16, dto.getRefId());
        ps.setObject(17, DbSanitizer.clean(dto.getRefCode()));
        ps.setObject(18, DbSanitizer.clean(dto.getRefHeaderCode()));
        ps.setObject(19, dto.getQuantity());
        ps.setObject(20, DbSanitizer.clean(dto.getUnit()));
        ps.setObject(21, dto.getItemPackagingId());
        ps.setObject(22, DbSanitizer.clean(dto.getPackagingCode()));
        ps.setObject(23, DbSanitizer.clean(dto.getPackagingBarcode()));
        ps.setObject(24, DbSanitizer.clean(dto.getPackagingSelectionSource()));
        ps.setObject(25, dto.getUnitCost());
        ps.setObject(26, dto.getTotalAmount());
        ps.setObject(27, dto.getAdjustDiffAmount());
        ps.setObject(28, DbSanitizer.clean(dto.getState()));
        ps.setObject(29, DbSanitizer.clean(dto.getDescription()));
        ps.setObject(30, context.getCompanyId());
        ps.setObject(31, dto.getId());
    }

    public StringBuilder getUpdateSqlByLot() {
        String sql = """
                UPDATE {db_schema}.inv_transaction SET \s
                update_by = ?, modified_date = ?, version = ?, status = ?, lot_code = ? \s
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
        preparedStatement.setObject(5, DbSanitizer.clean(dto.getLotCode()));
        preparedStatement.setObject(6, context.getCompanyId());
        preparedStatement.setObject(7, dto.getId());
    }

}
