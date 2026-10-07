package com.xdp.inv.repository.custom;

import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.StringUtils;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.dto.InvAccountingDTO;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.sql.*;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

@Service
@RequiredArgsConstructor
@Slf4j
@FieldDefaults(level = AccessLevel.PRIVATE)
public class InvAccountingCustomRepo extends AbstractSqlProvider {

    public String getName() {
        return InvAccountingCustomRepo.class.getSimpleName();
    }

    @Override
    public StringBuilder getInsertSql() {
        StringBuilder sql = new StringBuilder();
        String textSymbol = "(" + StringUtils.generateSymbolByQuantity(20, "?") + ")";
        sql.append("INSERT INTO {db_schema}.inv_accounting( \n");
        sql.append("company_id, create_by, create_date, modified_date, status, update_by, version, \n");
        sql.append("id, inv_transaction_id, lot_transaction_id, accounting, segment_id, type, ref_type, amount, coa_id, sob_id, description, hash, secondary_cost_element_id) \n");
        sql.append("VALUES ").append(textSymbol).append(" \n");

        return new StringBuilder(sql.toString().replace("{db_schema}", getDBSchema()));
    }

    @Override
    public StringBuilder getUpdateSql() {
        String sql = """
                UPDATE {db_schema}.inv_accounting SET \s
                update_by = ?, modified_date = ?, version = ?, status = ?, \s
                inv_transaction_id = ?, lot_transaction_id = ?, accounting = ?, segment_id = ?, type = ?, ref_type = ?, amount = ?, coa_id = ?, sob_id = ?, description = ?, hash = ?, secondary_cost_element_id = ? \s
                WHERE company_id = ? AND id = ? \s
                """;

        return new StringBuilder(sql.replace("{db_schema}", getDBSchema()));
    }

    @Override
    public StringBuilder getDeleteSql() {
        String sql = "DELETE FROM {db_schema}.inv_accounting WHERE company_id = ? AND id = ?";
        return new StringBuilder(sql.replace("{db_schema}", getDBSchema()));
    }

    @Override
    public StringBuilder getDeleteOtherSql() {
        String sql = "DELETE FROM {db_schema}.inv_accounting WHERE company_id = ? AND inv_transaction_id = ?";
        return new StringBuilder(sql.replace("{db_schema}", getDBSchema()));
    }

    public void processSaveAll(Connection connection, RequestContext context, List<InvAccountingDTO> records) {
        XDPBaseBatchSaver.processSaveAll(
                connection,
                context,
                records,
                getName(),
                this,
                this::insertPrePared,
                this::updatePrePared,
                InvAccountingDTO::isNew, // Kiem tra dieu kien tao moi
                record -> record.setId(Optional.ofNullable(record.getId()).orElse(snowflakeId.nextId()))  // Bo sung them cua Insert neu chua co ID tu tao ID
        );
    }

    private void insertPrePared(PreparedStatement preparedStatement, RequestContext context, InvAccountingDTO dto) throws SQLException {
        Timestamp createdAt = new Timestamp(System.currentTimeMillis());
        Timestamp updatedAt = new Timestamp(createdAt.getTime() + 1);

        JdbcParameterBinder.bind(preparedStatement,
                context.getCompanyId(),
                Optional.ofNullable(dto.getCreateBy()).orElse(context.getRequester()),
                JdbcParameterBinder.typed(createdAt, Types.TIMESTAMP),
                JdbcParameterBinder.typed(updatedAt, Types.TIMESTAMP),
                Optional.ofNullable(dto.getStatus()).orElse(ApplicationConstants.STATE_ACTIVE),
                Optional.ofNullable(dto.getUpdateBy()).orElse(context.getRequester()),
                0,
                dto.getId(),
                dto.getInvTransactionId(),
                dto.getLotTransactionId(),
                dto.getAccounting(),
                dto.getSegmentId(),
                dto.getType(),
                dto.getRefType(),
                dto.getAmount(),
                dto.getCoaId(),
                dto.getSobId(),
                dto.getDescription(),
                dto.getHash(),
                dto.getSecondaryCostElementId() );
    }

    private void updatePrePared(PreparedStatement preparedStatement, RequestContext context, InvAccountingDTO dto) throws SQLException {
        Timestamp now = new Timestamp(System.currentTimeMillis());
        JdbcParameterBinder.bind(preparedStatement,
                context.getRequester(),
                JdbcParameterBinder.typed(now, Types.TIMESTAMP),
                Optional.ofNullable(dto.getVersion()).orElse(0L) + 1,
                dto.getStatus(),
                dto.getInvTransactionId(),
                dto.getLotTransactionId(),
                dto.getAccounting(),
                dto.getSegmentId(),
                dto.getType(),
                dto.getRefType(),
                dto.getAmount(),
                dto.getCoaId(),
                dto.getSobId(),
                dto.getDescription(),
                dto.getHash(),
                dto.getSecondaryCostElementId(),
                context.getCompanyId(),
                dto.getId());
    }

}
