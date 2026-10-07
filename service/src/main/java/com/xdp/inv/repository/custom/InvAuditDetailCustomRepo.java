package com.xdp.inv.repository.custom;

import com.xdp.inv.model.InvAuditDetail;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.DbSanitizer;
import lombok.AccessLevel;
import lombok.experimental.FieldDefaults;
import org.springframework.stereotype.Service;

import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.util.List;
import java.util.Optional;

/**
 * Custom batch repository cho inv_audit_detail.
 * Chua duoc dung cho create/update cua InvAuditService; san sang de gan vao
 * cung transaction voi custom repository cua inv_header va inv_transaction.
 */
@Service
@FieldDefaults(level = AccessLevel.PRIVATE)
public class InvAuditDetailCustomRepo extends AbstractSqlProvider {

    @Override
    public String getName() {
        return InvAuditDetailCustomRepo.class.getSimpleName();
    }

    @Override
    public StringBuilder getInsertSql() {
        return new StringBuilder("""
                INSERT INTO {db_schema}.inv_audit_detail (
                    company_id, create_by, create_date, modified_date, status, update_by, version,
                    id, audit_id, item_id, lot_id, audit_quantity, available, discrepancy,
                    reason, state, unit, unit_cost, total_amount
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """.replace("{db_schema}", getDBSchema()));
    }

    @Override
    public StringBuilder getUpdateSql() {
        return new StringBuilder("""
                UPDATE {db_schema}.inv_audit_detail SET
                    update_by = ?, modified_date = ?, version = ?, status = ?,
                    audit_id = ?, item_id = ?, lot_id = ?, audit_quantity = ?, available = ?,
                    discrepancy = ?, reason = ?, state = ?, unit = ?, unit_cost = ?, total_amount = ?
                WHERE company_id = ? AND id = ?
                """.replace("{db_schema}", getDBSchema()));
    }

    @Override
    public StringBuilder getDeleteSql() {
        return new StringBuilder("DELETE FROM " + getDBSchema()
                + ".inv_audit_detail WHERE company_id = ? AND id = ?");
    }

    @Override
    public StringBuilder getDeleteOtherSql() {
        return getDeleteSql();
    }

    /** Luu batch insert/update tren connection cua transaction dang goi. */
    public void processSaveAll(java.sql.Connection connection, RequestContext context,
                               List<InvAuditDetail> records) {
        if (records == null || records.isEmpty()) {
            return;
        }
        XDPBaseBatchSaver.processSaveAll(
                connection, context, records, getName(), this,
                this::insertPrepared, this::updatePrepared,
                record -> record.isNew() || record.getId() == null,
                record -> record.setId(Optional.ofNullable(record.getId()).orElse(snowflakeId.nextId()))
        );
    }

    /** Bien tuong thich voi caller hien tai dang lay datasource theo tenant. */
    public void processSaveAll(RequestContext context, List<InvAuditDetail> records) {
        java.sql.Connection connection = null;
        javax.sql.DataSource dataSource = getDataSource(context);
        try {
            connection = org.springframework.jdbc.datasource.DataSourceUtils.getConnection(dataSource);
            processSaveAll(connection, context, records);
        } finally {
            org.springframework.jdbc.datasource.DataSourceUtils.releaseConnection(connection, dataSource);
        }
    }

    private void insertPrepared(PreparedStatement ps, RequestContext context,
                                InvAuditDetail detail) throws SQLException {
        Timestamp now = new Timestamp(System.currentTimeMillis());
        JdbcParameterBinder.bind(ps,
                context.getCompanyId(),
                DbSanitizer.clean(Optional.ofNullable(detail.getCreateBy()).orElse(context.getRequester())),
                JdbcParameterBinder.typed(now, java.sql.Types.TIMESTAMP),
                JdbcParameterBinder.typed(now, java.sql.Types.TIMESTAMP),
                Optional.ofNullable(detail.getStatus()).orElse(ApplicationConstants.ENTITY_DRAFT),
                DbSanitizer.clean(Optional.ofNullable(detail.getUpdateBy()).orElse(context.getRequester())),
                Optional.ofNullable(detail.getVersion()).orElse(0L),
                detail.getId(), detail.getAuditId(), detail.getItemId(), detail.getLotId(),
                detail.getAuditQuantity(), detail.getAvailable(), detail.getDiscrepancy(),
                DbSanitizer.clean(detail.getReason()), DbSanitizer.clean(detail.getState()),
                DbSanitizer.clean(detail.getUnit()), detail.getUnitCost(), detail.getTotalAmount());
    }

    private void updatePrepared(PreparedStatement ps, RequestContext context,
                                InvAuditDetail detail) throws SQLException {
        Timestamp now = new Timestamp(System.currentTimeMillis());
        JdbcParameterBinder.bind(ps,
                DbSanitizer.clean(context.getRequester()),
                JdbcParameterBinder.typed(now, java.sql.Types.TIMESTAMP),
                Optional.ofNullable(detail.getVersion()).orElse(0L) + 1,
                detail.getStatus(), detail.getAuditId(), detail.getItemId(), detail.getLotId(),
                detail.getAuditQuantity(), detail.getAvailable(), detail.getDiscrepancy(),
                DbSanitizer.clean(detail.getReason()), DbSanitizer.clean(detail.getState()),
                DbSanitizer.clean(detail.getUnit()), detail.getUnitCost(), detail.getTotalAmount(),
                context.getCompanyId(), detail.getId());
    }
}
