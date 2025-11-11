package com.xdp.inv.repository.custom;

import com.xdp.inv.utils.ApplicationConstants;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.utils.SnowflakeId;
import com.xdp.scm_inv.sdk.dto.LotMasterDTO;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.datasource.DataSourceUtils;
import org.springframework.stereotype.Service;

import javax.sql.DataSource;
import java.sql.*;
import java.util.Date;
import java.util.List;
import java.util.Optional;
import java.util.Set;

@Service
@RequiredArgsConstructor
@Slf4j
@FieldDefaults(level = AccessLevel.PRIVATE)
public class LotMasterCustomRepo implements XDPBaseSqlProvider {

    @Value("${DB_SCHEMA:scm_inv_service}")
    String dbSchema;

    final SnowflakeId snowflakeId = SnowflakeId.getInstance();

    final DataSource dataSource;

    @Override
    public StringBuilder getInsertSql() {
        StringBuilder sql = new StringBuilder();
        String textSymbol = "(" + com.xdp.inv.utils.StringUtils.generateSymbolByQuantity(28, "?") + ")";
        sql.append("INSERT INTO {db_schema}.lot_master( \n");
        sql.append("company_id, create_by, create_date, modified_date, status, update_by, version, \n");
        sql.append("id, code, trans_code, type, inv_header_id, inv_transaction_id, index, \n");
        sql.append("item_code, item_id, site_id, warehouse_id, receiver_date, expired_date, \n");
        sql.append("location_id, location_code, quantity, available, unit, unit_cost, total_amount, description) \n");
        sql.append("VALUES ").append(textSymbol).append(" \n");

        return new StringBuilder(sql.toString().replace("{db_schema}", dbSchema));
    }

    @Override
    public StringBuilder getUpdateSql() {
        String sql = """
                UPDATE {db_schema}.lot_master SET \s
                update_by = ?, modified_date = ?, version = ?, status = ?, code = ?, trans_code = ?, \s
                type = ?, inv_header_id = ?, inv_transaction_id = ?, index = ?, item_code = ?, item_id = ?, \s
                site_id = ?, warehouse_id = ?, receiver_date = ?, expired_date = ?, \s
                location_id = ?, location_code = ?, quantity = ?, available = ?, unit = ?, unit_cost = ?, total_amount = ?, description = ? \s
                WHERE company_id = ? AND id = ? \s
                """;

        return new StringBuilder(sql.replace("{db_schema}", dbSchema));
    }

    @Override
    public StringBuilder getDeleteSql() {
        String sql = "DELETE FROM {db_schema}.lot_master WHERE company_id = ? AND id = ?";
        return new StringBuilder(sql.replace("{db_schema}", dbSchema));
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
                LotMasterCustomRepo.class.getSimpleName(),
                this,
                this::insertPrePared,
                this::updatePrePared,
                LotMasterDTO::isNew, // Kiem tra dieu kien tao moi
                record -> record.setId(Optional.ofNullable(record.getId()).orElse(snowflakeId.nextId()))  // Bo sung them cua Insert neu chua co ID tu tao ID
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
                    LotMasterCustomRepo.class.getSimpleName(),
                    this,
                    this::deletePrepared
            );
        } finally {
            DataSourceUtils.releaseConnection(connection, dataSource);
        }
    }

    private void insertPrePared(PreparedStatement preparedStatement, RequestContext context, LotMasterDTO dto) throws SQLException {
        Timestamp createdAt = new Timestamp(System.currentTimeMillis());
        Timestamp updatedAt = new Timestamp(createdAt.getTime() + 1);

        preparedStatement.setObject(1, context.getCompanyId());
        preparedStatement.setObject(2, context.getRequester());
        preparedStatement.setObject(3, createdAt, Types.TIMESTAMP);
        preparedStatement.setObject(4, updatedAt, Types.TIMESTAMP);
        preparedStatement.setObject(5, Optional.ofNullable(dto.getStatus()).orElse(ApplicationConstants.STATE_ACTIVE));
        preparedStatement.setObject(6, context.getRequester());
        preparedStatement.setObject(7, 0);
        preparedStatement.setObject(8, dto.getId());
        preparedStatement.setObject(9, dto.getCode());
        preparedStatement.setObject(10, dto.getTransCode());
        preparedStatement.setObject(11, dto.getType());
        preparedStatement.setObject(12, dto.getInvHeaderId());
        preparedStatement.setObject(13, dto.getInvTransactionId());
        preparedStatement.setObject(14, dto.getIndex());
        preparedStatement.setObject(15, dto.getItemCode());
        preparedStatement.setObject(16, dto.getItemId());
        preparedStatement.setObject(17, dto.getSiteId());
        preparedStatement.setObject(18, dto.getWarehouseId());
        preparedStatement.setObject(19, dto.getReceiverDate(), Types.TIMESTAMP);
        preparedStatement.setObject(20, dto.getExpiredDate(), Types.TIMESTAMP);
        preparedStatement.setObject(21, dto.getLocationId());
        preparedStatement.setObject(22, dto.getLocationCode());
        preparedStatement.setObject(23, dto.getQuantity());
        preparedStatement.setObject(24, dto.getAvailable());
        preparedStatement.setObject(25, dto.getUnit());
        preparedStatement.setObject(26, dto.getUnitCost());
        preparedStatement.setObject(27, dto.getTotalAmount());
        preparedStatement.setObject(28, dto.getDescription());
    }

    private void updatePrePared(PreparedStatement preparedStatement, RequestContext context, LotMasterDTO dto) throws SQLException {
        preparedStatement.setObject(1, context.getRequester());
        preparedStatement.setObject(2, new Date(), Types.TIMESTAMP);
        preparedStatement.setObject(3, Optional.ofNullable(dto.getVersion()).orElse(0L) + 1);
        preparedStatement.setObject(4, dto.getStatus());
        preparedStatement.setObject(5, dto.getCode());
        preparedStatement.setObject(6, dto.getTransCode());
        preparedStatement.setObject(7, dto.getType());
        preparedStatement.setObject(8, dto.getInvHeaderId());
        preparedStatement.setObject(9, dto.getInvTransactionId());
        preparedStatement.setObject(10, dto.getIndex());
        preparedStatement.setObject(11, dto.getItemCode());
        preparedStatement.setObject(12, dto.getItemId());
        preparedStatement.setObject(13, dto.getSiteId());
        preparedStatement.setObject(14, dto.getWarehouseId());
        preparedStatement.setObject(15, dto.getReceiverDate(), Types.TIMESTAMP);
        preparedStatement.setObject(16, dto.getExpiredDate(), Types.TIMESTAMP);
        preparedStatement.setObject(17, dto.getLocationId());
        preparedStatement.setObject(18, dto.getLocationCode());
        preparedStatement.setObject(19, dto.getQuantity());
        preparedStatement.setObject(20, dto.getAvailable());
        preparedStatement.setObject(21, dto.getUnit());
        preparedStatement.setObject(22, dto.getUnitCost());
        preparedStatement.setObject(23, dto.getTotalAmount());
        preparedStatement.setObject(24, dto.getDescription());
        preparedStatement.setObject(25, context.getCompanyId());
        preparedStatement.setObject(26, dto.getId());
    }

    private void deletePrepared(PreparedStatement ps, RequestContext context, Long id) throws SQLException {
        ps.setLong(1, context.getCompanyId());
        ps.setLong(2, id);
    }

}
