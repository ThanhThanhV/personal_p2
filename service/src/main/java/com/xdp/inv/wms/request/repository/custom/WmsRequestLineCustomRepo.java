package com.xdp.inv.wms.request.repository.custom;

import com.xdp.inv.repository.custom.AbstractSqlProvider;
import com.xdp.inv.repository.custom.XDPBaseBatchSaver;
import com.xdp.inv.wms.request.model.WmsRequestLine;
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
public class WmsRequestLineCustomRepo extends AbstractSqlProvider {

    @Override
    public String getName() {
        return WmsRequestLineCustomRepo.class.getSimpleName();
    }

    @Override
    public StringBuilder getInsertSql() {
        String values = StringUtils.generateSymbolByQuantity(32, "?");
        return sql(("""
                INSERT INTO {db_schema}.wms_request_line (
                    company_id, create_by, create_date, modified_date,
                    status, update_by, version,
                    id, header_id, header_code, item_id, item_type,
                    req_quantity, executed_quantity, unit,
                    secondary_unit, secondary_quantity, unit_price, amount,
                    site_id, warehouse_id, location_id,
                    to_site_id, to_warehouse_id, to_location_id, lot_id,
                    ref_type, ref_header_code, ref_id,
                    prd_ord_id, prd_ord_code, description
                ) VALUES (%s)
                """).formatted(values));
    }

    @Override
    public StringBuilder getUpdateSql() {
        return sql("""
                UPDATE {db_schema}.wms_request_line SET
                    update_by = ?, modified_date = ?, version = ?, status = ?,
                    header_id = ?, header_code = ?, item_id = ?, item_type = ?,
                    req_quantity = ?, executed_quantity = ?, unit = ?,
                    secondary_unit = ?, secondary_quantity = ?, unit_price = ?, amount = ?,
                    site_id = ?, warehouse_id = ?, location_id = ?,
                    to_site_id = ?, to_warehouse_id = ?, to_location_id = ?, lot_id = ?,
                    ref_type = ?, ref_header_code = ?, ref_id = ?,
                    prd_ord_id = ?, prd_ord_code = ?, description = ?
                WHERE company_id = ? AND id = ?
                """);
    }

    @Override
    public StringBuilder getDeleteSql() {
        return sql("DELETE FROM {db_schema}.wms_request_line WHERE company_id = ? AND id = ?");
    }

    @Override
    public StringBuilder getDeleteOtherSql() {
        return getDeleteSql();
    }

    public void processSaveAll(Connection connection, RequestContext context, List<WmsRequestLine> records) {
        XDPBaseBatchSaver.processSaveAll(
                connection, context, records, getName(), this,
                this::insert, this::update, WmsRequestLine::isNew,
                row -> row.setId(Optional.ofNullable(row.getId()).orElseGet(snowflakeId::nextId))
        );
    }

    public void processDeleteAll(Connection connection, RequestContext context, Set<Long> ids) {
        XDPBaseBatchSaver.processDeleteAll(connection, context, ids, getName(), this, this::delete);
    }

    private void insert(PreparedStatement ps, RequestContext context, WmsRequestLine row) throws SQLException {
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

    private void update(PreparedStatement ps, RequestContext context, WmsRequestLine row) throws SQLException {
        int index = 1;
        ps.setObject(index++, context.getRequester());
        ps.setObject(index++, Timestamp.from(requestTime(context)), Types.TIMESTAMP);
        ps.setObject(index++, Optional.ofNullable(row.getVersion()).orElse(0L) + 1);
        ps.setObject(index++, row.getStatus());
        index = setBusiness(ps, index, row);
        ps.setObject(index++, context.getCompanyId());
        ps.setObject(index, row.getId());
    }

    private int setBusiness(PreparedStatement ps, int index, WmsRequestLine row) throws SQLException {
        ps.setObject(index++, row.getHeaderId());
        ps.setObject(index++, row.getHeaderCode());
        ps.setObject(index++, row.getItemId());
        ps.setObject(index++, row.getItemType());
        ps.setObject(index++, row.getReqQuantity());
        ps.setObject(index++, row.getExecutedQuantity());
        ps.setObject(index++, row.getUnit());
        ps.setObject(index++, row.getSecondaryUnit());
        ps.setObject(index++, row.getSecondaryQuantity());
        ps.setObject(index++, row.getUnitPrice());
        ps.setObject(index++, row.getAmount());
        ps.setObject(index++, row.getSiteId());
        ps.setObject(index++, row.getWarehouseId());
        ps.setObject(index++, row.getLocationId());
        ps.setObject(index++, row.getToSiteId());
        ps.setObject(index++, row.getToWarehouseId());
        ps.setObject(index++, row.getToLocationId());
        ps.setObject(index++, row.getLotId());
        ps.setObject(index++, row.getRefType());
        ps.setObject(index++, row.getRefHeaderCode());
        ps.setObject(index++, row.getRefId());
        ps.setObject(index++, row.getPrdOrdId());
        ps.setObject(index++, row.getPrdOrdCode());
        ps.setObject(index++, row.getDescription());
        return index;
    }

    private void delete(PreparedStatement ps, RequestContext context, Long id) throws SQLException {
        ps.setObject(1, context.getCompanyId());
        ps.setObject(2, id);
    }

    private Instant requestTime(RequestContext context) {
        return Optional.ofNullable(context.getRequestTime()).orElseGet(Instant::now);
    }

    private StringBuilder sql(String value) {
        return new StringBuilder(value.replace("{db_schema}", getDBSchema()));
    }
}
