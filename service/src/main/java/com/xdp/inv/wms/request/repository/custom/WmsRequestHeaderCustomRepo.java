package com.xdp.inv.wms.request.repository.custom;

import com.xdp.inv.repository.custom.AbstractSqlProvider;
import com.xdp.inv.repository.custom.XDPBaseBatchSaver;
import com.xdp.inv.wms.request.model.WmsRequestHeader;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.StringUtils;
import org.springframework.stereotype.Repository;

import java.sql.*;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;

@Repository
public class WmsRequestHeaderCustomRepo extends AbstractSqlProvider {

    @Override
    public String getName() {
        return WmsRequestHeaderCustomRepo.class.getSimpleName();
    }

    @Override
    public StringBuilder getInsertSql() {
        String values = StringUtils.generateSymbolByQuantity(17, "?");
        return sql(("""
                INSERT INTO {db_schema}.wms_request_header (
                    company_id, create_by, create_date, modified_date,
                    status, update_by, version,
                    id, code, type, mode,
                    cate_request_id, org_id, supplier,
                    expected_date, description, state
                ) VALUES (%s)
                """).formatted(values));
    }

    @Override
    public StringBuilder getUpdateSql() {
        return sql("""
                UPDATE {db_schema}.wms_request_header SET
                    update_by = ?, modified_date = ?, version = ?, status = ?,
                    code = ?, type = ?, mode = ?,
                    cate_request_id = ?, org_id = ?, supplier = ?,
                    expected_date = ?, description = ?, state = ?
                WHERE company_id = ? AND id = ?
                """);
    }

    @Override
    public StringBuilder getDeleteSql() {
        return sql("DELETE FROM {db_schema}.wms_request_header WHERE company_id = ? AND id = ?");
    }

    @Override
    public StringBuilder getDeleteOtherSql() {
        return getDeleteSql();
    }

    public void processSaveAll(Connection connection, RequestContext context, List<WmsRequestHeader> records) {
        XDPBaseBatchSaver.processSaveAll(
                connection, context, records, getName(), this,
                this::insert, this::update, WmsRequestHeader::isNew,
                row -> row.setId(Optional.ofNullable(row.getId()).orElseGet(snowflakeId::nextId))
        );
    }

    public void processDeleteAll(Connection connection, RequestContext context, Set<Long> ids) {
        XDPBaseBatchSaver.processDeleteAll(connection, context, ids, getName(), this, this::delete);
    }

    private void insert(PreparedStatement ps, RequestContext context, WmsRequestHeader row) throws SQLException {
        Instant now = requestTime(context);
        int index = 1;
        ps.setObject(index++, context.getCompanyId());
        ps.setObject(index++, Optional.ofNullable(row.getCreateBy()).orElse(context.getRequester()));
        ps.setObject(index++, Timestamp.from(Optional.ofNullable(row.getCreateDate()).orElse(now)), Types.TIMESTAMP);
        ps.setObject(index++, Timestamp.from(Optional.ofNullable(row.getModifiedDate()).orElse(now)), Types.TIMESTAMP);
        ps.setObject(index++, Optional.ofNullable(row.getStatus()).orElse(ApplicationConstants.STATUS_ACTIVE));
        ps.setObject(index++, Optional.ofNullable(row.getUpdateBy()).orElse(context.getRequester()));
        ps.setObject(index++, 0L);
        ps.setObject(index++, row.getId());
        setBusiness(ps, index, row);
    }

    private void update(PreparedStatement ps, RequestContext context, WmsRequestHeader row) throws SQLException {
        int index = 1;
        ps.setObject(index++, context.getRequester());
        ps.setObject(index++, Timestamp.from(requestTime(context)), Types.TIMESTAMP);
        ps.setObject(index++, Optional.ofNullable(row.getVersion()).orElse(0L) + 1);
        ps.setObject(index++, row.getStatus());
        index = setBusiness(ps, index, row);
        ps.setObject(index++, context.getCompanyId());
        ps.setObject(index, row.getId());
    }

    private int setBusiness(PreparedStatement ps, int index, WmsRequestHeader row) throws SQLException {
        ps.setObject(index++, row.getCode());
        ps.setObject(index++, row.getType());
        ps.setObject(index++, row.getMode());
        ps.setObject(index++, row.getCateRequestId());
        ps.setObject(index++, row.getOrgId());
        ps.setObject(index++, row.getSupplier());
        ps.setObject(index++, timestamp(row.getExpectedDate()), Types.TIMESTAMP);
        ps.setObject(index++, row.getDescription());
        ps.setObject(index++, row.getState());
        return index;
    }

    private void delete(PreparedStatement ps, RequestContext context, Long id) throws SQLException {
        ps.setObject(1, context.getCompanyId());
        ps.setObject(2, id);
    }

    private Instant requestTime(RequestContext context) {
        return Optional.ofNullable(context.getRequestTime()).orElseGet(Instant::now);
    }

    private Timestamp timestamp(Instant value) {
        return value == null ? null : Timestamp.from(value);
    }

    private StringBuilder sql(String value) {
        return new StringBuilder(value.replace("{db_schema}", getDBSchema()));
    }
}
