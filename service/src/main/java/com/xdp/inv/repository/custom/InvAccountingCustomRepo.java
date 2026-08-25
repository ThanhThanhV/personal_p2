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
import java.util.Map;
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
        String textSymbol = "(" + StringUtils.generateSymbolByQuantity(19, "?") + ")";
        sql.append("INSERT INTO {db_schema}.inv_accounting( \n");
        sql.append("company_id, create_by, create_date, modified_date, status, update_by, version, \n");
        sql.append("id, inv_transaction_id, accounting, segment_id, type, ref_type, amount, coa_id, sob_id, description, hash, secondary_cost_element_id) \n");
        sql.append("VALUES ").append(textSymbol).append(" \n");

        return new StringBuilder(sql.toString().replace("{db_schema}", getDBSchema()));
    }

    @Override
    public StringBuilder getUpdateSql() {
        String sql = """
                UPDATE {db_schema}.inv_accounting SET \s
                update_by = ?, modified_date = ?, version = ?, status = ?, \s
                amount = ?, coa_id = ?, sob_id = ?, description = ?, hash = ?, secondary_cost_element_id = ? \s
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

        preparedStatement.setObject(1, context.getCompanyId());
        preparedStatement.setObject(2, Optional.ofNullable(dto.getCreateBy()).orElse(context.getRequester()));
        preparedStatement.setObject(3, createdAt, Types.TIMESTAMP);
        preparedStatement.setObject(4, updatedAt, Types.TIMESTAMP);
        preparedStatement.setObject(5, Optional.ofNullable(dto.getStatus()).orElse(ApplicationConstants.STATE_ACTIVE));
        preparedStatement.setObject(6, Optional.ofNullable(dto.getUpdateBy()).orElse(context.getRequester()));
        preparedStatement.setObject(7, 0);
        preparedStatement.setObject(8, dto.getId());
        preparedStatement.setObject(9, dto.getInvTransactionId());
        preparedStatement.setObject(10, dto.getAccounting());
        preparedStatement.setObject(11, dto.getSegmentId());
        preparedStatement.setObject(12, dto.getType());
        preparedStatement.setObject(13, dto.getRefType());
        preparedStatement.setObject(14, dto.getAmount());
        preparedStatement.setObject(15, dto.getCoaId());
        preparedStatement.setObject(16, dto.getSobId());
        preparedStatement.setObject(17, dto.getDescription());
        preparedStatement.setObject(18, dto.getHash());
        preparedStatement.setObject(19, dto.getSecondaryCostElementId() );
    }

    private void updatePrePared(PreparedStatement preparedStatement, RequestContext context, InvAccountingDTO dto) throws SQLException {
        Timestamp now = new Timestamp(System.currentTimeMillis());
        int index = 1;
        preparedStatement.setObject(index++, context.getRequester());
        preparedStatement.setObject(index++, now, Types.TIMESTAMP);
        preparedStatement.setObject(index++, Optional.ofNullable(dto.getVersion()).orElse(0L) + 1);
        preparedStatement.setObject(index++, dto.getStatus());
        preparedStatement.setObject(index++, dto.getAmount());
        preparedStatement.setObject(index++, dto.getCoaId());
        preparedStatement.setObject(index++, dto.getSobId());
        preparedStatement.setObject(index++, dto.getDescription());
        preparedStatement.setObject(index++, dto.getHash());
        preparedStatement.setObject(index++, dto.getSecondaryCostElementId());
        preparedStatement.setObject(index++, context.getCompanyId());
        preparedStatement.setObject(index, dto.getId());
    }

    /** Cập nhật hai bút toán kho chính bằng giá chuẩn; không đụng dòng COGS/variance. */
    public void updateStandardCostAmounts(
            Connection connection, RequestContext context, Map<Long, java.math.BigDecimal> amounts) {
        if (amounts == null || amounts.isEmpty()) {
            return;
        }
        String sql = """
                UPDATE {db_schema}.inv_accounting
                SET amount = ?, update_by = ?, modified_date = ?, version = COALESCE(version, 0) + 1
                WHERE company_id = ? AND inv_transaction_id = ?
                  AND ref_type IS NULL AND status <> 0
                """.replace("{db_schema}", getDBSchema());
        try (PreparedStatement ps = connection.prepareStatement(sql)) {
            Timestamp now = new Timestamp(System.currentTimeMillis());
            for (Map.Entry<Long, java.math.BigDecimal> entry : amounts.entrySet()) {
                ps.setObject(1, entry.getValue());
                ps.setObject(2, context.getRequester());
                ps.setObject(3, now, Types.TIMESTAMP);
                ps.setObject(4, context.getCompanyId());
                ps.setObject(5, entry.getKey());
                ps.addBatch();
            }
            ps.executeBatch();
        } catch (SQLException e) {
            throw new com.xdp.lib.exceptions.BusinessException(
                    ApplicationConstants.ValidationCode.data_save_error_when_save);
        }
    }

}
