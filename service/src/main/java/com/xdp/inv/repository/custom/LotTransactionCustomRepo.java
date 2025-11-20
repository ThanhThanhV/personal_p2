package com.xdp.inv.repository.custom;

import com.xdp.inv.dto.search.LotTransactionSearch;
import com.xdp.inv.utils.ApplicationConstants;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.utils.MessageContext;
import com.xdp.lib.utils.SnowflakeId;
import com.xdp.scm_inv.sdk.dto.LotTransactionDTO;
import com.xdp.scm_inv.sdk.dto.LotTransactionTransferDTO;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.ObjectUtils;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceUtils;
import org.springframework.stereotype.Service;

import javax.sql.DataSource;
import java.sql.*;
import java.util.Date;
import java.util.*;

@Service
@RequiredArgsConstructor
@Slf4j
@FieldDefaults(level = AccessLevel.PRIVATE)
public class LotTransactionCustomRepo implements XDPBaseSqlProvider {

    @Value("${DB_SCHEMA:scm_inv_service}")
    String dbSchema;

    final NamedParameterJdbcTemplate jdbcTemplate;

    final SnowflakeId snowflakeId = SnowflakeId.getInstance();

    final DataSource dataSource;

    public List<LotTransactionDTO> getListBy(
            RequestContext context, Long invHeaderId, String refType, Set<Long> ids
    ) {
        try {
            invHeaderId = Optional.ofNullable(invHeaderId).orElse(-1L);
            refType = Optional.ofNullable(refType).orElse("#");
            ids = ObjectUtils.isNotEmpty(ids) ? new HashSet<>(ids) : Set.of(-1L);

            String sql = ("""
                        SELECT
                            main.id, main.inv_header_id, main.inv_transaction_id, main.lot_id,
                            lm.code AS lot_code, main.item_id, it.code AS item_code, it.name AS item_name,
                            it.pricing_method, it.unit AS unit_base, it.standard_cost,
                            main.site_id, main.warehouse_id, main.location_id, main.ref_code, main.ref_type, main.unit, main.quantity,
                            main.unit_cost, main.trans_code, main.expired_date, main.reason, main.action,
                            main.company_id, main.create_date, main.create_by, main.modified_date,
                            main.update_by, main.version, main.status
                        FROM {db_schema}.lot_transaction main
                            LEFT JOIN {db_schema}.item it ON it.id = main.item_id
                            LEFT JOIN {db_schema}.lot_master lm ON lm.id = main.lot_id
                        WHERE main.company_id = :cid
                            AND (-1 IN (:ids) OR main.id IN (:ids))
                            AND (-1 = :invHeaderId OR main.inv_header_id = :invHeaderId)
                        ORDER BY main.create_date DESC
                    """);
            if (Objects.equals(refType, ApplicationConstants.LotAction.TRANSFER.name())) {
                sql = ("""
                            SELECT
                                main.id, main.inv_header_id, main.inv_transaction_id, main.lot_id,
                                lm.code AS lot_code, main.item_id, it.code AS item_code, it.name AS item_name,
                                it.pricing_method, it.unit AS unit_base, it.standard_cost,
                                main.site_id, main.warehouse_id, main.location_id, main.ref_code, main.ref_type, main.unit, main.quantity,
                                main.unit_cost, main.trans_code, main.expired_date, main.reason, main.action,
                                target.id                   AS to_id,
                                target.ref_code             AS to_ref_code,
                                target.ref_type             AS to_ref_type,
                                target.site_id              AS to_site_id,
                                target.warehouse_id         AS to_warehouse_id,
                                target.location_id          AS to_location_id,
                                target.unit                 AS to_unit,
                                main.company_id, main.create_date, main.create_by, main.modified_date,
                                main.update_by, main.version, main.status
                            FROM {db_schema}.lot_transaction main
                                LEFT JOIN {db_schema}.item it ON it.id = main.item_id
                                LEFT JOIN {db_schema}.lot_master lm ON lm.id = main.lot_id
                                JOIN {db_schema}.lot_transaction target ON main.ref_code = target.ref_code
                                    AND target.ref_type = 'target'
                                    AND main.ref_type = 'source'
                                    AND main.ref_code LIKE 'TRANSFER_%'
                                    AND target.id != main.id
                                LEFT JOIN {db_schema}.inv_header ih ON ih.id = main.inv_header_id
                            WHERE main.company_id = :cid
                                AND (-1 IN (:ids) OR main.id IN (:ids))
                                AND (-1 = :invHeaderId OR main.inv_header_id = :invHeaderId)
                                AND (
                                  main.ref_type != 'target'
                                  OR main.ref_code IS NULL -- Dong du lieu thuong khong phai transfer
                                  OR main.ref_code NOT LIKE 'TRANSFER_%' -- Khong phai la loai dieu chuyen
                                  OR main.ref_type = 'source'
                              )
                            ORDER BY main.create_date DESC
                        """);
            }

            sql = sql.replace("{db_schema}", dbSchema);

            MapSqlParameterSource parameters = new MapSqlParameterSource();
            parameters.addValue("cid", context.getCompanyId());
            parameters.addValue("invHeaderId", invHeaderId);
            parameters.addValue("ids", ids);

            String finalRefType = refType;
            return jdbcTemplate.query(
                    sql, parameters, (rs, rowNum) -> fromResultSet(rs, finalRefType)
            );
        } catch (Exception e) {
            log.error("---> LotTransactionCustomRepo.getListBy() ---> Error when query data: ", e);
            throw new BusinessException(ApplicationConstants.ValidationCode.data_error_when_query, e.getMessage());
        }
    }

    public Page<LotTransactionDTO> search(
            RequestContext context, LotTransactionSearch search, Pageable pageable
    ) {
        try {
            search.setKeyword(Optional.ofNullable(search.getKeyword()).orElse(ApplicationConstants.Symbol.HASHTAG.getValue()));
            search.setRefType(Optional.ofNullable(search.getRefType()).orElse(ApplicationConstants.Symbol.HASHTAG.getValue()));
            search.setItemCode(Optional.ofNullable(search.getItemCode()).orElse(ApplicationConstants.Symbol.HASHTAG.getValue()));
            search.setLotCode(Optional.ofNullable(search.getLotCode()).orElse(ApplicationConstants.Symbol.HASHTAG.getValue()));
            search.setItemId(Optional.ofNullable(search.getItemId()).orElse(-1L));
            search.setLotId(Optional.ofNullable(search.getLotId()).orElse(-1L));
            search.setStatus(Optional.ofNullable(search.getStatus()).orElse(-1));

            String sql = ("""
                        SELECT
                            main.id, main.inv_header_id, main.inv_transaction_id, main.lot_id,
                            lm.code AS lot_code, main.item_id, it.code AS item_code, it.name AS item_name,
                            it.pricing_method, it.unit AS unit_base, it.standard_cost,
                            main.site_id, main.warehouse_id, main.location_id, main.ref_code, main.ref_type, main.unit, main.quantity,
                            main.unit_cost, main.trans_code, main.expired_date, main.reason, main.action,
                            main.company_id, main.create_date, main.create_by, main.modified_date,
                            main.update_by, main.version, main.status
                        FROM {db_schema}.lot_transaction main
                            LEFT JOIN {db_schema}.item it ON it.id = main.item_id
                            LEFT JOIN {db_schema}.lot_master lm ON lm.id = main.lot_id
                        WHERE main.company_id = :cid
                            AND (
                                (LOWER(it.code) LIKE CONCAT('%', LOWER(:keyword), '%')
                                    OR LOWER(it.name) LIKE CONCAT('%', LOWER(:keyword), '%')
                                    OR LOWER(lm.code) LIKE CONCAT('%', LOWER(:keyword), '%')
                                    OR LOWER(lm.trans_code) LIKE CONCAT('%', LOWER(:keyword), '%')
                                    OR COALESCE(:keyword, '#') = '#')
                                )
                            AND (LOWER(it.code) LIKE CONCAT('%', LOWER(:itemCode), '%') OR :itemCode = '#')
                            AND (LOWER(lm.code) LIKE CONCAT('%', LOWER(:lotCode), '%') OR :lotCode = '#')
                            AND (main.inv_header_id = :invHeaderId)
                            AND (main.item_id = :itemId OR :itemId = -1)
                            AND (main.lot_id = :lotId OR :lotId = -1)
                            AND (main.status = :status OR :status = -1)
                        ORDER BY main.create_date DESC
                        LIMIT :limit OFFSET :offset
                    """);

            if (Objects.equals(search.getRefType(), ApplicationConstants.LotAction.TRANSFER.name())) {
                sql = ("""
                            SELECT
                                main.id, main.inv_header_id, main.inv_transaction_id, main.lot_id,
                                lm.code AS lot_code, main.item_id, it.code AS item_code, it.name AS item_name,
                                it.pricing_method, it.unit AS unit_base, it.standard_cost,
                                main.site_id, main.warehouse_id, main.location_id, main.ref_code, main.ref_type, main.unit, main.quantity,
                                main.unit_cost, main.trans_code, main.expired_date, main.reason, main.action,
                                target.id                   AS to_id,
                                target.ref_code             AS to_ref_code,
                                target.ref_type             AS to_ref_type,
                                target.site_id              AS to_site_id,
                                target.warehouse_id         AS to_warehouse_id,
                                target.location_id          AS to_location_id,
                                target.unit                 AS to_unit,
                                main.company_id, main.create_date, main.create_by, main.modified_date,
                                main.update_by, main.version, main.status
                            FROM {db_schema}.lot_transaction main
                                LEFT JOIN {db_schema}.item it ON it.id = main.item_id
                                LEFT JOIN {db_schema}.lot_master lm ON lm.id = main.lot_id
                                JOIN {db_schema}.lot_transaction target ON main.ref_code = target.ref_code
                                    AND target.ref_type = 'target'
                                    AND main.ref_type = 'source'
                                    AND main.ref_code LIKE 'TRANSFER_%'
                                    AND target.id != main.id
                                LEFT JOIN {db_schema}.inv_header ih ON ih.id = main.inv_header_id
                            WHERE main.company_id = :cid
                                AND (
                                    (LOWER(it.code) LIKE CONCAT('%', LOWER(:keyword), '%')
                                        OR LOWER(it.name) LIKE CONCAT('%', LOWER(:keyword), '%')
                                        OR LOWER(lm.code) LIKE CONCAT('%', LOWER(:keyword), '%')
                                        OR LOWER(lm.trans_code) LIKE CONCAT('%', LOWER(:keyword), '%')
                                        OR COALESCE(:keyword, '#') = '#')
                                    )
                                AND (LOWER(it.code) LIKE CONCAT('%', LOWER(:itemCode), '%') OR :itemCode = '#')
                                AND (LOWER(lm.code) LIKE CONCAT('%', LOWER(:lotCode), '%') OR :lotCode = '#')
                                AND (main.inv_header_id = :invHeaderId)
                                AND (main.item_id = :itemId OR :itemId = -1)
                                AND (main.lot_id = :lotId OR :lotId = -1)
                                AND (main.status = :status OR :status = -1)
                                AND (
                                  main.ref_type != 'target'
                                  OR main.ref_code IS NULL -- Dong du lieu thuong khong phai transfer
                                  OR main.ref_code NOT LIKE 'TRANSFER_%' -- Khong phai la loai dieu chuyen
                                  OR main.ref_type = 'source'
                              )
                            ORDER BY main.create_date DESC
                            LIMIT :limit OFFSET :offset
                        """);
            }

            sql = sql.replace("{db_schema}", dbSchema);

            MapSqlParameterSource parameters = new MapSqlParameterSource();
            parameters.addValue("cid", context.getCompanyId());
            parameters.addValue("keyword", search.getKeyword());
            parameters.addValue("invHeaderId", search.getInvHeaderId());
            parameters.addValue("itemId", search.getItemId());
            parameters.addValue("itemCode", search.getItemCode());
            parameters.addValue("lotId", search.getLotId());
            parameters.addValue("lotCode", search.getLotCode());
            parameters.addValue("status", search.getStatus());
            parameters.addValue("limit", pageable.getPageSize());
            parameters.addValue("offset", pageable.getOffset());

            List<LotTransactionDTO> DTOs = jdbcTemplate.query(
                    sql, parameters, (rs, rowNum) -> fromResultSet(rs, search.getRefType())
            );

            int total = countTotalForQuery(context, search);

            return new PageImpl<>(DTOs, pageable, total);
        } catch (Exception e) {
            log.error("---> LotTransactionCustomRepo.search() ---> Error when query data: ", e);
            throw new BusinessException(ApplicationConstants.ValidationCode.data_error_when_query, e.getMessage());
        }
    }

    private int countTotalForQuery(RequestContext context, LotTransactionSearch search) {
        String countSql = ("""
                    SELECT COUNT(*)
                    FROM {db_schema}.lot_transaction main
                        LEFT JOIN {db_schema}.item it ON it.id = main.item_id
                        LEFT JOIN {db_schema}.lot_master lm ON lm.id = main.lot_id
                    WHERE main.company_id = :cid
                        AND (
                            (LOWER(it.code) LIKE CONCAT('%', LOWER(:keyword), '%')
                                OR LOWER(it.name) LIKE CONCAT('%', LOWER(:keyword), '%')
                                OR LOWER(lm.code) LIKE CONCAT('%', LOWER(:keyword), '%')
                                OR LOWER(lm.trans_code) LIKE CONCAT('%', LOWER(:keyword), '%')
                                OR COALESCE(:keyword, '#') = '#')
                            )
                        AND (LOWER(it.code) LIKE CONCAT('%', LOWER(:itemCode), '%') OR :itemCode = '#')
                        AND (LOWER(lm.code) LIKE CONCAT('%', LOWER(:lotCode), '%') OR :lotCode = '#')
                        AND (main.inv_header_id = :invHeaderId)
                        AND (main.item_id = :itemId OR :itemId = -1)
                        AND (main.lot_id = :lotId OR :lotId = -1)
                        AND (main.status = :status OR :status = -1)
                """);

        if (Objects.equals(search.getRefType(), ApplicationConstants.LotAction.TRANSFER.name())) {
            countSql = ("""
                        SELECT COUNT(*)
                        FROM {db_schema}.lot_transaction main
                            LEFT JOIN {db_schema}.item it ON it.id = main.item_id
                            LEFT JOIN {db_schema}.lot_master lm ON lm.id = main.lot_id
                            JOIN {db_schema}.lot_transaction target ON main.ref_code = target.ref_code
                                AND target.ref_type = 'target'
                                AND main.ref_type = 'source'
                                AND main.ref_code LIKE 'TRANSFER_%'
                                AND target.id != main.id
                            LEFT JOIN {db_schema}.inv_header ih ON ih.id = main.inv_header_id
                        WHERE main.company_id = :cid
                            AND (
                                (LOWER(it.code) LIKE CONCAT('%', LOWER(:keyword), '%')
                                    OR LOWER(it.name) LIKE CONCAT('%', LOWER(:keyword), '%')
                                    OR LOWER(lm.code) LIKE CONCAT('%', LOWER(:keyword), '%')
                                    OR LOWER(lm.trans_code) LIKE CONCAT('%', LOWER(:keyword), '%')
                                    OR COALESCE(:keyword, '#') = '#')
                                )
                            AND (LOWER(it.code) LIKE CONCAT('%', LOWER(:itemCode), '%') OR :itemCode = '#')
                            AND (LOWER(lm.code) LIKE CONCAT('%', LOWER(:lotCode), '%') OR :lotCode = '#')
                            AND (main.inv_header_id = :invHeaderId)
                            AND (main.item_id = :itemId OR :itemId = -1)
                            AND (main.lot_id = :lotId OR :lotId = -1)
                            AND (main.status = :status OR :status = -1)
                            AND (
                              main.ref_type != 'target'
                              OR main.ref_code IS NULL -- Dong du lieu thuong khong phai transfer
                              OR main.ref_code NOT LIKE 'TRANSFER_%' -- Khong phai la loai dieu chuyen
                              OR main.ref_type = 'source'
                          )
                    """);
        }

        countSql = countSql.replace("{db_schema}", dbSchema);

        MapSqlParameterSource parameters = new MapSqlParameterSource();
        parameters.addValue("cid", context.getCompanyId());
        parameters.addValue("keyword", search.getKeyword());
        parameters.addValue("invHeaderId", search.getInvHeaderId());
        parameters.addValue("itemId", search.getItemId());
        parameters.addValue("itemCode", search.getItemCode());
        parameters.addValue("lotId", search.getLotId());
        parameters.addValue("lotCode", search.getLotCode());
        parameters.addValue("status", search.getStatus());

        return jdbcTemplate.queryForObject(countSql, parameters, Integer.class);
    }

    @Override
    public StringBuilder getInsertSql() {
        StringBuilder sql = new StringBuilder();
        String textSymbol = "(" + com.xdp.inv.utils.StringUtils.generateSymbolByQuantity(24, "?") + ")";
        sql.append("INSERT INTO {db_schema}.lot_transaction( \n");
        sql.append("company_id, create_by, create_date, modified_date, status, update_by, version, \n");
        sql.append("id, inv_header_id, inv_transaction_id, lot_id, item_id, site_id, warehouse_id, location_id, \n");
        sql.append("ref_code, ref_type, unit, quantity, unit_cost, trans_code, expired_date, reason, action) \n");
        sql.append("VALUES ").append(textSymbol).append(" \n");

        return new StringBuilder(sql.toString().replace("{db_schema}", dbSchema));
    }

    @Override
    public StringBuilder getUpdateSql() {
        String sql = """
                UPDATE {db_schema}.lot_transaction SET \s
                update_by = ?, modified_date = ?, version = ?, status = ?, inv_header_id = ?, inv_transaction_id = ?, \s
                lot_id = ?, item_id = ?, site_id = ?, warehouse_id = ?, location_id = ?, ref_code = ?, ref_type = ?, unit = ?, \s
                quantity = ?, unit_cost = ?, trans_code = ?, expired_date = ?, reason = ?, action = ? \s
                WHERE company_id = ? AND id = ? \s
                """;

        return new StringBuilder(sql.replace("{db_schema}", dbSchema));
    }

    @Override
    public StringBuilder getDeleteSql() {
        String sql = "DELETE FROM {db_schema}.lot_transaction WHERE company_id = ? AND id = ?";
        return new StringBuilder(sql.replace("{db_schema}", dbSchema));
    }

    @Override
    public StringBuilder getDeleteOtherSql() {
        return null;
    }

    public StringBuilder getDeleteTransactionIdsSql() {
        String sql = "DELETE FROM {db_schema}.lot_transaction WHERE company_id = ? AND inv_transaction_id = ?";
        return new StringBuilder(sql.replace("{db_schema}", dbSchema));
    }

    public void processSaveAll(Connection connection, RequestContext context, List<LotTransactionDTO> records) {
        XDPBaseBatchSaver.processSaveAll(
                connection,
                context,
                records,
                LotTransactionCustomRepo.class.getSimpleName(),
                this,
                this::insertPrePared,
                this::updatePrePared,
                LotTransactionDTO::isNew, // Kiem tra dieu kien tao moi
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
                    LotTransactionCustomRepo.class.getSimpleName(),
                    this,
                    this::deletePrepared
            );
        } finally {
            DataSourceUtils.releaseConnection(connection, dataSource);
        }
    }

    public void deleteByTransactionIds(Connection connection, RequestContext context, Set<Long> transactionIds) {
        if (ObjectUtils.isEmpty(transactionIds)) {
            return;
        }

        int batchSize = getBatchSize();
        StringBuilder deleteSql = getDeleteTransactionIdsSql();

        try (PreparedStatement psDelete = connection.prepareStatement(deleteSql.toString())) {
            int count = 0;

            for (Long transactionId : transactionIds) {
                deleteTransactionIdPrepared(psDelete, context, transactionId);
                psDelete.addBatch();
                count++;

                if (count % batchSize == 0) {
                    psDelete.executeBatch();
                }
            }

            psDelete.executeBatch();
        } catch (SQLException e) {
            String message = Optional.ofNullable(e.getNextException())
                    .map(SQLException::getMessage)
                    .orElse(e.getMessage());
            String messageDetail = MessageContext.getMessage("common.data.error.when_delete", new Object[]{message});
            log.error("---> {}.deleteByTransactionIds() ---> Error: {}", LotTransactionCustomRepo.class.getSimpleName(), messageDetail);
            throw new BusinessException("1997", messageDetail, e);
        }
    }

    private void insertPrePared(PreparedStatement preparedStatement, RequestContext context, LotTransactionDTO dto) throws SQLException {
        preparedStatement.setObject(1, context.getCompanyId());
        preparedStatement.setObject(2, context.getRequester());
        preparedStatement.setObject(3, new Date(), Types.TIMESTAMP);
        preparedStatement.setObject(4, new Date(), Types.TIMESTAMP);
        preparedStatement.setObject(5, Optional.ofNullable(dto.getStatus()).orElse(ApplicationConstants.STATE_ACTIVE));
        preparedStatement.setObject(6, context.getRequester());
        preparedStatement.setObject(7, 0);
        preparedStatement.setObject(8, dto.getId());
        preparedStatement.setObject(9, dto.getInvHeaderId());
        preparedStatement.setObject(10, dto.getInvTransactionId());
        preparedStatement.setObject(11, dto.getLotId());
        preparedStatement.setObject(12, dto.getItemId());
        preparedStatement.setObject(13, dto.getSiteId());
        preparedStatement.setObject(14, dto.getWarehouseId());
        preparedStatement.setObject(15, dto.getLocationId());
        preparedStatement.setObject(16, dto.getRefCode());
        preparedStatement.setObject(17, dto.getRefType());
        preparedStatement.setObject(18, dto.getUnit());
        preparedStatement.setObject(19, dto.getQuantity());
        preparedStatement.setObject(20, dto.getUnitCost());
        preparedStatement.setObject(21, dto.getTransCode());
        preparedStatement.setObject(22, dto.getExpiredDate(), Types.TIMESTAMP);
        preparedStatement.setObject(23, dto.getReason());
        preparedStatement.setObject(24, dto.getAction());
    }

    private void updatePrePared(PreparedStatement preparedStatement, RequestContext context, LotTransactionDTO dto) throws SQLException {
        preparedStatement.setObject(1, context.getRequester());
        preparedStatement.setObject(2, new Date(), Types.TIMESTAMP);
        preparedStatement.setObject(3, Optional.ofNullable(dto.getVersion()).orElse(0L) + 1);
        preparedStatement.setObject(4, dto.getStatus());
        preparedStatement.setObject(5, dto.getInvHeaderId());
        preparedStatement.setObject(6, dto.getInvTransactionId());
        preparedStatement.setObject(7, dto.getLotId());
        preparedStatement.setObject(8, dto.getItemId());
        preparedStatement.setObject(9, dto.getSiteId());
        preparedStatement.setObject(10, dto.getWarehouseId());
        preparedStatement.setObject(11, dto.getLocationId());
        preparedStatement.setObject(12, dto.getRefCode());
        preparedStatement.setObject(13, dto.getRefType());
        preparedStatement.setObject(14, dto.getUnit());
        preparedStatement.setObject(15, dto.getQuantity());
        preparedStatement.setObject(16, dto.getUnitCost());
        preparedStatement.setObject(17, dto.getTransCode());
        preparedStatement.setObject(18, dto.getExpiredDate(), Types.TIMESTAMP);
        preparedStatement.setObject(19, dto.getReason());
        preparedStatement.setObject(20, dto.getAction());
        preparedStatement.setObject(21, context.getCompanyId());
        preparedStatement.setObject(22, dto.getId());
    }

    private void deletePrepared(PreparedStatement ps, RequestContext context, Long id) throws SQLException {
        ps.setLong(1, context.getCompanyId());
        ps.setLong(2, id);
    }

    private void deleteTransactionIdPrepared(PreparedStatement ps, RequestContext context, Long transactionId) throws SQLException {
        ps.setLong(1, context.getCompanyId());
        ps.setLong(2, transactionId);
    }

    public static LotTransactionDTO fromResultSet(ResultSet rs, String refType) throws SQLException {
        LotTransactionDTO dto = new LotTransactionDTO();

        dto.setId(rs.getLong("id"));
        dto.setInvHeaderId(rs.getLong("inv_header_id"));
        dto.setInvTransactionId(rs.getLong("inv_transaction_id"));
        dto.setLotId(rs.getLong("lot_id"));
        dto.setLotCode(rs.getString("lot_code"));
        dto.setItemId(rs.getLong("item_id"));
        dto.setItemCode(rs.getString("item_code"));
        dto.setItemName(rs.getString("item_name"));
        dto.setPricingMethod(rs.getString("pricing_method"));
        dto.setUnitBase(rs.getString("unit_base"));
        dto.setStandardCost(rs.getDouble("standard_cost"));
        dto.setSiteId(rs.getLong("site_id"));
        dto.setWarehouseId(rs.getLong("warehouse_id"));
        dto.setLocationId(rs.getLong("location_id"));
        dto.setRefCode(rs.getString("ref_code"));
        dto.setRefType(rs.getString("ref_type"));
        dto.setUnit(rs.getString("unit"));
        dto.setQuantity(rs.getDouble("quantity"));
        dto.setUnitCost(rs.getDouble("unit_cost"));
        dto.setTransCode(rs.getString("trans_code"));
        dto.setExpiredDate(rs.getTimestamp("expired_date"));
        dto.setReason(rs.getString("reason"));
        dto.setAction(rs.getString("action"));
        dto.setCompanyId(rs.getLong("company_id"));
        dto.setCreateDate(rs.getTimestamp("create_date"));
        dto.setCreateBy(rs.getString("create_by"));
        dto.setModifiedDate(rs.getTimestamp("modified_date"));
        dto.setUpdateBy(rs.getString("update_by"));
        dto.setVersion(rs.getLong("version"));
        dto.setStatus(rs.getInt("status"));

        if (Objects.equals(refType, ApplicationConstants.LotAction.TRANSFER.name())) {
            // Thong tin dieu chuyen
            String toRefCode = rs.getString("to_ref_code");
            if (ObjectUtils.isNotEmpty(toRefCode)) {
                LotTransactionTransferDTO lotTransactionTransferDTO = LotTransactionTransferDTO.builder()
                        .id(rs.getLong("to_id"))
                        .refType(rs.getString("to_ref_type"))
                        .refCode(toRefCode)
                        .siteId(rs.getLong("to_site_id"))
                        .warehouseId(rs.getLong("to_warehouse_id"))
                        .locationId(rs.getLong("to_location_id"))
                        .unit(rs.getString("to_unit"))
                        .quantity(Optional.ofNullable(dto.getQuantity())
                                .orElse(0D))
                        .unitCost(Optional.ofNullable(dto.getUnitCost())
                                .orElse(0D))
                        .build();
                dto.setLotTransactionTransferDTO(lotTransactionTransferDTO);
            }
        }

        return dto;
    }

}
