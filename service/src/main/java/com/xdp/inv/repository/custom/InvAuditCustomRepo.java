package com.xdp.inv.repository.custom;

import com.xdp.inv.model.InvAudit;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.DbSanitizer;
import lombok.AccessLevel;
import lombok.experimental.FieldDefaults;
import org.springframework.stereotype.Service;

import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * Custom batch repository cho inv_audit.
 * Chi tao san contract persist; chua noi vao InvAuditService de khong doi hanh vi runtime.
 */
@Service
@FieldDefaults(level = AccessLevel.PRIVATE)
public class InvAuditCustomRepo extends AbstractSqlProvider {

    @Override
    public String getName() {
        return InvAuditCustomRepo.class.getSimpleName();
    }

    @Override
    public StringBuilder getInsertSql() {
        return new StringBuilder("""
                INSERT INTO {db_schema}.inv_audit (
                    company_id, create_by, create_date, modified_date, status, update_by, version,
                    id, code, name, period, warehouse_id, site_id, location_id, from_date, to_date,
                    update_audit, purpose, description, responsible_id, state
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """.replace("{db_schema}", getDBSchema()));
    }

    @Override
    public StringBuilder getUpdateSql() {
        return new StringBuilder("""
                UPDATE {db_schema}.inv_audit SET
                    update_by = ?, modified_date = ?, version = ?, status = ?,
                    name = ?, period = ?, warehouse_id = ?, site_id = ?, location_id = ?, from_date = ?, to_date = ?,
                    update_audit = ?, purpose = ?, description = ?, responsible_id = ?, state = ?
                WHERE company_id = ? AND id = ?
                """.replace("{db_schema}", getDBSchema()));
    }

    @Override
    public StringBuilder getDeleteSql() {
        return new StringBuilder("DELETE FROM " + getDBSchema()
                + ".inv_audit WHERE company_id = ? AND id = ?");
    }

    @Override
    public StringBuilder getDeleteOtherSql() {
        return getDeleteSql();
    }

    /** Luu batch insert/update tren connection cua transaction dang goi. */
    public void processSaveAll(java.sql.Connection connection, RequestContext context,
                               List<InvAudit> records) {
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

    /** Bien tuong thich cho caller can tu lay connection theo tenant. */
    public void processSaveAll(RequestContext context, List<InvAudit> records) {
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
                                InvAudit audit) throws SQLException {
        Timestamp now = new Timestamp(System.currentTimeMillis());
        JdbcParameterBinder.bind(ps,
                context.getCompanyId(),
                DbSanitizer.clean(Optional.ofNullable(audit.getCreateBy()).orElse(context.getRequester())),
                JdbcParameterBinder.typed(now, java.sql.Types.TIMESTAMP),
                JdbcParameterBinder.typed(now, java.sql.Types.TIMESTAMP),
                Optional.ofNullable(audit.getStatus()).orElse(ApplicationConstants.ENTITY_DRAFT),
                DbSanitizer.clean(Optional.ofNullable(audit.getUpdateBy()).orElse(context.getRequester())),
                Optional.ofNullable(audit.getVersion()).orElse(0L),
                audit.getId(), DbSanitizer.clean(audit.getCode()), DbSanitizer.clean(audit.getName()),
                DbSanitizer.clean(audit.getPeriod()), audit.getWarehouseId(), audit.getSiteId(), audit.getLocationId(),
                timestamp(audit.getFromDate()), timestamp(audit.getToDate()), audit.getUpdateAudit(),
                DbSanitizer.clean(audit.getPurpose()), DbSanitizer.clean(audit.getDescription()),
                DbSanitizer.clean(audit.getResponsibleId()), DbSanitizer.clean(audit.getState()));
    }

    private void updatePrepared(PreparedStatement ps, RequestContext context,
                                InvAudit audit) throws SQLException {
        Timestamp now = new Timestamp(System.currentTimeMillis());
        JdbcParameterBinder.bind(ps,
                DbSanitizer.clean(context.getRequester()),
                JdbcParameterBinder.typed(now, java.sql.Types.TIMESTAMP),
                Optional.ofNullable(audit.getVersion()).orElse(0L) + 1,
                audit.getStatus(), DbSanitizer.clean(audit.getName()), DbSanitizer.clean(audit.getPeriod()),
                audit.getWarehouseId(), audit.getSiteId(), audit.getLocationId(), timestamp(audit.getFromDate()), timestamp(audit.getToDate()),
                audit.getUpdateAudit(), DbSanitizer.clean(audit.getPurpose()), DbSanitizer.clean(audit.getDescription()),
                DbSanitizer.clean(audit.getResponsibleId()), DbSanitizer.clean(audit.getState()),
                context.getCompanyId(), audit.getId());
    }

    private static Timestamp timestamp(Instant value) {
        return value == null ? null : Timestamp.from(value);
    }
}
