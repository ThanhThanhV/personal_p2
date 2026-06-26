package com.xdp.inv.repository.custom;

import com.xdp.inv.dto.search.LotTransactionSearch;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.utils.MessageContext;
import com.xdp.scm_inv.sdk.dto.LotTransactionDTO;
import com.xdp.scm_inv.sdk.dto.LotTransactionTransferDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.DateUtils;
import com.xdp.scm_inv.sdk.utils.StringUtils;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.ObjectUtils;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;

import java.sql.*;
import java.time.Instant;
import java.util.*;

@Service
@RequiredArgsConstructor
@Slf4j
@FieldDefaults(level = AccessLevel.PRIVATE)
public class LotTransactionCustomRepo extends AbstractSqlProvider {

    public String getName() {
        return LotTransactionCustomRepo.class.getSimpleName();
    }

    final NamedParameterJdbcTemplate jdbcTemplate;

    public List<LotTransactionDTO> getListBy(
            RequestContext context, Set<Long> headerIds, String refType, Set<Long> ids
    ) {
        try {
            headerIds = ObjectUtils.isNotEmpty(headerIds) ? new HashSet<>(headerIds) : Set.of(-1L);
            refType = Optional.ofNullable(refType).orElse("#");
            ids = ObjectUtils.isNotEmpty(ids) ? new HashSet<>(ids) : Set.of(-1L);

            String sql = ("""
                        SELECT
                            main.id, main.inv_header_id, main.inv_transaction_id, main.lot_id,
                            lm.code AS lot_code, main.item_id, it.code AS item_code, it.name AS item_name,
                            it.pricing_method, it.unit AS unit_base, it.standard_cost,
                            main.site_id, main.site_code, main.warehouse_id, main.warehouse_code, main.location_id, main.location_code, main.location_type, main.ref_code, main.ref_type, main.unit, main.quantity,
                            main.unit_cost, main.unit_cost_at_time, main.trans_code, main.expired_date, main.reason, main.action,
                            main.company_id, main.create_date, main.create_by, main.modified_date,
                            main.update_by, main.version, main.status
                        FROM {db_schema}.lot_transaction main
                            LEFT JOIN {db_schema}.item it ON it.id = main.item_id
                            LEFT JOIN {db_schema}.lot_master lm ON lm.id = main.lot_id
                        WHERE main.company_id = :cid
                            AND (-1 IN (:ids) OR main.id IN (:ids))
                            AND (-1 IN (:headerIds) OR main.inv_header_id IN (:headerIds))
                        ORDER BY main.create_date DESC
                    """);
            if (Objects.equals(refType, ApplicationConstants.LotAction.TRANSFER.name())) {
                sql = ("""
                            SELECT
                                main.id, main.inv_header_id, main.inv_transaction_id, main.lot_id,
                                lm.code AS lot_code, main.item_id, it.code AS item_code, it.name AS item_name,
                                it.pricing_method, it.unit AS unit_base, it.standard_cost,
                                main.site_id, main.site_code, main.warehouse_id, main.warehouse_code, main.location_id, main.location_code, main.location_type, main.ref_code, main.ref_type, main.unit, main.quantity,
                                main.unit_cost, main.unit_cost_at_time, main.trans_code, main.expired_date, main.reason, main.action,
                                target.id                   AS to_id,
                                target.ref_code             AS to_ref_code,
                                target.ref_type             AS to_ref_type,
                                target.site_id              AS to_site_id,
                                target.site_code            AS to_site_code,
                                target.warehouse_id         AS to_warehouse_id,
                                target.warehouse_code       AS to_warehouse_code,
                                target.location_id          AS to_location_id,
                                target.location_code        AS to_location_code,
                                target.location_type        AS to_location_type,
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
                                AND (-1 IN (:headerIds) OR main.inv_header_id IN (:headerIds))
                                AND (
                                  main.ref_type != 'target'
                                  OR main.ref_code IS NULL -- Dong du lieu thuong khong phai transfer
                                  OR main.ref_code NOT LIKE 'TRANSFER_%' -- Khong phai la loai dieu chuyen
                                  OR main.ref_type = 'source'
                              )
                            ORDER BY main.create_date DESC
                        """);
            }

            sql = sql.replace("{db_schema}", getDBSchema());

            MapSqlParameterSource parameters = new MapSqlParameterSource();
            parameters.addValue("cid", context.getCompanyId());
            parameters.addValue("headerIds", headerIds);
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
                            main.site_id, main.site_code, main.warehouse_id, main.warehouse_code, main.location_id, main.location_code, main.location_type, main.ref_code, main.ref_type, main.unit, main.quantity,
                            main.unit_cost, main.unit_cost_at_time, main.trans_code, main.expired_date, main.reason, main.action,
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
                                main.site_id, main.site_code, main.warehouse_id, main.warehouse_code, main.location_id, main.location_code, main.location_type, main.ref_code, main.ref_type, main.unit, main.quantity,
                                main.unit_cost, main.unit_cost_at_time, main.trans_code, main.expired_date, main.reason, main.action,
                                target.id                   AS to_id,
                                target.ref_code             AS to_ref_code,
                                target.ref_type             AS to_ref_type,
                                target.site_id              AS to_site_id,
                                target.site_code            AS to_site_code,
                                target.warehouse_id         AS to_warehouse_id,
                                target.warehouse_code       AS to_warehouse_code,
                                target.location_id          AS to_location_id,
                                target.location_code        AS to_location_code,
                                target.location_type        AS to_location_type,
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

            sql = sql.replace("{db_schema}", getDBSchema());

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

        countSql = countSql.replace("{db_schema}", getDBSchema());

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
        String textSymbol = "(" + StringUtils.generateSymbolByQuantity(31, "?") + ")";
        sql.append("INSERT INTO {db_schema}.lot_transaction( \n");
        sql.append("company_id, create_by, create_date, modified_date, status, update_by, version, \n");
        sql.append("id, inv_header_id, inv_transaction_id, lot_id, lot_code, item_id, item_code, site_id, site_code, warehouse_id, warehouse_code, location_id, location_code, location_type, \n");
        sql.append("ref_code, ref_type, unit, quantity, unit_cost, unit_cost_at_time, \n");
        sql.append("trans_code, expired_date, reason, action) \n");
        sql.append("VALUES ").append(textSymbol).append(" \n");

        return new StringBuilder(sql.toString().replace("{db_schema}", getDBSchema()));
    }

    @Override
    public StringBuilder getUpdateSql() {
        String sql = """
                UPDATE {db_schema}.lot_transaction SET \s
                update_by = ?, modified_date = ?, version = ?, status = ?, inv_header_id = ?, inv_transaction_id = ?, \s
                lot_id = ?, lot_code = ?, item_id = ?, item_code = ?, site_id = ?, site_code = ?, warehouse_id = ?, warehouse_code = ?, location_id = ?, location_code = ?, location_type = ?, ref_code = ?, ref_type = ?, unit = ?, \s
                quantity = ?, unit_cost = ?, unit_cost_at_time = ?, trans_code = ?, expired_date = ?, reason = ?, action = ? \s
                WHERE company_id = ? AND id = ? \s
                """;

        return new StringBuilder(sql.replace("{db_schema}", getDBSchema()));
    }

    @Override
    public StringBuilder getDeleteSql() {
        String sql = "DELETE FROM {db_schema}.lot_transaction WHERE company_id = ? AND id = ?";
        return new StringBuilder(sql.replace("{db_schema}", getDBSchema()));
    }

    @Override
    public StringBuilder getDeleteOtherSql() {
        return null;
    }

    public StringBuilder getDeleteTransactionIdsSql() {
        String sql = "DELETE FROM {db_schema}.lot_transaction WHERE company_id = ? AND inv_transaction_id = ?";
        return new StringBuilder(sql.replace("{db_schema}", getDBSchema()));
    }

    public void processSaveAll(Connection connection, RequestContext context, List<LotTransactionDTO> records) {
        XDPBaseBatchSaver.processSaveAll(
                connection,
                context,
                records,
                getName(),
                this,
                this::insertPrePared,
                this::updatePrePared,
                LotTransactionDTO::isNew, // Kiem tra dieu kien tao moi
                record -> record.setId(Optional.ofNullable(record.getId()).orElse(snowflakeId.nextId()))  // Bo sung them cua Insert neu chua co ID tu tao ID
        );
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
            String messageDetail = MessageContext.getMessage(ApplicationConstants.ValidationCode.data_save_error_when_save.getMsg(), new Object[]{message});
            log.error("---> {}.deleteByTransactionIds() ---> Error: {}", getName(), messageDetail);
            throw new BusinessException("1997", messageDetail, e);
        }
    }

    private void insertPrePared(PreparedStatement preparedStatement, RequestContext context, LotTransactionDTO dto) throws SQLException {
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
        preparedStatement.setObject(9, dto.getInvHeaderId());
        preparedStatement.setObject(10, dto.getInvTransactionId());
        preparedStatement.setObject(11, dto.getLotId());
        preparedStatement.setObject(12, dto.getLotCode());
        preparedStatement.setObject(13, dto.getItemId());
        preparedStatement.setObject(14, dto.getItemCode());
        preparedStatement.setObject(15, dto.getSiteId());
        preparedStatement.setObject(16, dto.getSiteCode());
        preparedStatement.setObject(17, dto.getWarehouseId());
        preparedStatement.setObject(18, dto.getWarehouseCode());
        preparedStatement.setObject(19, dto.getLocationId());
        preparedStatement.setObject(20, dto.getLocationCode());
        preparedStatement.setObject(21, dto.getLocationType());
        preparedStatement.setObject(22, dto.getRefCode());
        preparedStatement.setObject(23, dto.getRefType());
        preparedStatement.setObject(24, dto.getUnit());
        preparedStatement.setObject(25, dto.getQuantity());
        preparedStatement.setObject(26, dto.getUnitCost());
        preparedStatement.setObject(27, dto.getUnitCostAtTime());
        preparedStatement.setObject(28, dto.getTransCode());
        preparedStatement.setObject(29, DateUtils.toTimestamp(dto.getExpiredDate()));
        preparedStatement.setObject(30, dto.getReason());
        preparedStatement.setObject(31, dto.getAction());
    }

    private void updatePrePared(PreparedStatement preparedStatement, RequestContext context, LotTransactionDTO dto) throws SQLException {
        Timestamp now = new Timestamp(System.currentTimeMillis());

        preparedStatement.setObject(1, context.getRequester());
        preparedStatement.setObject(2, now, Types.TIMESTAMP);
        preparedStatement.setObject(3, Optional.ofNullable(dto.getVersion()).orElse(0L) + 1);
        preparedStatement.setObject(4, dto.getStatus());
        preparedStatement.setObject(5, dto.getInvHeaderId());
        preparedStatement.setObject(6, dto.getInvTransactionId());
        preparedStatement.setObject(7, dto.getLotId());
        preparedStatement.setObject(8, dto.getLotCode());
        preparedStatement.setObject(9, dto.getItemId());
        preparedStatement.setObject(10, dto.getItemCode());
        preparedStatement.setObject(11, dto.getSiteId());
        preparedStatement.setObject(12, dto.getSiteCode());
        preparedStatement.setObject(13, dto.getWarehouseId());
        preparedStatement.setObject(14, dto.getWarehouseCode());
        preparedStatement.setObject(15, dto.getLocationId());
        preparedStatement.setObject(16, dto.getLocationCode());
        preparedStatement.setObject(17, dto.getLocationType());
        preparedStatement.setObject(18, dto.getRefCode());
        preparedStatement.setObject(19, dto.getRefType());
        preparedStatement.setObject(20, dto.getUnit());
        preparedStatement.setObject(21, dto.getQuantity());
        preparedStatement.setObject(22, dto.getUnitCost());
        preparedStatement.setObject(23, dto.getUnitCostAtTime());
        preparedStatement.setObject(24, dto.getTransCode());
        preparedStatement.setObject(25, DateUtils.toTimestamp(dto.getExpiredDate()));
        preparedStatement.setObject(26, dto.getReason());
        preparedStatement.setObject(27, dto.getAction());
        preparedStatement.setObject(28, context.getCompanyId());
        preparedStatement.setObject(29, dto.getId());
    }


    private void deleteTransactionIdPrepared(PreparedStatement ps, RequestContext context, Long transactionId) throws SQLException {
        ps.setLong(1, context.getCompanyId());
        ps.setLong(2, transactionId);
    }

    public static LotTransactionDTO fromResultSet(
            ResultSet rs,
            String refType
    ) throws SQLException {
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
        dto.setSiteCode(rs.getString("site_code"));
        dto.setWarehouseId(rs.getLong("warehouse_id"));
        dto.setWarehouseCode(rs.getString("warehouse_code"));
        dto.setLocationId(rs.getLong("location_id"));
        dto.setLocationCode(rs.getString("location_code"));
        dto.setLocationType(rs.getString("location_type"));
        dto.setRefCode(rs.getString("ref_code"));
        dto.setRefType(rs.getString("ref_type"));
        dto.setUnit(rs.getString("unit"));
        dto.setQuantity(rs.getDouble("quantity"));
        dto.setUnitCost(rs.getDouble("unit_cost"));
        dto.setUnitCostAtTime(rs.getDouble("unit_cost_at_time"));
        dto.setTransCode(rs.getString("trans_code"));

        dto.setExpiredDate(toInstant(rs, "expired_date"));
        dto.setReason(rs.getString("reason"));
        dto.setAction(rs.getString("action"));
        dto.setCompanyId(rs.getLong("company_id"));

        dto.setCreateDate(toInstant(rs, "create_date"));
        dto.setCreateBy(rs.getString("create_by"));
        dto.setModifiedDate(toInstant(rs, "modified_date"));
        dto.setUpdateBy(rs.getString("update_by"));

        dto.setVersion(rs.getLong("version"));
        dto.setStatus(rs.getInt("status"));

        if (Objects.equals(refType, ApplicationConstants.LotAction.TRANSFER.name())) {
            String toRefCode = rs.getString("to_ref_code");

            if (ObjectUtils.isNotEmpty(toRefCode)) {
                LotTransactionTransferDTO lotTransactionTransferDTO =
                        LotTransactionTransferDTO.builder()
                                .id(rs.getLong("to_id"))
                                .refType(rs.getString("to_ref_type"))
                                .refCode(toRefCode)
                                .siteId(rs.getLong("to_site_id"))
                                .siteCode(rs.getString("to_site_code"))
                                .warehouseId(rs.getLong("to_warehouse_id"))
                                .warehouseCode(rs.getString("to_warehouse_code"))
                                .locationId(rs.getLong("to_location_id"))
                                .locationCode(rs.getString("to_location_code"))
                                .locationType(rs.getString("to_location_type"))
                                .unit(rs.getString("to_unit"))
                                .quantity(Optional.ofNullable(dto.getQuantity()).orElse(0D))
                                .unitCost(Optional.ofNullable(dto.getUnitCost()).orElse(0D))
                                .build();

                dto.setLotTransactionTransferDTO(lotTransactionTransferDTO);
            }
        }

        return dto;
    }

    private static Instant toInstant(
            ResultSet rs,
            String column
    ) throws SQLException {
        Timestamp timestamp = rs.getTimestamp(column);
        return timestamp != null
                ? timestamp.toInstant()
                : null;
    }

}
