package com.xdp.inv.repository.custom;

import com.xdp.inv.utils.ApplicationConstants;
import com.xdp.inv.utils.StringUtils;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.utils.SnowflakeId;
import com.xdp.scm_inv.sdk.dto.InvAccountingDTO;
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
public class InvAccountingCustomRepo implements XDPBaseSqlProvider {

    @Value("${DB_SCHEMA:scm_inv_service}")
    String dbSchema;

    final SnowflakeId snowflakeId = SnowflakeId.getInstance();

    final DataSource dataSource;

    @Override
    public StringBuilder getInsertSql() {
        StringBuilder sql = new StringBuilder();
        String textSymbol = "(" + StringUtils.generateSymbolByQuantity(17, "?") + ")";
        sql.append("INSERT INTO {db_schema}.inv_accounting( \n");
        sql.append("company_id, create_by, create_date, modified_date, status, update_by, version, \n");
        sql.append("id, inv_transaction_id, accounting, segment_id, type, amount, coa_id, sob_id, description, hash) \n");
        sql.append("VALUES ").append(textSymbol).append(" \n");

        return new StringBuilder(sql.toString().replace("{db_schema}", dbSchema));
    }

    @Override
    public StringBuilder getUpdateSql() {
        String sql = """
                UPDATE {db_schema}.inv_accounting SET \s
                update_by = ?, modified_date = ?, version = ?, status = ?, \s
                inv_transaction_id = ?, accounting = ?, segment_id = ?, type = ?, amount = ?, coa_id = ?, sob_id = ?, description = ?, hash = ? \s
                WHERE company_id = ? AND id = ? \s
                """;

        return new StringBuilder(sql.replace("{db_schema}", dbSchema));
    }

    @Override
    public StringBuilder getDeleteSql() {
        String sql = "DELETE FROM {db_schema}.inv_accounting WHERE company_id = ? AND id = ?";
        return new StringBuilder(sql.replace("{db_schema}", dbSchema));
    }

    @Override
    public StringBuilder getDeleteOtherSql() {
        String sql = "DELETE FROM {db_schema}.inv_accounting WHERE company_id = ? AND inv_transaction_id = ?";
        return new StringBuilder(sql.replace("{db_schema}", dbSchema));
    }

    public void deleteByIds(Connection connection, RequestContext context, Set<Long> ids) {
        XDPBaseBatchSaver.processDeleteAll(
                connection,
                context,
                ids,
                InvAccountingCustomRepo.class.getSimpleName(),
                this,
                this::deletePrepared
        );
    }

    public void processSaveAll(Connection connection, RequestContext context, List<InvAccountingDTO> records) {
        XDPBaseBatchSaver.processSaveAll(
                connection,
                context,
                records,
                InvAccountingCustomRepo.class.getSimpleName(),
                this,
                this::insertPrePared,
                this::updatePrePared,
                InvAccountingDTO::isNew, // Kiem tra dieu kien tao moi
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
                    InvAccountingCustomRepo.class.getSimpleName(),
                    this,
                    this::deletePrepared
            );
        } finally {
            DataSourceUtils.releaseConnection(connection, dataSource);
        }
    }

    public void deleteByTransactionIds(Connection connection, RequestContext context, Set<Long> transactionIds) {
        XDPBaseBatchSaver.processDeleteAllOther(
                connection,
                context,
                transactionIds,
                InvAccountingCustomRepo.class.getSimpleName(),
                this,
                this::deletePrepared,
                false
        );
    }

    private void insertPrePared(PreparedStatement preparedStatement, RequestContext context, InvAccountingDTO dto) throws SQLException {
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
        preparedStatement.setObject(9, dto.getInvTransactionId());
        preparedStatement.setObject(10, dto.getAccounting());
        preparedStatement.setObject(11, dto.getSegmentId());
        preparedStatement.setObject(12, dto.getType());
        preparedStatement.setObject(13, dto.getAmount());
        preparedStatement.setObject(14, dto.getCoaId());
        preparedStatement.setObject(15, dto.getSobId());
        preparedStatement.setObject(16, dto.getDescription());
        preparedStatement.setObject(17, dto.getHash());
    }

    private void updatePrePared(PreparedStatement preparedStatement, RequestContext context, InvAccountingDTO dto) throws SQLException {
        preparedStatement.setObject(1, context.getRequester());
        preparedStatement.setObject(2, new Date(), Types.TIMESTAMP);
        preparedStatement.setObject(3, Optional.ofNullable(dto.getVersion()).orElse(0L) + 1);
        preparedStatement.setObject(4, dto.getStatus());
        preparedStatement.setObject(5, dto.getInvTransactionId());
        preparedStatement.setObject(6, dto.getAccounting());
        preparedStatement.setObject(7, dto.getSegmentId());
        preparedStatement.setObject(8, dto.getType());
        preparedStatement.setObject(9, dto.getAmount());
        preparedStatement.setObject(10, dto.getCoaId());
        preparedStatement.setObject(11, dto.getSobId());
        preparedStatement.setObject(12, dto.getDescription());
        preparedStatement.setObject(13, dto.getHash());
        preparedStatement.setObject(14, context.getCompanyId());
        preparedStatement.setObject(15, dto.getId());
    }

    private void deletePrepared(PreparedStatement ps, RequestContext context, Long id) throws SQLException {
        ps.setLong(1, context.getCompanyId());
        ps.setLong(2, id);
    }

}
