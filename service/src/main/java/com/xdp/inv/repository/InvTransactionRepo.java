package com.xdp.inv.repository;

import com.xdp.inv.dto.response.ItemTransactionResponse;
import com.xdp.inv.dto.response.WarehouseTransactionStatsDTO;
import com.xdp.inv.model.InvTransaction;
import com.xdp.lib.repo.BaseRepo;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Date;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;

@Repository
public interface InvTransactionRepo extends BaseRepo<InvTransaction, Long> {

    Optional<InvTransaction> findByCompanyIdAndId(Long cid, Long id);

    List<InvTransaction> findByCompanyIdAndItemId(Long cid, Long itemId);

    List<InvTransaction> findByCompanyIdAndState(Long cid, String state);

    Stream<InvTransaction> findByCompanyIdAndInvHeaderId(Long cid, Long invHeaderId);

    @Query("SELECT i FROM InvTransaction i" +
            "    WHERE i.companyId = :companyId " +
            "       AND (i.itemCode LIKE CONCAT('%', :keyword, '%') OR :keyword = '#') " +
            "       AND (-1 = :status OR i.status = :status) " +
            "    ORDER BY i.createDate DESC ")
    Page<InvTransaction> findByCompanyId(
            @Param("companyId") Long companyId,
            @Param("keyword") String keyword,
            @Param("status") Integer status,
            Pageable pageable
    );

    @Query("SELECT i FROM InvTransaction i WHERE i.companyId = :companyId and i.code in :codes")
    Stream<InvTransaction> getByCodes(@Param("companyId") Long companyId, @Param("codes") Set<String> codes);

    @Query("""
                SELECT
                    trans.id AS id,
                    trans.refId AS refId,
                    trans.refCode AS refCode,
                    trans.itemId AS itemId,
                    trans.invHeaderId AS invHeaderId,
                    i.name AS itemName,
                    i.code AS itemCode,
                    i.pricingMethod AS itemPricingMethod,
                    trans.siteId AS siteId,
                    trans.warehouseId AS warehouseId,
                    trans.locationId AS locationId,
                    trans.locationCode AS locationCode,
                    trans.quantity AS quantity,
                    trans.totalAmount AS totalAmount,
                    trans.unitCost AS unitCost,
                    trans.unit AS unit,
                    trans.description AS description
                FROM InvTransaction trans
                    INNER JOIN Item i ON i.id = trans.itemId
                WHERE i.companyId = :companyId
                  AND trans.invHeaderId = :invHeaderId
                ORDER BY trans.createDate DESC
            """)
    Stream<ItemTransactionResponse> getByInvHeader(
            @Param("companyId") Long companyId,
            @Param("invHeaderId") Long invHeaderId
    );

    @Query("""
                SELECT
                    trans.id AS id,
                    trans.refId AS refId,
                    trans.refCode AS refCode,
                    trans.refHeaderCode AS refHeaderCode,
                    trans.itemId AS itemId,
                    trans.invHeaderId AS invHeaderId,
                    i.name AS itemName,
                    i.code AS itemCode,
                    i.pricingMethod AS itemPricingMethod,
                    trans.siteId AS siteId,
                    trans.warehouseId AS warehouseId,
                    trans.locationId AS locationId,
                    trans.locationCode AS locationCode,
                    trans.quantity AS quantity,
                    trans.totalAmount AS totalAmount,
                    trans.unitCost AS unitCost,
                    trans.unit AS unit,
                    trans.coaId AS coaId,
                    trans.sobId AS sobId,
                    trans.debit AS debit,
                    trans.credit AS credit,
                    trans.description AS description
                FROM InvTransaction trans
                INNER JOIN Item i ON i.id = trans.itemId
                WHERE i.companyId = :companyId
                  AND trans.invHeaderId IN :headerIds
                ORDER BY trans.createDate DESC
            """)
    Stream<ItemTransactionResponse> getByHeaders(
            @Param("companyId") Long companyId,
            @Param("headerIds") Set<Long> headerIds
    );

    @Query(value = """
            SELECT
                trans.id AS id,
                trans.ref_id AS refId,
                trans.ref_code AS refCode,
                trans.ref_header_code AS refHeaderCode,
                trans.item_id AS itemId,
                trans.inv_header_id AS invHeaderId,
                i.name AS itemName,
                i.code AS itemCode,
                i.unit AS baseUnit,
                i.pricing_method AS itemPricingMethod,
                trans.site_id AS siteId,
                trans.warehouse_id AS warehouseId,
                trans.location_id AS locationId,
                trans.location_code AS locationCode,
                trans.lot_id AS lotId,
                lm.code AS lotCode,
                trans.coa_id AS coaId,
                trans.sob_id AS sobId,
                trans.debit AS debit,
                trans.credit AS credit,
                trans.quantity AS quantity,
                trans.total_amount AS totalAmount,
                trans.adjust_diff_amount AS adjustDiffAmount,
                trans.unit_cost AS unitCost,
                trans.unit AS unit,
                trans.description AS description,
                trans.create_by AS createBy,
                trans.create_date AS createDate,
                trans.modified_date AS modifiedDate,
                trans.update_by AS updateBy,
                ROUND(COALESCE(iwh.available, 0)::numeric, 2) AS available,
                ex_data.exchanges AS exchanges,
                ex_data.infoExchanges AS infoExchanges,
                jsonb_build_object(
                    'id', lm.id,
                    'quantity', lm.quantity,
                    'available', ROUND(COALESCE(lm.available, 0)::numeric, 2),
                    'unitCost', lm.unit_cost,
                )::text AS lotInfo
            FROM {h-schema}inv_transaction trans
            INNER JOIN {h-schema}item i
                ON i.id = trans.item_id
            LEFT JOIN {h-schema}item_warehouse iwh
                ON iwh.item_id = trans.item_id
               AND iwh.warehouse_id = trans.warehouse_id
               AND iwh.site_id = trans.site_id
               AND iwh.status = 1
            LEFT JOIN {h-schema}lot_master lm
                ON lm.id = trans.lot_id
            LEFT JOIN LATERAL (
                SELECT
                    (
                        SELECT jsonb_agg(to_jsonb(ex_unit))
                        FROM unnest(
                                 COALESCE(
                                     ARRAY_AGG(e2.from_unit) FILTER (WHERE e2.from_unit IS NOT NULL),
                                     ARRAY[]::varchar[]
                                 )
                                 || ARRAY[i.unit]
                             ) AS t(ex_unit)
                    ) AS exchanges,
                    (
                        SELECT jsonb_agg(
                                   jsonb_build_object(
                                       'unit', ex_unit,
                                       'rate', ROUND(COALESCE(e3.rate, 1)::numeric, 2),
                                       'available',
                                           CASE
                                               WHEN ex_unit = i.unit
                                                   THEN ROUND(COALESCE(iwh.available, 0)::numeric, 2)
                                               ELSE ROUND(
                                                        (COALESCE(iwh.available, 0)
                                                         / NULLIF(COALESCE(e3.rate, 1), 0)
                                                        )::numeric,
                                                        2
                                                    )
                                           END
                                   )
                               )
                        FROM unnest(
                                 COALESCE(
                                     ARRAY_AGG(e2.from_unit) FILTER (WHERE e2.from_unit IS NOT NULL),
                                     ARRAY[]::varchar[]
                                 )
                                 || ARRAY[i.unit]
                             ) AS t(ex_unit)
                        LEFT JOIN {h-schema}item_exchange e3
                            ON e3.company_id = i.company_id
                           AND e3.item_id = i.id
                           AND e3.from_unit = ex_unit
                    ) AS infoExchanges
                FROM {h-schema}item_exchange e2
                WHERE e2.company_id = i.company_id
                  AND e2.item_id = i.id
            ) ex_data ON TRUE
            WHERE
                trans.company_id = :cid
                AND trans.inv_header_id = :invHeaderId
                AND (
                    LOWER(CONCAT(COALESCE(i.code, ''), COALESCE(i.name, '')))
                    LIKE CONCAT('%', LOWER(:keyword), '%') OR :keyword = '#'
                )
                AND (-1 = :status OR i.status = :status)
            GROUP BY
                trans.id,
                trans.ref_id,
                trans.ref_code,
                trans.ref_header_code,
                trans.item_id,
                trans.inv_header_id,
                i.name,
                i.code,
                i.pricing_method,
                i.unit,
                trans.site_id,
                trans.warehouse_id,
                trans.location_id,
                trans.location_code,
                trans.lot_id,
                lm.id,
                lm.code,
                lm.quantity,
                lm.available,
                lm.unit_cost,
                trans.coa_id,
                trans.sob_id,
                trans.debit,
                trans.credit,
                trans.quantity,
                trans.total_amount,
                trans.adjust_diff_amount,
                trans.unit_cost,
                trans.unit,
                trans.description,
                trans.create_by,
                trans.create_date,
                trans.modified_date,
                trans.update_by,
                iwh.available,
                ex_data.exchanges,
                ex_data.infoExchanges
            ORDER BY trans.create_date DESC
                     """,
            countQuery = """
                      SELECT COUNT(*)
                      FROM {h-schema}inv_transaction trans
                      INNER JOIN {h-schema}item i ON i.id = trans.item_id
                      LEFT JOIN {h-schema}item_exchange e ON e.company_id = i.company_id AND e.item_id = i.id
                      WHERE (trans.company_id = :cid)
                        AND (trans.inv_header_id = :invHeaderId)
                        AND (
                             LOWER(CONCAT(COALESCE(i.code, ''), COALESCE(i.name, ''))) 
                             LIKE CONCAT('%', LOWER(:keyword), '%') OR :keyword = '#'
                        )
                        AND (-1 = :status OR i.status = :status)
                    """,
            nativeQuery = true)
    Page<ItemTransactionResponse> findByCompanyIdAndInvHeader(
            @Param("cid") Long cid,
            @Param("invHeaderId") Long invHeaderId,
            @Param("keyword") String keyword,
            @Param("status") Integer status,
            Pageable pageable
    );

    @Query(value = """
            SELECT
                trans.id AS id,
                trans.ref_id AS refId,
                trans.ref_code AS refCode,
                trans.ref_header_code AS refHeaderCode,
                trans.item_id AS itemId,
                trans.inv_header_id AS invHeaderId,
                i.name AS itemName,
                i.code AS itemCode,
                i.unit AS baseUnit,
                i.pricing_method AS itemPricingMethod,
                trans.site_id AS siteId,
                trans.warehouse_id AS warehouseId,
                trans.location_id AS locationId,
                trans.location_code AS locationCode,
                trans.lot_id AS lotId,
                lm.code AS lotCode,
                trans.coa_id AS coaId,
                trans.sob_id AS sobId,
                trans.debit AS debit,
                trans.credit AS credit,
                trans.quantity AS quantity,
                trans.total_amount AS totalAmount,
                trans.adjust_diff_amount AS adjustDiffAmount,
                trans.unit_cost AS unitCost,
                trans.unit AS unit,
                trans.description AS description,
                trans.create_by AS createBy,
                trans.create_date AS createDate,
                trans.modified_date AS modifiedDate,
                trans.update_by AS updateBy,
                ROUND(COALESCE(iwh.available, 0)::numeric, 2) AS available,
                ex_data.exchanges AS exchanges,
                ex_data.infoExchanges AS infoExchanges,
                jsonb_build_object(
                    'id', lm.id,
                    'quantity', lm.quantity,
                    'available', ROUND(COALESCE(lm.available, 0)::numeric, 2),
                    'unitCost', lm.unit_cost
                )::text AS lotInfo
            FROM {h-schema}inv_transaction trans
            INNER JOIN {h-schema}item i
                ON i.id = trans.item_id
            LEFT JOIN {h-schema}item_warehouse iwh
                ON iwh.item_id = trans.item_id
               AND iwh.warehouse_id = trans.warehouse_id
               AND iwh.site_id = trans.site_id
               AND iwh.status = 1
            LEFT JOIN {h-schema}lot_master lm
                ON lm.id = trans.lot_id
            LEFT JOIN LATERAL (
                SELECT
                    (
                        SELECT jsonb_agg(to_jsonb(ex_unit))
                        FROM unnest(
                                 COALESCE(
                                     ARRAY_AGG(e2.from_unit) FILTER (WHERE e2.from_unit IS NOT NULL),
                                     ARRAY[]::varchar[]
                                 )
                                 || ARRAY[i.unit]
                             ) AS t(ex_unit)
                    ) AS exchanges,
                    (
                        SELECT jsonb_agg(
                                   jsonb_build_object(
                                       'unit', ex_unit,
                                       'rate', ROUND(COALESCE(e3.rate, 1)::numeric, 2),
                                       'available',
                                           CASE
                                               WHEN ex_unit = i.unit
                                                   THEN ROUND(COALESCE(iwh.available, 0)::numeric, 2)
                                               ELSE ROUND(
                                                        (COALESCE(iwh.available, 0)
                                                         / NULLIF(COALESCE(e3.rate, 1), 0)
                                                        )::numeric,
                                                        2
                                                    )
                                           END
                                   )
                               )
                        FROM unnest(
                                 COALESCE(
                                     ARRAY_AGG(e2.from_unit) FILTER (WHERE e2.from_unit IS NOT NULL),
                                     ARRAY[]::varchar[]
                                 )
                                 || ARRAY[i.unit]
                             ) AS t(ex_unit)
                        LEFT JOIN {h-schema}item_exchange e3
                            ON e3.company_id = i.company_id
                           AND e3.item_id = i.id
                           AND e3.from_unit = ex_unit
                    ) AS infoExchanges
                FROM {h-schema}item_exchange e2
                WHERE e2.company_id = i.company_id
                  AND e2.item_id = i.id
            ) ex_data ON TRUE
            WHERE
                trans.company_id = :cid
                AND trans.inv_header_id = :invHeaderId
                AND (
                    LOWER(CONCAT(COALESCE(i.code, ''), COALESCE(i.name, '')))
                    LIKE CONCAT('%', LOWER(:keyword), '%') OR :keyword = '#'
                )
                AND (-1 = :status OR i.status = :status)
            GROUP BY
                trans.id,
                trans.ref_id,
                trans.ref_code,
                trans.ref_header_code,
                trans.item_id,
                trans.inv_header_id,
                i.name,
                i.code,
                i.pricing_method,
                i.unit,
                trans.site_id,
                trans.warehouse_id,
                trans.location_id,
                trans.location_code,
                trans.lot_id,
                lm.id,
                lm.code,
                lm.quantity,
                lm.available,
                lm.unit_cost,
                trans.coa_id,
                trans.sob_id,
                trans.debit,
                trans.credit,
                trans.quantity,
                trans.total_amount,
                trans.adjust_diff_amount,
                trans.unit_cost,
                trans.unit,
                trans.description,
                trans.create_by,
                trans.create_date,
                trans.modified_date,
                trans.update_by,
                iwh.available,
                ex_data.exchanges,
                ex_data.infoExchanges
            ORDER BY trans.create_date ASC
                     """,
            nativeQuery = true)
    Stream<ItemTransactionResponse> findByCompanyIdAndInvHeader(
            @Param("cid") Long cid,
            @Param("invHeaderId") Long invHeaderId,
            @Param("keyword") String keyword,
            @Param("status") Integer status
    );

    @Query("SELECT i FROM InvTransaction i" +
            "    WHERE i.companyId = :companyId " +
            "       AND i.itemId = :itemId " +
            "       AND (i.itemCode  LIKE CONCAT('%', :keyword, '%') OR :keyword = '#') " +
            "       AND (-1 = :status OR i.status = :status) " +
            "    ORDER BY i.createDate DESC ")
    Page<InvTransaction> findByCompanyIdAndItemId(
            @Param("companyId") Long companyId,
            @Param("itemId") Long itemId,
            @Param("keyword") String keyword,
            @Param("status") Integer status,
            Pageable pageable
    );

    @Query("""
            SELECT NEW com.xdp.scm_inv.sdk.dto.InvTransactionDTO(
                trans.id, trans.code, header.type, trans.refId, trans.refCode, trans.refHeaderCode,
                trans.invHeaderId, trans.lotId, trans.itemId, trans.itemCode, it.unit, it.shelfLife,
                it.pricingMethod, header.transCode, header.transType, header.transaction, header.transDate, 
                trans.siteId, trans.warehouseId, trans.credit, trans.debit, trans.coaId,trans.sobId,
                trans.locationId, trans.locationCode, trans.quantity,
                trans.unit, it.standardCost, trans.unitCost, trans.totalAmount,
                trans.state, trans.description, header.status,
                trans.companyId, trans.createDate, trans.createBy, trans.modifiedDate,
                trans.updateBy, trans.version, trans.status
            )
            FROM InvTransaction trans
                INNER JOIN Item it ON it.id = trans.itemId
                INNER JOIN InvHeader header ON header.id = trans.invHeaderId
            WHERE trans.companyId = :cid
              AND it.status = 1
              AND (
                    trans.invHeaderId = :invHeaderId
                    OR trans.status = 1
                  )
              AND (trans.warehouseId IN :warehouseIds)
              AND (trans.siteId IN :siteIds)
              AND (trans.itemId IN :itemIds)
            ORDER BY trans.createDate DESC
            """)
    List<InvTransactionDTO> getInvTransactionDTOsBy(
            @Param("cid") Long cid,
            @Param("invHeaderId") Long invHeaderId,
            @Param("warehouseIds") Set<Long> warehouseIds,
            @Param("siteIds") Set<Long> siteIds,
            @Param("itemIds") Set<Long> itemIds
    );

    @Query("""
                SELECT NEW com.xdp.scm_inv.sdk.dto.InvTransactionDTO(
                    trans.id, trans.code, header.type, trans.refId, trans.refCode, trans.refHeaderCode,
                    trans.invHeaderId, trans.lotId, trans.itemId, trans.itemCode, it.unit, it.shelfLife,
                    it.pricingMethod, header.transCode, header.transType, header.transaction, header.transDate, 
                    trans.siteId, trans.warehouseId, trans.credit, trans.debit, trans.coaId,trans.sobId,
                    trans.locationId, trans.locationCode, trans.quantity,
                    trans.unit, it.standardCost, trans.unitCost, trans.totalAmount,
                    trans.state, trans.description, header.status,
                    trans.companyId, trans.createDate, trans.createBy, trans.modifiedDate,
                    trans.updateBy, trans.version, trans.status
                )
                FROM InvTransaction trans
                    INNER JOIN Item it ON it.id = trans.itemId
                    INNER JOIN InvHeader header ON header.id = trans.invHeaderId
                WHERE it.companyId = :companyId
                  AND (trans.refCode IN :refCodes)
                  AND (header.id <> :ignoreHeaderId)
                  AND (it.status NOT IN (0, 3, 4))
            """)
    List<InvTransactionDTO> getInvTransactionDTOsBy(
            @Param("companyId") Long companyId,
            @Param("refCodes") Set<String> refCodes,
            @Param("ignoreHeaderId") Long ignoreHeaderId
    );

    @Query("""
            SELECT NEW com.xdp.scm_inv.sdk.dto.InvTransactionDTO(
                trans.id, trans.code, header.type, trans.refId, trans.refCode, trans.refHeaderCode,
                trans.invHeaderId, trans.lotId, trans.itemId, trans.itemCode, it.unit, it.shelfLife,
                it.pricingMethod, header.transCode, header.transType, header.transaction, header.transDate, 
                trans.siteId, trans.warehouseId, trans.credit, trans.debit, trans.coaId,trans.sobId,
                trans.locationId, trans.locationCode, trans.quantity,
                trans.unit, it.standardCost, trans.unitCost, trans.totalAmount,
                trans.state, trans.description, header.status,
                trans.companyId, trans.createDate, trans.createBy, trans.modifiedDate,
                trans.updateBy, trans.version, trans.status
            )
            FROM InvTransaction trans
                INNER JOIN Item it ON it.id = trans.itemId
                INNER JOIN InvHeader header ON header.id = trans.invHeaderId
            WHERE trans.companyId = :cid
              AND trans.invHeaderId = :invHeaderId
              AND (-1 IN (:ignoreIds) OR trans.id NOT IN (:ignoreIds))
            ORDER BY trans.createDate DESC
            """)
    Stream<InvTransactionDTO> getInvTransactionDTOsBy(
            @Param("cid") Long cid,
            @Param("invHeaderId") Long invHeaderId,
            @Param("ignoreIds") Set<Long> ignoreIds
    );

    @Query("""
            SELECT NEW com.xdp.scm_inv.sdk.dto.InvTransactionDTO(
                trans.id, trans.code, header.type, trans.refId, trans.refCode, trans.refHeaderCode,
                trans.invHeaderId, trans.lotId, trans.itemId, trans.itemCode, it.unit, it.shelfLife,
                it.pricingMethod, header.transCode, header.transType, header.transaction, header.transDate, 
                trans.siteId, trans.warehouseId, trans.credit, trans.debit, trans.coaId,trans.sobId,
                trans.locationId, trans.locationCode, trans.quantity,
                trans.unit, it.standardCost, trans.unitCost, trans.totalAmount,
                trans.state, trans.description, header.status,
                trans.companyId, trans.createDate, trans.createBy, trans.modifiedDate,
                trans.updateBy, trans.version, trans.status
            )
            FROM InvTransaction trans
                INNER JOIN Item it ON it.id = trans.itemId
                INNER JOIN InvHeader header ON header.id = trans.invHeaderId
            WHERE trans.companyId = :cid
              AND trans.id IN :ids
              AND (-1 IN (:ignoreIds) OR trans.id NOT IN (:ignoreIds))
            ORDER BY trans.createDate DESC
            """)
    Stream<InvTransactionDTO> getInvTransactionDTOsBy(
            @Param("cid") Long cid,
            @Param("ids") Set<Long> ids,
            @Param("ignoreIds") Set<Long> ignoreIds
    );

    @Query("""
            SELECT NEW com.xdp.scm_inv.sdk.dto.InvTransactionDTO(
                trans.id, trans.code, header.type, trans.refId, trans.refCode, trans.refHeaderCode,
                trans.invHeaderId, trans.lotId, trans.itemId, trans.itemCode, it.unit, it.shelfLife,
                it.pricingMethod, header.transCode, header.transType, header.transaction, header.transDate, 
                trans.siteId, trans.warehouseId, trans.credit, trans.debit, trans.coaId,trans.sobId,
                trans.locationId, trans.locationCode, trans.quantity,
                trans.unit, it.standardCost, trans.unitCost, trans.totalAmount,
                trans.state, trans.description, header.status,
                trans.companyId, trans.createDate, trans.createBy, trans.modifiedDate,
                trans.updateBy, trans.version, trans.status
            )
            FROM InvTransaction trans
                INNER JOIN Item it ON it.id = trans.itemId
                INNER JOIN InvHeader header ON header.id = trans.invHeaderId
            WHERE trans.companyId = :cid
              AND it.status = 1
              AND trans.invHeaderId = :invHeaderId
            ORDER BY trans.createDate DESC
            """)
    Stream<InvTransactionDTO> getInvTransactionDTOsBy(
            @Param("cid") Long cid,
            @Param("invHeaderId") Long invHeaderId
    );

    @Query("""
            SELECT NEW com.xdp.scm_inv.sdk.dto.InvTransactionDTO(
                trans.id, trans.code, header.type, trans.refId, trans.refCode, trans.refHeaderCode,
                trans.invHeaderId, trans.lotId, trans.itemId, trans.itemCode, it.unit, it.shelfLife,
                it.pricingMethod, header.transCode, header.transType, header.transaction, header.transDate, 
                trans.siteId, trans.warehouseId, trans.credit, trans.debit, trans.coaId,trans.sobId,
                trans.locationId, trans.locationCode, trans.quantity,
                trans.unit, it.standardCost, trans.unitCost, trans.totalAmount,
                trans.state, trans.description, header.status,
                trans.companyId, trans.createDate, trans.createBy, trans.modifiedDate,
                trans.updateBy, trans.version, trans.status
            )
            FROM InvTransaction trans
                INNER JOIN Item it ON it.id = trans.itemId
                INNER JOIN InvHeader header ON header.id = trans.invHeaderId
            WHERE trans.companyId = :cid
              AND it.status = 1
              AND trans.invHeaderId = :invHeaderId
              AND (it.stock IS NOT NULL AND it.stock = :stock)
            ORDER BY trans.createDate DESC
            """)
    Stream<InvTransactionDTO> getInvTransactionDTOsBy(
            @Param("cid") Long cid,
            @Param("invHeaderId") Long invHeaderId,
            @Param("stock") Boolean stock
    );

    @Query("""
            SELECT NEW com.xdp.scm_inv.sdk.dto.InvTransactionDTO(
                trans.id, trans.code, header.type, trans.refId, trans.refCode, trans.refHeaderCode,
                trans.invHeaderId, trans.lotId, trans.itemId, trans.itemCode, it.unit, it.shelfLife,
                it.pricingMethod, header.transCode, header.transType, header.transaction, header.transDate, 
                trans.siteId, trans.warehouseId, trans.credit, trans.debit, trans.coaId,trans.sobId,
                trans.locationId, trans.locationCode, trans.quantity,
                trans.unit, it.standardCost, trans.unitCost, trans.totalAmount,
                trans.state, trans.description, header.status,
                trans.companyId, trans.createDate, trans.createBy, trans.modifiedDate,
                trans.updateBy, trans.version, trans.status
            )
            FROM InvTransaction trans
                JOIN InvHeader header ON header.id = trans.invHeaderId
                INNER JOIN Item it ON it.id = trans.itemId
            WHERE trans.companyId = :cid
              AND (trans.id IN :ids)
            ORDER BY trans.createDate DESC
            """)
    Stream<InvTransactionDTO> getInvTransactionDTOsBy(
            @Param("cid") Long cid,
            @Param("ids") Set<Long> ids
    );

    @Query("""
            SELECT it
            FROM InvTransaction it
            WHERE it.companyId = :companyId
              AND (it.invHeaderId = :invHeaderId)
              AND (-1 IN :ignoreIds OR it.id NOT IN :ignoreIds)
            """)
    Stream<InvTransaction> getInvTransactionBy(
            @Param("companyId") Long companyId,
            @Param("invHeaderId") Long invHeaderId,
            @Param("ignoreIds") Set<Long> ignoreIds
    );

    void deleteByCompanyIdAndIdIn(Long cid, Set<Long> ids);

    /**
     * Find transactions by warehouse for statistics
     */
    @Query("SELECT t FROM InvTransaction t " +
            "WHERE t.companyId = :companyId " +
            "AND (t.warehouseId = :warehouseId) " +
            "AND (:fromDate IS NULL OR t.createDate >= :fromDate) " +
            "AND (:toDate IS NULL OR t.createDate <= :toDate) " +
            "ORDER BY t.createDate DESC")
    List<InvTransaction> findByCompanyIdAndFromWarehouse(
            @Param("companyId") Long companyId,
            @Param("warehouseId") Long warehouseId,
            @Param("fromDate") Date fromDate,
            @Param("toDate") Date toDate);

    /**
     * Find transactions by warehouse and site for statistics
     */
    @Query("SELECT t FROM InvTransaction t " +
            "WHERE t.companyId = :companyId " +
            "AND t.siteId = :siteId " +
            "AND t.warehouseId = :warehouseId " +
            "AND ((cast(:fromDate as timestamp) is null)   OR t.createDate >= :fromDate) " +
            "AND ((cast(:toDate as timestamp) is null )  OR t.createDate <= :toDate) " +
            "ORDER BY t.createDate DESC")
    List<InvTransaction> findByCompanyIdAndSiteAndWarehouse(
            @Param("companyId") Long companyId,
            @Param("siteId") Long siteId,
            @Param("warehouseId") Long warehouseId,
            @Param("fromDate") Date fromDate,
            @Param("toDate") Date toDate
    );

    /**
     * Get aggregated statistics by warehouse
     */
    @Query("SELECT " +
            "t.warehouseId as warehouseId, " +
            "t.siteId as siteId, " +
            "t.itemId as itemId, " +
            "SUM(CASE WHEN t.quantity > 0 THEN t.quantity ELSE 0 END) as totalInQuantity, " +
            "SUM(CASE WHEN t.quantity < 0 THEN ABS(t.quantity) ELSE 0 END) as totalOutQuantity, " +
            "SUM(CASE WHEN t.quantity > 0 THEN t.totalAmount ELSE 0 END) as totalInAmount, " +
            "SUM(CASE WHEN t.quantity < 0 THEN t.totalAmount ELSE 0 END) as totalOutAmount, " +
            "COUNT(t.id) as transactionCount " +
            "FROM InvTransaction t " +
            "WHERE t.companyId = :companyId " +
            "AND t.warehouseId = :warehouseId " +
            "AND (:fromDate IS NULL OR t.createDate >= :fromDate) " +
            "AND (:toDate IS NULL OR t.createDate <= :toDate) " +
            "GROUP BY t.warehouseId, t.siteId, t.itemId")
    List<Object[]> getWarehouseStatistics(
            @Param("companyId") Long companyId,
            @Param("warehouseId") Long warehouseId,
            @Param("fromDate") Date fromDate,
            @Param("toDate") Date toDate);

    /**
     * Get warehouse transaction statistics with InvHeader information
     * Returns only necessary data for statistics calculation
     */
    @Query("""
                SELECT NEW com.xdp.inv.dto.response.WarehouseTransactionStatsDTO(
                    t.id, t.code, t.refId, t.refCode, t.invHeaderId, t.itemId, t.itemCode, t.siteId, t.warehouseId,
                    t.locationId, t.locationCode, t.quantity, t.unit, t.unitCost, t.totalAmount, t.state, h.period, h.transaction,
                    h.transCode, h.type, h.transDate,
                    t.createDate, t.status, t.companyId, t.createBy, t.updateBy
                )
                FROM InvTransaction t
                INNER JOIN InvHeader h ON h.id = t.invHeaderId
                WHERE t.companyId = :companyId
                  AND (t.siteId = :siteId)
                  AND (t.warehouseId = :warehouseId)
                  AND ((CAST(:fromDate AS timestamp) IS NULL) OR t.createDate >= :fromDate)
                  AND ((CAST(:toDate AS timestamp) IS NULL) OR t.createDate <= :toDate)
                ORDER BY t.createDate DESC
            """)
    List<WarehouseTransactionStatsDTO> getWarehouseTransactionStats(
            @Param("companyId") Long companyId,
            @Param("siteId") Long siteId,
            @Param("warehouseId") Long warehouseId,
            @Param("fromDate") Date fromDate,
            @Param("toDate") Date toDate
    );

    /**
     * Get warehouse transaction statistics by period
     */
    @Query("""
                SELECT NEW com.xdp.inv.dto.response.WarehouseTransactionStatsDTO(
                    t.id, t.code, t.refId, t.refCode, t.invHeaderId, t.itemId, t.itemCode, t.siteId, t.warehouseId,
                    t.locationId, t.locationCode, t.quantity, t.unit, t.unitCost, t.totalAmount, t.state, h.period, h.transaction,
                    h.transCode, h.type, h.transDate,
                    t.createDate, t.status, t.companyId, t.createBy, t.updateBy
                )
                FROM InvTransaction t
                INNER JOIN InvHeader h ON h.id = t.invHeaderId
                WHERE t.companyId = :companyId
                  AND (t.siteId = :siteId)
                  AND (t.warehouseId = :warehouseId)
                  AND (h.period = :period)
                ORDER BY t.createDate DESC
            """)
    Stream<WarehouseTransactionStatsDTO> getWarehouseTransactionStatsByPeriod(
            @Param("companyId") Long companyId,
            @Param("siteId") Long siteId,
            @Param("warehouseId") Long warehouseId,
            @Param("period") String period
    );

    /**
     * Get aggregated warehouse statistics by period with InvHeader data
     */
    @Query("SELECT " +
            "h.period as period, " +
            "t.warehouseId as warehouseId, " +
            "t.siteId as siteId, " +
            "t.itemId as itemId, " +
            "h.transaction as transactionType, " +
            "h.transCode as transCode, " +
            "h.type as type, " +
            "SUM(CASE WHEN t.quantity > 0 THEN t.quantity ELSE 0 END) as totalInQuantity, " +
            "SUM(CASE WHEN t.quantity < 0 THEN ABS(t.quantity) ELSE 0 END) as totalOutQuantity, " +
            "SUM(CASE WHEN t.quantity > 0 THEN t.totalAmount ELSE 0 END) as totalInAmount, " +
            "SUM(CASE WHEN t.quantity < 0 THEN t.totalAmount ELSE 0 END) as totalOutAmount, " +
            "COUNT(t.id) as transactionCount " +
            "FROM InvTransaction t " +
            "INNER JOIN InvHeader h ON h.id = t.invHeaderId " +
            "WHERE t.companyId = :companyId " +
            "AND t.siteId = :siteId " +
            "AND t.warehouseId = :warehouseId " +
            "AND h.period = :period " +
            "GROUP BY h.period, t.warehouseId, t.siteId, t.itemId, h.transaction, h.transCode, h.type")
    List<Object[]> getAggregatedWarehouseStatsByPeriod(
            @Param("companyId") Long companyId,
            @Param("siteId") Long siteId,
            @Param("warehouseId") Long warehouseId,
            @Param("period") String period);

    @Query("""
            SELECT COALESCE(SUM(t.totalAmount), 0)
            FROM InvTransaction t
            WHERE t.companyId = :cid
              AND t.invHeaderId = :invHeaderId
              AND (-1 = :ignoreId OR t.id <> :ignoreId)
            """)
    Double sumTotalAmount(@Param("cid") Long companyId,
                          @Param("invHeaderId") Long invHeaderId,
                          @Param("ignoreId") Long ignoreId);

    @Query("""
                SELECT it.refCode, COALESCE(SUM(it.quantity), 0)
                FROM InvTransaction it
                JOIN InvHeader ih ON ih.id = it.invHeaderId
                WHERE it.companyId = :companyId
                  AND (it.refCode IN :refCodes)
                  AND (ih.id <> :ignoreHeaderId)
                  AND (it.status NOT IN (0, 3, 4))
                GROUP BY it.refCode
            """)
    List<Object[]> sumQuantityByRefCodes(
            @Param("companyId") Long companyId,
            @Param("refCodes") Set<String> refCodes,
            @Param("ignoreHeaderId") Long ignoreHeaderId
    );

}
