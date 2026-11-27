package com.xdp.inv.repository.custom;

import com.xdp.inv.dto.search.LotTransactionSearch;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.utils.MessageContext;
import com.xdp.scm_inv.sdk.dto.LotTransactionDTO;
import com.xdp.scm_inv.sdk.dto.LotTransactionTransferDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.DateUtils;
import com.xdp.scm_inv.sdk.utils.DbSanitizer;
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

import java.math.BigDecimal;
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

    /** Giai đoạn 2: query cũ đọc danh mục Kho, giữ để đối chiếu.
    public List<LotTransactionDTO> getListBy(
            RequestContext context, Set<Long> headerIds, String refType, Set<Long> ids) {
        try {
            headerIds = ObjectUtils.isNotEmpty(headerIds) ? new HashSet<>(headerIds) : Set.of(-1L);
            refType = Optional.ofNullable(refType).orElse("#");
            ids = ObjectUtils.isNotEmpty(ids) ? new HashSet<>(ids) : Set.of(-1L);

            String sql = ("""
                        SELECT
                            main.id, main.inv_header_id, main.inv_transaction_id,
                            main.lot_id, main.item_id, main.site_id, main.warehouse_id, main.location_id,
                            lm.code AS lot_code, it.code AS item_code, it.name AS item_name,
                            COALESCE(invt.pricing_method, it.pricing_method) AS pricing_method,
                            it.unit AS unit_base, COALESCE(main.standard_cost, invt.standard_cost, it.standard_cost) AS standard_cost,
                            site.code AS site_code, warehouse.code AS warehouse_code,
                            location.code AS location_code, main.location_type,
                            main.ref_code, main.ref_type, main.unit, main.quantity, main.unit_cost,
                            main.unit_cost_at_time, main.trans_code, main.expired_date, main.reason, main.action,
                            main.credit, main.debit,
                            main.company_id, main.create_date, main.create_by, main.modified_date,
                            main.update_by, main.version, main.status
                        FROM {db_schema}.lot_transaction main
                            LEFT JOIN {db_schema}.inv_transaction invt
                                ON invt.id = main.inv_transaction_id
                                AND invt.company_id = main.company_id
                            LEFT JOIN {db_schema}.item it
                                ON it.id = main.item_id AND it.company_id = main.company_id
                            LEFT JOIN {db_schema}.lot_master lm
                                ON lm.id = main.lot_id AND lm.company_id = main.company_id
                            LEFT JOIN {db_schema}.site site
                                ON site.id = main.site_id AND site.company_id = main.company_id
                            LEFT JOIN {db_schema}.warehouse warehouse
                                ON warehouse.id = main.warehouse_id AND warehouse.company_id = main.company_id
                            LEFT JOIN {db_schema}.warehouse_location location
                                ON location.id = main.location_id AND location.company_id = main.company_id
                        WHERE main.company_id = :cid
                            AND main.status <> 0
                            AND (-1 IN (:ids) OR main.id IN (:ids))
                            AND (-1 IN (:headerIds) OR main.inv_header_id IN (:headerIds))
                        ORDER BY main.create_date DESC
                    """);
            if (Objects.equals(refType, ApplicationConstants.LotAction.TRANSFER.name())) {
                sql = ("""
                            SELECT
                                main.id, main.inv_header_id, main.inv_transaction_id,
                                main.lot_id, main.item_id, main.site_id, main.warehouse_id, main.location_id,
                                lm.code AS lot_code, it.code AS item_code, it.name AS item_name,
                                COALESCE(invt.pricing_method, it.pricing_method) AS pricing_method,
                                it.unit AS unit_base, COALESCE(main.standard_cost, invt.standard_cost, it.standard_cost) AS standard_cost,
                                site.code AS site_code, warehouse.code AS warehouse_code,
                                location.code AS location_code, main.location_type,
                                main.ref_code, main.ref_type, main.unit, main.quantity, main.unit_cost,
                                main.unit_cost_at_time, main.trans_code, main.expired_date, main.reason, main.action,
                                main.credit, main.debit,
                                target.id                   AS to_id,
                                target.lot_id               AS to_lot_id,
                                target.item_id              AS to_item_id,
                                target.site_id              AS to_site_id,
                                target.warehouse_id         AS to_warehouse_id,
                                target.location_id          AS to_location_id,
                                targetLot.code              AS to_lot_code,
                                targetItem.code             AS to_item_code,
                                target.ref_code             AS to_ref_code,
                                target.ref_type             AS to_ref_type,
                                targetSite.code             AS to_site_code,
                                targetWarehouse.code        AS to_warehouse_code,
                                targetLocation.code         AS to_location_code,
                                target.location_type        AS to_location_type,
                                target.unit                 AS to_unit,
                                main.company_id, main.create_date, main.create_by, main.modified_date,
                                main.update_by, main.version, main.status
                            FROM {db_schema}.lot_transaction main
                                LEFT JOIN {db_schema}.inv_transaction invt
                                    ON invt.id = main.inv_transaction_id
                                    AND invt.company_id = main.company_id
                                LEFT JOIN {db_schema}.item it
                                    ON it.id = main.item_id AND it.company_id = main.company_id
                                LEFT JOIN {db_schema}.lot_master lm
                                    ON lm.id = main.lot_id AND lm.company_id = main.company_id
                                LEFT JOIN {db_schema}.site site
                                    ON site.id = main.site_id AND site.company_id = main.company_id
                                LEFT JOIN {db_schema}.warehouse warehouse
                                    ON warehouse.id = main.warehouse_id AND warehouse.company_id = main.company_id
                                LEFT JOIN {db_schema}.warehouse_location location
                                    ON location.id = main.location_id AND location.company_id = main.company_id
                                JOIN {db_schema}.lot_transaction target ON main.ref_code = target.ref_code
                                    AND target.company_id = main.company_id
                                    AND target.inv_header_id = main.inv_header_id
                                    AND target.inv_transaction_id IS NOT DISTINCT FROM main.inv_transaction_id
                                    AND target.ref_type = 'target'
                                    AND main.ref_type = 'source'
                                    AND target.status <> 0
                                    AND target.id != main.id
                                LEFT JOIN {db_schema}.site targetSite
                                    ON targetSite.id = target.site_id AND targetSite.company_id = target.company_id
                                LEFT JOIN {db_schema}.lot_master targetLot
                                    ON targetLot.id = target.lot_id AND targetLot.company_id = target.company_id
                                LEFT JOIN {db_schema}.item targetItem
                                    ON targetItem.id = target.item_id AND targetItem.company_id = target.company_id
                                LEFT JOIN {db_schema}.warehouse targetWarehouse
                                    ON targetWarehouse.id = target.warehouse_id AND targetWarehouse.company_id = target.company_id
                                LEFT JOIN {db_schema}.warehouse_location targetLocation
                                    ON targetLocation.id = target.location_id AND targetLocation.company_id = target.company_id
                                JOIN {db_schema}.inv_header ih
                                    ON ih.id = main.inv_header_id AND ih.company_id = main.company_id
                                   AND ih.transaction = 'TRANSFER'
                            WHERE main.company_id = :cid
                                AND main.status <> 0
                                AND (-1 IN (:ids) OR main.id IN (:ids))
                                AND (-1 IN (:headerIds) OR main.inv_header_id IN (:headerIds))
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
                    sql, parameters, (rs, rowNum) -> fromResultSet(rs, finalRefType));
        } catch (Exception e) {
            log.error("---> LotTransactionCustomRepo.getListBy() ---> Error when query data: ", e);
            throw new BusinessException(ApplicationConstants.ValidationCode.data_error_when_query, e.getMessage());
        }
    }
     */
    public List<LotTransactionDTO> getListBy(
            RequestContext context, Set<Long> headerIds, String refType, Set<Long> ids) {
        try {
            headerIds = ObjectUtils.isNotEmpty(headerIds) ? new HashSet<>(headerIds) : Set.of(-1L);
            refType = Optional.ofNullable(refType).orElse("#");
            ids = ObjectUtils.isNotEmpty(ids) ? new HashSet<>(ids) : Set.of(-1L);

            String sql = ("""
                        SELECT
                            main.id, main.inv_header_id, main.inv_transaction_id,
                            main.lot_id, main.item_id, main.site_id, main.warehouse_id, main.location_id,
                            lm.code AS lot_code,
                            invt.pricing_method AS pricing_method,
                            invt.base_unit AS unit_base, COALESCE(main.standard_cost, invt.standard_cost) AS standard_cost,
                            main.location_type,
                            main.ref_code, main.ref_type, main.unit, main.quantity, main.unit_cost,
                            main.unit_cost_at_time, main.trans_code, main.expired_date, main.reason, main.action,
                            main.credit, main.debit,
                            main.company_id, main.create_date, main.create_by, main.modified_date,
                            main.update_by, main.version, main.status
                        FROM {db_schema}.lot_transaction main
                            LEFT JOIN {db_schema}.inv_transaction invt
                                ON invt.id = main.inv_transaction_id
                                AND invt.company_id = main.company_id
                            LEFT JOIN {db_schema}.lot_master lm
                                ON lm.id = main.lot_id AND lm.company_id = main.company_id
                        WHERE main.company_id = :cid
                            AND main.status <> 0
                            AND (-1 IN (:ids) OR main.id IN (:ids))
                            AND (-1 IN (:headerIds) OR main.inv_header_id IN (:headerIds))
                        ORDER BY main.create_date DESC
                        """);
            if (Objects.equals(refType, ApplicationConstants.LotAction.TRANSFER.name())) {
                sql = ("""
                            SELECT
                                main.id, main.inv_header_id, main.inv_transaction_id,
                                main.lot_id, main.item_id, main.site_id, main.warehouse_id, main.location_id,
                                lm.code AS lot_code,
                                invt.pricing_method AS pricing_method,
                                invt.base_unit AS unit_base, COALESCE(main.standard_cost, invt.standard_cost) AS standard_cost,
                                main.location_type,
                                main.ref_code, main.ref_type, main.unit, main.quantity, main.unit_cost,
                                main.unit_cost_at_time, main.trans_code, main.expired_date, main.reason, main.action,
                                main.credit, main.debit,
                                target.id                   AS to_id,
                                target.lot_id               AS to_lot_id,
                                target.item_id              AS to_item_id,
                                target.site_id              AS to_site_id,
                                target.warehouse_id         AS to_warehouse_id,
                                target.location_id          AS to_location_id,
                                targetLot.code              AS to_lot_code,
                                target.ref_code             AS to_ref_code,
                                target.ref_type             AS to_ref_type,
                                target.location_type        AS to_location_type,
                                target.unit                 AS to_unit,
                                main.company_id, main.create_date, main.create_by, main.modified_date,
                                main.update_by, main.version, main.status
                            FROM {db_schema}.lot_transaction main
                                LEFT JOIN {db_schema}.inv_transaction invt
                                    ON invt.id = main.inv_transaction_id
                                    AND invt.company_id = main.company_id
                                LEFT JOIN {db_schema}.lot_master lm
                                    ON lm.id = main.lot_id AND lm.company_id = main.company_id
                                JOIN {db_schema}.lot_transaction target ON main.ref_code = target.ref_code
                                    AND target.company_id = main.company_id
                                    AND target.inv_header_id = main.inv_header_id
                                    AND target.inv_transaction_id IS NOT DISTINCT FROM main.inv_transaction_id
                                    AND target.ref_type = 'target'
                                    AND main.ref_type = 'source'
                                    AND target.status <> 0
                                    AND target.id != main.id
                                LEFT JOIN {db_schema}.lot_master targetLot
                                    ON targetLot.id = target.lot_id AND targetLot.company_id = target.company_id
                                JOIN {db_schema}.inv_header ih
                                    ON ih.id = main.inv_header_id AND ih.company_id = main.company_id
                                   AND ih.transaction = 'TRANSFER'
                            WHERE main.company_id = :cid
                                AND main.status <> 0
                                AND (-1 IN (:ids) OR main.id IN (:ids))
                                AND (-1 IN (:headerIds) OR main.inv_header_id IN (:headerIds))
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
                    sql, parameters, (rs, rowNum) -> fromResultSet(rs, finalRefType));
        } catch (Exception e) {
            log.error("---> LotTransactionCustomRepo.getListBy() ---> Error when query data: ", e);
            throw new BusinessException(ApplicationConstants.ValidationCode.data_error_when_query, e.getMessage());
        }
    }


    /** Giai đoạn 2: query cũ đọc danh mục Kho, giữ để đối chiếu.
    public Page<LotTransactionDTO> search(
            RequestContext context, LotTransactionSearch search, Pageable pageable) {
        try {
            search.setKeyword(
                    Optional.ofNullable(search.getKeyword()).orElse(ApplicationConstants.Symbol.HASHTAG.getValue()));
            search.setRefType(
                    Optional.ofNullable(search.getRefType()).orElse(ApplicationConstants.Symbol.HASHTAG.getValue()));
            search.setItemCode(
                    Optional.ofNullable(search.getItemCode()).orElse(ApplicationConstants.Symbol.HASHTAG.getValue()));
            search.setLotCode(
                    Optional.ofNullable(search.getLotCode()).orElse(ApplicationConstants.Symbol.HASHTAG.getValue()));
            search.setStatus(Optional.ofNullable(search.getStatus()).orElse(-1));

            String sql = ("""
                        SELECT
                            main.id, main.inv_header_id, main.inv_transaction_id,
                            main.lot_id, main.item_id, main.site_id, main.warehouse_id, main.location_id,
                            lm.code AS lot_code, it.code AS item_code, it.name AS item_name,
                            COALESCE(invt.pricing_method, it.pricing_method) AS pricing_method,
                            it.unit AS unit_base, COALESCE(main.standard_cost, invt.standard_cost, it.standard_cost) AS standard_cost,
                            site.code AS site_code, warehouse.code AS warehouse_code,
                            location.code AS location_code, main.location_type,
                            main.ref_code, main.ref_type, main.unit, main.quantity, main.unit_cost,
                            main.unit_cost_at_time, main.trans_code, main.expired_date, main.reason, main.action,
                            main.credit, main.debit,
                            main.company_id, main.create_date, main.create_by, main.modified_date,
                            main.update_by, main.version, main.status
                        FROM {db_schema}.lot_transaction main
                            LEFT JOIN {db_schema}.inv_transaction invt
                                ON invt.id = main.inv_transaction_id
                                AND invt.company_id = main.company_id
                            LEFT JOIN {db_schema}.item it
                                ON it.id = main.item_id AND it.company_id = main.company_id
                            LEFT JOIN {db_schema}.lot_master lm
                                ON lm.id = main.lot_id AND lm.company_id = main.company_id
                            LEFT JOIN {db_schema}.site site
                                ON site.id = main.site_id AND site.company_id = main.company_id
                            LEFT JOIN {db_schema}.warehouse warehouse
                                ON warehouse.id = main.warehouse_id AND warehouse.company_id = main.company_id
                            LEFT JOIN {db_schema}.warehouse_location location
                                ON location.id = main.location_id AND location.company_id = main.company_id
                        WHERE main.company_id = :cid
                            AND (
                                (LOWER(it.code) LIKE CONCAT('%', LOWER(:keyword), '%')
                                    OR LOWER(it.name) LIKE CONCAT('%', LOWER(:keyword), '%')
                                    -- OR LOWER(lm.code) LIKE CONCAT('%', LOWER(:keyword), '%')
                                    -- OR LOWER(lm.trans_code) LIKE CONCAT('%', LOWER(:keyword), '%')
                                    OR COALESCE(:keyword, '#') = '#')
                                )
                            AND (LOWER(it.code) LIKE CONCAT('%', LOWER(:itemCode), '%') OR :itemCode = '#')
                            AND (LOWER(lm.code) LIKE CONCAT('%', LOWER(:lotCode), '%') OR :lotCode = '#')
                            AND (main.inv_header_id = :invHeaderId)
                            AND (main.status = :status OR :status = -1)
                        ORDER BY main.create_date DESC
                        LIMIT :limit OFFSET :offset
                    """);

            if (Objects.equals(search.getRefType(), ApplicationConstants.LotAction.TRANSFER.name())) {
                sql = ("""
                            SELECT
                                main.id, main.inv_header_id, main.inv_transaction_id,
                                main.lot_id, main.item_id, main.site_id, main.warehouse_id, main.location_id,
                                lm.code AS lot_code, it.code AS item_code, it.name AS item_name,
                                COALESCE(invt.pricing_method, it.pricing_method) AS pricing_method,
                                it.unit AS unit_base, COALESCE(main.standard_cost, invt.standard_cost, it.standard_cost) AS standard_cost,
                                site.code AS site_code, warehouse.code AS warehouse_code,
                                location.code AS location_code, main.location_type,
                                main.ref_code, main.ref_type, main.unit, main.quantity, main.unit_cost,
                                main.unit_cost_at_time, main.trans_code, main.expired_date, main.reason, main.action,
                                main.credit, main.debit,
                                target.id                   AS to_id,
                                target.lot_id               AS to_lot_id,
                                target.item_id              AS to_item_id,
                                target.site_id              AS to_site_id,
                                target.warehouse_id         AS to_warehouse_id,
                                target.location_id          AS to_location_id,
                                targetLot.code              AS to_lot_code,
                                targetItem.code             AS to_item_code,
                                target.ref_code             AS to_ref_code,
                                target.ref_type             AS to_ref_type,
                                targetSite.code             AS to_site_code,
                                targetWarehouse.code        AS to_warehouse_code,
                                targetLocation.code         AS to_location_code,
                                target.location_type        AS to_location_type,
                                target.unit                 AS to_unit,
                                main.company_id, main.create_date, main.create_by, main.modified_date,
                                main.update_by, main.version, main.status
                            FROM {db_schema}.lot_transaction main
                                LEFT JOIN {db_schema}.inv_transaction invt
                                    ON invt.id = main.inv_transaction_id
                                    AND invt.company_id = main.company_id
                                LEFT JOIN {db_schema}.item it
                                    ON it.id = main.item_id AND it.company_id = main.company_id
                                LEFT JOIN {db_schema}.lot_master lm
                                    ON lm.id = main.lot_id AND lm.company_id = main.company_id
                                LEFT JOIN {db_schema}.site site
                                    ON site.id = main.site_id AND site.company_id = main.company_id
                                LEFT JOIN {db_schema}.warehouse warehouse
                                    ON warehouse.id = main.warehouse_id AND warehouse.company_id = main.company_id
                                LEFT JOIN {db_schema}.warehouse_location location
                                    ON location.id = main.location_id AND location.company_id = main.company_id
                                JOIN {db_schema}.lot_transaction target ON main.ref_code = target.ref_code
                                    AND target.company_id = main.company_id
                                    AND target.inv_header_id = main.inv_header_id
                                    AND target.inv_transaction_id IS NOT DISTINCT FROM main.inv_transaction_id
                                    AND target.ref_type = 'target'
                                    AND main.ref_type = 'source'
                                    AND target.status <> 0
                                    AND target.id != main.id
                                LEFT JOIN {db_schema}.site targetSite
                                    ON targetSite.id = target.site_id AND targetSite.company_id = target.company_id
                                LEFT JOIN {db_schema}.lot_master targetLot
                                    ON targetLot.id = target.lot_id AND targetLot.company_id = target.company_id
                                LEFT JOIN {db_schema}.item targetItem
                                    ON targetItem.id = target.item_id AND targetItem.company_id = target.company_id
                                LEFT JOIN {db_schema}.warehouse targetWarehouse
                                    ON targetWarehouse.id = target.warehouse_id AND targetWarehouse.company_id = target.company_id
                                LEFT JOIN {db_schema}.warehouse_location targetLocation
                                    ON targetLocation.id = target.location_id AND targetLocation.company_id = target.company_id
                                JOIN {db_schema}.inv_header ih
                                    ON ih.id = main.inv_header_id AND ih.company_id = main.company_id
                                   AND ih.transaction = 'TRANSFER'
                            WHERE main.company_id = :cid
                                AND main.status <> 0
                                AND (
                                    (LOWER(it.code) LIKE CONCAT('%', LOWER(:keyword), '%')
                                        OR LOWER(it.name) LIKE CONCAT('%', LOWER(:keyword), '%')
                                        -- OR LOWER(lm.code) LIKE CONCAT('%', LOWER(:keyword), '%')
                                        -- OR LOWER(lm.trans_code) LIKE CONCAT('%', LOWER(:keyword), '%')
                                        OR COALESCE(:keyword, '#') = '#')
                                    )
                                AND (LOWER(it.code) LIKE CONCAT('%', LOWER(:itemCode), '%') OR :itemCode = '#')
                                AND (LOWER(lm.code) LIKE CONCAT('%', LOWER(:lotCode), '%') OR :lotCode = '#')
                                AND (main.inv_header_id = :invHeaderId)
                                AND (main.status = :status OR :status = -1)
                            ORDER BY main.create_date DESC
                            LIMIT :limit OFFSET :offset
                        """);
            }

            sql = sql.replace("{db_schema}", getDBSchema());

            MapSqlParameterSource parameters = new MapSqlParameterSource();
            parameters.addValue("cid", context.getCompanyId());
            parameters.addValue("keyword", search.getKeyword());
            parameters.addValue("invHeaderId", search.getInvHeaderId());
            parameters.addValue("itemCode", search.getItemCode());
            parameters.addValue("lotCode", search.getLotCode());
            parameters.addValue("status", search.getStatus());
            parameters.addValue("limit", pageable.getPageSize());
            parameters.addValue("offset", pageable.getOffset());

            List<LotTransactionDTO> DTOs = jdbcTemplate.query(
                    sql, parameters, (rs, rowNum) -> fromResultSet(rs, search.getRefType()));

            int total = countTotalForQuery(context, search);

            return new PageImpl<>(DTOs, pageable, total);
        } catch (Exception e) {
            log.error("---> LotTransactionCustomRepo.search() ---> Error when query data: ", e);
            throw new BusinessException(ApplicationConstants.ValidationCode.data_error_when_query, e.getMessage());
        }
    }
     */
    public Page<LotTransactionDTO> searchByItemIds(
            RequestContext context, LotTransactionSearch search, Set<Long> matchingItemIds, Pageable pageable) {
        if (matchingItemIds.isEmpty()) {
            return Page.empty(pageable);
        }
        try {
            search.setKeyword(
                    Optional.ofNullable(search.getKeyword()).orElse(ApplicationConstants.Symbol.HASHTAG.getValue()));
            search.setRefType(
                    Optional.ofNullable(search.getRefType()).orElse(ApplicationConstants.Symbol.HASHTAG.getValue()));
            search.setItemCode(
                    Optional.ofNullable(search.getItemCode()).orElse(ApplicationConstants.Symbol.HASHTAG.getValue()));
            search.setLotCode(
                    Optional.ofNullable(search.getLotCode()).orElse(ApplicationConstants.Symbol.HASHTAG.getValue()));
            search.setStatus(Optional.ofNullable(search.getStatus()).orElse(-1));

            String sql = ("""
                        SELECT
                            main.id, main.inv_header_id, main.inv_transaction_id,
                            main.lot_id, main.item_id, main.site_id, main.warehouse_id, main.location_id,
                            lm.code AS lot_code,
                            invt.pricing_method AS pricing_method,
                            invt.base_unit AS unit_base, COALESCE(main.standard_cost, invt.standard_cost) AS standard_cost,
                            main.location_type,
                            main.ref_code, main.ref_type, main.unit, main.quantity, main.unit_cost,
                            main.unit_cost_at_time, main.trans_code, main.expired_date, main.reason, main.action,
                            main.credit, main.debit,
                            main.company_id, main.create_date, main.create_by, main.modified_date,
                            main.update_by, main.version, main.status
                        FROM {db_schema}.lot_transaction main
                            LEFT JOIN {db_schema}.inv_transaction invt
                                ON invt.id = main.inv_transaction_id
                                AND invt.company_id = main.company_id
                            LEFT JOIN {db_schema}.lot_master lm
                                ON lm.id = main.lot_id AND lm.company_id = main.company_id
                        WHERE main.company_id = :cid AND (-1 IN (:matchingItemIds) OR main.item_id IN (:matchingItemIds))
                            AND (LOWER(lm.code) LIKE CONCAT('%', LOWER(:lotCode), '%') OR :lotCode = '#')
                            AND (main.inv_header_id = :invHeaderId)
                            AND (main.status = :status OR :status = -1)
                        ORDER BY main.create_date DESC
                        LIMIT :limit OFFSET :offset
                        """);

            if (Objects.equals(search.getRefType(), ApplicationConstants.LotAction.TRANSFER.name())) {
                sql = ("""
                            SELECT
                                main.id, main.inv_header_id, main.inv_transaction_id,
                                main.lot_id, main.item_id, main.site_id, main.warehouse_id, main.location_id,
                                lm.code AS lot_code,
                                invt.pricing_method AS pricing_method,
                                invt.base_unit AS unit_base, COALESCE(main.standard_cost, invt.standard_cost) AS standard_cost,
                                main.location_type,
                                main.ref_code, main.ref_type, main.unit, main.quantity, main.unit_cost,
                                main.unit_cost_at_time, main.trans_code, main.expired_date, main.reason, main.action,
                                main.credit, main.debit,
                                target.id                   AS to_id,
                                target.lot_id               AS to_lot_id,
                                target.item_id              AS to_item_id,
                                target.site_id              AS to_site_id,
                                target.warehouse_id         AS to_warehouse_id,
                                target.location_id          AS to_location_id,
                                targetLot.code              AS to_lot_code,
                                target.ref_code             AS to_ref_code,
                                target.ref_type             AS to_ref_type,
                                target.location_type        AS to_location_type,
                                target.unit                 AS to_unit,
                                main.company_id, main.create_date, main.create_by, main.modified_date,
                                main.update_by, main.version, main.status
                            FROM {db_schema}.lot_transaction main
                                LEFT JOIN {db_schema}.inv_transaction invt
                                    ON invt.id = main.inv_transaction_id
                                    AND invt.company_id = main.company_id
                                LEFT JOIN {db_schema}.lot_master lm
                                    ON lm.id = main.lot_id AND lm.company_id = main.company_id
                                JOIN {db_schema}.lot_transaction target ON main.ref_code = target.ref_code
                                    AND target.company_id = main.company_id
                                    AND target.inv_header_id = main.inv_header_id
                                    AND target.inv_transaction_id IS NOT DISTINCT FROM main.inv_transaction_id
                                    AND target.ref_type = 'target'
                                    AND main.ref_type = 'source'
                                    AND target.status <> 0
                                    AND target.id != main.id
                                LEFT JOIN {db_schema}.lot_master targetLot
                                    ON targetLot.id = target.lot_id AND targetLot.company_id = target.company_id
                                JOIN {db_schema}.inv_header ih
                                    ON ih.id = main.inv_header_id AND ih.company_id = main.company_id
                                   AND ih.transaction = 'TRANSFER'
                            WHERE main.company_id = :cid AND (-1 IN (:matchingItemIds) OR main.item_id IN (:matchingItemIds))
                                AND main.status <> 0
                                AND (LOWER(lm.code) LIKE CONCAT('%', LOWER(:lotCode), '%') OR :lotCode = '#')
                                AND (main.inv_header_id = :invHeaderId)
                                AND (main.status = :status OR :status = -1)
                            ORDER BY main.create_date DESC
                            LIMIT :limit OFFSET :offset
                            """);
            }

            sql = sql.replace("{db_schema}", getDBSchema());

            MapSqlParameterSource parameters = new MapSqlParameterSource();
            parameters.addValue("cid", context.getCompanyId());
            parameters.addValue("matchingItemIds", matchingItemIds);
            parameters.addValue("keyword", search.getKeyword());
            parameters.addValue("invHeaderId", search.getInvHeaderId());
            parameters.addValue("itemCode", search.getItemCode());
            parameters.addValue("lotCode", search.getLotCode());
            parameters.addValue("status", search.getStatus());
            parameters.addValue("limit", pageable.getPageSize());
            parameters.addValue("offset", pageable.getOffset());

            List<LotTransactionDTO> DTOs = jdbcTemplate.query(
                    sql, parameters, (rs, rowNum) -> fromResultSet(rs, search.getRefType()));

            int total = countTotalForQueryByItemIds(context, search, matchingItemIds);

            return new PageImpl<>(DTOs, pageable, total);
        } catch (Exception e) {
            log.error("---> LotTransactionCustomRepo.search() ---> Error when query data: ", e);
            throw new BusinessException(ApplicationConstants.ValidationCode.data_error_when_query, e.getMessage());
        }
    }

    /** Giai đoạn 2: query cũ đọc danh mục Kho, giữ để đối chiếu.
    private int countTotalForQuery(RequestContext context, LotTransactionSearch search) {
        String countSql = ("""
                    SELECT COUNT(*)
                    FROM {db_schema}.lot_transaction main
                        LEFT JOIN {db_schema}.item it
                            ON it.id = main.item_id AND it.company_id = main.company_id
                        LEFT JOIN {db_schema}.lot_master lm
                            ON lm.id = main.lot_id AND lm.company_id = main.company_id
                    WHERE main.company_id = :cid
                        AND (
                            (LOWER(it.code) LIKE CONCAT('%', LOWER(:keyword), '%')
                                OR LOWER(it.name) LIKE CONCAT('%', LOWER(:keyword), '%')
                                -- OR LOWER(lm.code) LIKE CONCAT('%', LOWER(:keyword), '%')
                                -- OR LOWER(lm.trans_code) LIKE CONCAT('%', LOWER(:keyword), '%')
                                OR COALESCE(:keyword, '#') = '#')
                            )
                        AND (LOWER(it.code) LIKE CONCAT('%', LOWER(:itemCode), '%') OR :itemCode = '#')
                        AND (LOWER(lm.code) LIKE CONCAT('%', LOWER(:lotCode), '%') OR :lotCode = '#')
                        AND (main.inv_header_id = :invHeaderId)
                        AND (main.status = :status OR :status = -1)
                """);

        if (Objects.equals(search.getRefType(), ApplicationConstants.LotAction.TRANSFER.name())) {
            countSql = ("""
                        SELECT COUNT(*)
                        FROM {db_schema}.lot_transaction main
                            LEFT JOIN {db_schema}.item it
                                ON it.id = main.item_id AND it.company_id = main.company_id
                            LEFT JOIN {db_schema}.lot_master lm
                                ON lm.id = main.lot_id AND lm.company_id = main.company_id
                            JOIN {db_schema}.lot_transaction target ON main.ref_code = target.ref_code
                                AND target.company_id = main.company_id
                                AND target.inv_header_id = main.inv_header_id
                                AND target.inv_transaction_id IS NOT DISTINCT FROM main.inv_transaction_id
                                AND target.ref_type = 'target'
                                AND main.ref_type = 'source'
                                AND target.status <> 0
                                AND target.id != main.id
                            JOIN {db_schema}.inv_header ih
                                ON ih.id = main.inv_header_id AND ih.company_id = main.company_id
                               AND ih.transaction = 'TRANSFER'
                        WHERE main.company_id = :cid
                            AND main.status <> 0
                            AND (
                                (LOWER(it.code) LIKE CONCAT('%', LOWER(:keyword), '%')
                                    OR LOWER(it.name) LIKE CONCAT('%', LOWER(:keyword), '%')
                                    -- OR LOWER(lm.code) LIKE CONCAT('%', LOWER(:keyword), '%')
                                    -- OR LOWER(lm.trans_code) LIKE CONCAT('%', LOWER(:keyword), '%')
                                    OR COALESCE(:keyword, '#') = '#')
                                )
                            AND (LOWER(it.code) LIKE CONCAT('%', LOWER(:itemCode), '%') OR :itemCode = '#')
                            AND (LOWER(lm.code) LIKE CONCAT('%', LOWER(:lotCode), '%') OR :lotCode = '#')
                            AND (main.inv_header_id = :invHeaderId)
                            AND (main.status = :status OR :status = -1)
                    """);
        }

        countSql = countSql.replace("{db_schema}", getDBSchema());

        MapSqlParameterSource parameters = new MapSqlParameterSource();
        parameters.addValue("cid", context.getCompanyId());
        parameters.addValue("keyword", search.getKeyword());
        parameters.addValue("invHeaderId", search.getInvHeaderId());
        parameters.addValue("itemCode", search.getItemCode());
        parameters.addValue("lotCode", search.getLotCode());
        parameters.addValue("status", search.getStatus());

        return jdbcTemplate.queryForObject(countSql, parameters, Integer.class);
    }
     */
    private int countTotalForQueryByItemIds(RequestContext context, LotTransactionSearch search, Set<Long> matchingItemIds) {
        String countSql = ("""
                    SELECT COUNT(*)
                    FROM {db_schema}.lot_transaction main
                        LEFT JOIN {db_schema}.lot_master lm
                            ON lm.id = main.lot_id AND lm.company_id = main.company_id
                    WHERE main.company_id = :cid AND (-1 IN (:matchingItemIds) OR main.item_id IN (:matchingItemIds))
                        AND (LOWER(lm.code) LIKE CONCAT('%', LOWER(:lotCode), '%') OR :lotCode = '#')
                        AND (main.inv_header_id = :invHeaderId)
                        AND (main.status = :status OR :status = -1)
                    """);

        if (Objects.equals(search.getRefType(), ApplicationConstants.LotAction.TRANSFER.name())) {
            countSql = ("""
                        SELECT COUNT(*)
                        FROM {db_schema}.lot_transaction main
                            LEFT JOIN {db_schema}.lot_master lm
                                ON lm.id = main.lot_id AND lm.company_id = main.company_id
                            JOIN {db_schema}.lot_transaction target ON main.ref_code = target.ref_code
                                AND target.company_id = main.company_id
                                AND target.inv_header_id = main.inv_header_id
                                AND target.inv_transaction_id IS NOT DISTINCT FROM main.inv_transaction_id
                                AND target.ref_type = 'target'
                                AND main.ref_type = 'source'
                                AND target.status <> 0
                                AND target.id != main.id
                            JOIN {db_schema}.inv_header ih
                                ON ih.id = main.inv_header_id AND ih.company_id = main.company_id
                               AND ih.transaction = 'TRANSFER'
                        WHERE main.company_id = :cid AND (-1 IN (:matchingItemIds) OR main.item_id IN (:matchingItemIds))
                            AND main.status <> 0
                            AND (LOWER(lm.code) LIKE CONCAT('%', LOWER(:lotCode), '%') OR :lotCode = '#')
                            AND (main.inv_header_id = :invHeaderId)
                            AND (main.status = :status OR :status = -1)
                        """);
        }

        countSql = countSql.replace("{db_schema}", getDBSchema());

        MapSqlParameterSource parameters = new MapSqlParameterSource();
        parameters.addValue("cid", context.getCompanyId());
        parameters.addValue("matchingItemIds", matchingItemIds);
        parameters.addValue("keyword", search.getKeyword());
        parameters.addValue("invHeaderId", search.getInvHeaderId());
        parameters.addValue("itemCode", search.getItemCode());
        parameters.addValue("lotCode", search.getLotCode());
        parameters.addValue("status", search.getStatus());

        return jdbcTemplate.queryForObject(countSql, parameters, Integer.class);
    }

    @Override
    public StringBuilder getInsertSql() {
        StringBuilder sql = new StringBuilder();
        String textSymbol = "(" + StringUtils.generateSymbolByQuantity(29, "?") + ")";
        sql.append("INSERT INTO {db_schema}.lot_transaction( \n");
        sql.append("company_id, create_by, create_date, modified_date, status, update_by, version, \n");
        sql.append(
                "id, inv_header_id, inv_transaction_id, lot_id, item_id, site_id, warehouse_id, location_id, location_type, \n");
        sql.append("ref_code, ref_type, unit, quantity, unit_cost, standard_cost, unit_cost_at_time, \n");
        sql.append("trans_code, expired_date, reason, action, credit, debit) \n");
        sql.append("VALUES ").append(textSymbol).append(" \n");

        return new StringBuilder(sql.toString().replace("{db_schema}", getDBSchema()));
    }

    @Override
    public StringBuilder getUpdateSql() {
        String sql = """
                UPDATE {db_schema}.lot_transaction SET \s
                update_by = ?, modified_date = ?, version = ?, status = ?, inv_header_id = ?, inv_transaction_id = ?, \s
                lot_id = ?, item_id = ?, site_id = ?, warehouse_id = ?, location_id = ?, location_type = ?, ref_code = ?, ref_type = ?, unit = ?, \s
                quantity = ?, unit_cost = ?, standard_cost = COALESCE(?, standard_cost), unit_cost_at_time = ?, trans_code = ?, expired_date = ?, reason = ?, action = ?, credit = ?, debit = ? \s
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

    public StringBuilder getDeleteRefCodesSql() {
        String sql = "DELETE FROM {db_schema}.lot_transaction WHERE company_id = ? AND ref_code = ?";
        return new StringBuilder(sql.replace("{db_schema}", getDBSchema()));
    }

    public void processSaveAll(Connection connection, RequestContext context, List<LotTransactionDTO> records) {
        validateRequiredReferences(records);
        XDPBaseBatchSaver.processSaveAll(
                connection,
                context,
                records,
                getName(),
                this,
                this::insertPrePared,
                this::updatePrePared,
                LotTransactionDTO::isNew, // Kiem tra dieu kien tao moi
                record -> record.setId(Optional.ofNullable(record.getId()).orElse(snowflakeId.nextId())) // Bo sung them
                // cua Insert
                // neu chua co
                // ID tu tao ID
        );
    }

    /**
     * Chặn dữ liệu lỗi ngay trước JDBC batch vì production không bật ddl-auto và không thể
     * chỉ dựa vào nullable=false trên entity để bảo vệ dữ liệu.
     */
    static void validateRequiredReferences(List<LotTransactionDTO> records) {
        if (ObjectUtils.isEmpty(records)) {
            return;
        }
        for (LotTransactionDTO record : records) {
            if (record == null) {
                throw new BusinessException(ApplicationConstants.ValidationCode.request_invalid);
            }
            if (record.getItemId() == null) {
                throw new BusinessException(ApplicationConstants.ValidationCode.item_validate_not_found_id);
            }
            if (record.getSiteId() == null) {
                throw new BusinessException(ApplicationConstants.ValidationCode.lot_transaction_not_blank_site_code);
            }
            if (record.getWarehouseId() == null) {
                throw new BusinessException(ApplicationConstants.ValidationCode.lot_transaction_not_blank_warehouse_code);
            }
            if (record.getQuantity() != null) {
                if (record.getQuantity().compareTo(BigDecimal.ZERO) < 0) {
                    throw new BusinessException(
                            ApplicationConstants.ValidationCode.lot_transaction_validate_quantity_invalid);
                }
                if (record.getQuantity().compareTo(BigDecimal.ZERO) == 0 && !isAdjustment(record)) {
                    throw new BusinessException(
                            ApplicationConstants.ValidationCode.lot_transaction_validate_quantity_invalid);
                }
            }
            if (record.isNew()
                    && ApplicationConstants.PricingMethod.isStandardCost(record.getPricingMethod())
                    && (record.getStandardCost() == null
                    || record.getStandardCost().compareTo(BigDecimal.ZERO) <= 0)) {
                throw new BusinessException(
                        ApplicationConstants.ValidationCode.item_validate_required_standard_cost);
            }
        }
    }

    static boolean isAdjustment(LotTransactionDTO record) {
        if (record == null) {
            return false;
        }
        String action = record.getAction();
        if (StringUtils.isNotBlank(action)) {
            // Loại movement đã biết phải thắng metadata tiền; GI/TRANSFER không được lách quantity=0.
            return isAdjustmentAction(action);
        }
        // Tương thích dòng điều chỉnh cũ chưa lưu action; không suy loại từ một phần mã cấu hình.
        return isAdjustmentAction(record.getTransCode())
                || ApplicationConstants.AdjustType.AUDIT.getValue().equalsIgnoreCase(record.getRefType())
                || record.getAdjustDiffAmount() != null;
    }

    private static boolean isAdjustmentAction(String action) {
        if (action == null) {
            return false;
        }
        String normalized = action.trim();
        return ApplicationConstants.TransactionType.ADJ.getValue().equalsIgnoreCase(normalized)
                || ApplicationConstants.TransactionType.ADJ_IN.getValue().equalsIgnoreCase(normalized)
                || ApplicationConstants.TransactionType.ADJ_OUT.getValue().equalsIgnoreCase(normalized)
                || ApplicationConstants.LotAction.ADJUSTMENT.name().equalsIgnoreCase(normalized);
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
            String messageDetail = MessageContext.getMessage(
                    ApplicationConstants.ValidationCode.data_save_error_when_save.getMsg(), new Object[]{message});
            log.error("---> {}.deleteByTransactionIds() ---> Error: {}", getName(), messageDetail);
            throw new BusinessException("1997", messageDetail, e);
        }
    }

    public void deleteByRefCodes(Connection connection, RequestContext context, Set<String> refCodes) {
        if (ObjectUtils.isEmpty(refCodes)) {
            return;
        }

        int batchSize = getBatchSize();
        StringBuilder deleteSql = getDeleteRefCodesSql();

        try (PreparedStatement psDelete = connection.prepareStatement(deleteSql.toString())) {
            int count = 0;

            for (String refCode : refCodes) {
                deleteRefCodePrepared(psDelete, context, refCode);
                psDelete.addBatch();
                count++;

                if (count % batchSize == 0) {
                    psDelete.executeBatch();
                }
            }

            psDelete.executeBatch();
            log.info("---> {}.deleteByRefCodes() ---> Count: {}", getName(), count);
        } catch (SQLException e) {
            String message = Optional.ofNullable(e.getNextException())
                    .map(SQLException::getMessage)
                    .orElse(e.getMessage());
            String messageDetail = MessageContext.getMessage(
                    ApplicationConstants.ValidationCode.data_save_error_when_save.getMsg(), new Object[]{message});
            log.error("---> {}.deleteByRefCodes() ---> Error: {}", getName(), messageDetail, e);
            throw new BusinessException("1997", messageDetail, e);
        }
    }

    private void insertPrePared(PreparedStatement preparedStatement, RequestContext context, LotTransactionDTO dto)
            throws SQLException {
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
                dto.getInvHeaderId(),
                dto.getInvTransactionId(),
                dto.getLotId(),
                dto.getItemId(),
                dto.getSiteId(),
                dto.getWarehouseId(),
                dto.getLocationId(),
                DbSanitizer.clean(dto.getLocationType()),
                DbSanitizer.clean(dto.getRefCode()),
                DbSanitizer.clean(dto.getRefType()),
                DbSanitizer.clean(dto.getUnit()),
                dto.getQuantity(),
                dto.getUnitCost(),
                dto.getStandardCost(),
                dto.getUnitCostAtTime(),
                DbSanitizer.clean(dto.getTransCode()),
                DateUtils.toTimestamp(dto.getExpiredDate()),
                DbSanitizer.clean(dto.getReason()),
                DbSanitizer.clean(dto.getAction()),
                DbSanitizer.clean(dto.getCredit()),
                DbSanitizer.clean(dto.getDebit()));
    }

    private void updatePrePared(PreparedStatement preparedStatement, RequestContext context, LotTransactionDTO dto)
            throws SQLException {
        Timestamp now = new Timestamp(System.currentTimeMillis());

        JdbcParameterBinder.bind(preparedStatement,
                context.getRequester(),
                JdbcParameterBinder.typed(now, Types.TIMESTAMP),
                Optional.ofNullable(dto.getVersion()).orElse(0L) + 1,
                dto.getStatus(),
                dto.getInvHeaderId(),
                dto.getInvTransactionId(),
                dto.getLotId(),
                dto.getItemId(),
                dto.getSiteId(),
                dto.getWarehouseId(),
                dto.getLocationId(),
                DbSanitizer.clean(dto.getLocationType()),
                DbSanitizer.clean(dto.getRefCode()),
                DbSanitizer.clean(dto.getRefType()),
                DbSanitizer.clean(dto.getUnit()),
                dto.getQuantity(),
                dto.getUnitCost(),
                dto.getStandardCost(),
                dto.getUnitCostAtTime(),
                DbSanitizer.clean(dto.getTransCode()),
                DateUtils.toTimestamp(dto.getExpiredDate()),
                DbSanitizer.clean(dto.getReason()),
                DbSanitizer.clean(dto.getAction()),
                DbSanitizer.clean(dto.getCredit()),
                DbSanitizer.clean(dto.getDebit()),
                context.getCompanyId(),
                dto.getId());
    }

    private void deleteTransactionIdPrepared(PreparedStatement ps, RequestContext context, Long transactionId)
            throws SQLException {
        JdbcParameterBinder.bind(ps, context.getCompanyId(), transactionId);
    }

    private void deleteRefCodePrepared(PreparedStatement ps, RequestContext context, String refCode)
            throws SQLException {
        JdbcParameterBinder.bind(ps, context.getCompanyId(), refCode);
    }

    public static LotTransactionDTO fromResultSet(
            ResultSet rs,
            String refType) throws SQLException {
        LotTransactionDTO dto = new LotTransactionDTO();

        dto.setId(rs.getLong("id"));
        dto.setInvHeaderId(rs.getLong("inv_header_id"));
        dto.setInvTransactionId(rs.getLong("inv_transaction_id"));
        dto.setLotCode(rs.getString("lot_code"));
        dto.setPricingMethod(rs.getString("pricing_method"));
        dto.setUnitBase(rs.getString("unit_base"));
        dto.setStandardCost(rs.getBigDecimal("standard_cost"));
        dto.setLotId((Long) rs.getObject("lot_id"));
        dto.setItemId((Long) rs.getObject("item_id"));
        dto.setSiteId((Long) rs.getObject("site_id"));
        dto.setWarehouseId((Long) rs.getObject("warehouse_id"));
        dto.setLocationId((Long) rs.getObject("location_id"));
        dto.setLocationType(rs.getString("location_type"));
        dto.setRefCode(rs.getString("ref_code"));
        dto.setRefType(rs.getString("ref_type"));
        dto.setUnit(rs.getString("unit"));
        dto.setQuantity(rs.getBigDecimal("quantity"));
        dto.setUnitCost(rs.getBigDecimal("unit_cost"));
        dto.setUnitCostAtTime(rs.getBigDecimal("unit_cost_at_time"));
        dto.setTransCode(rs.getString("trans_code"));
        dto.setCredit(rs.getString("credit"));
        dto.setDebit(rs.getString("debit"));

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
                LotTransactionTransferDTO lotTransactionTransferDTO = LotTransactionTransferDTO.builder()
                        .id(rs.getLong("to_id"))
                        .lotId((Long) rs.getObject("to_lot_id"))
                        .lotCode(rs.getString("to_lot_code"))
                        .itemId((Long) rs.getObject("to_item_id"))
                        .refType(rs.getString("to_ref_type"))
                        .refCode(toRefCode)
                        .siteId((Long) rs.getObject("to_site_id"))
                        .warehouseId((Long) rs.getObject("to_warehouse_id"))
                        .locationId((Long) rs.getObject("to_location_id"))
                        .locationType(rs.getString("to_location_type"))
                        .unit(rs.getString("to_unit"))
                        .quantity(Optional.ofNullable(dto.getQuantity()).orElse(BigDecimal.ZERO))
                        .unitCost(Optional.ofNullable(dto.getUnitCost()).orElse(BigDecimal.ZERO))
                        .build();

                dto.setLotTransactionTransferDTO(lotTransactionTransferDTO);
            }
        }

        return dto;
    }

    private static Instant toInstant(
            ResultSet rs,
            String column) throws SQLException {
        Timestamp timestamp = rs.getTimestamp(column);
        return timestamp != null
                ? timestamp.toInstant()
                : null;
    }

}
