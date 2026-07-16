package com.xdp.inv.repository;

import com.xdp.inv.dto.PeriodicCostTransaction;
import com.xdp.inv.dto.response.ItemTransactionResponse;
import com.xdp.inv.model.InvTransaction;
import com.xdp.lib.repo.BaseRepo;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.dto.response.QuantitySummaryResponse;
import com.xdp.scm_inv.sdk.dto.response.RefUsageProjection;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;

@Repository
public interface InvTransactionRepo extends BaseRepo<InvTransaction, Long> {

    Optional<InvTransaction> findByCompanyIdAndId(Long cid, Long id);

    List<InvTransaction> findByCompanyIdAndRefCodeIn(Long companyId, Set<String> refCodes);

    @Query("SELECT trans FROM InvTransaction trans JOIN Item item ON item.id = trans.itemId WHERE trans.companyId = :cid AND item.code = :itemCode")
    List<InvTransaction> findByCompanyIdAndItemCode(@Param("cid") Long cid, @Param("itemCode") String itemCode);

    List<InvTransaction> findByCompanyIdAndState(Long cid, String state);

    List<InvTransaction> findByCompanyIdAndInvHeaderIdIn(Long cid, Set<Long> invHeaderIds);

    Stream<InvTransaction> findByCompanyIdAndInvHeaderId(Long cid, Long invHeaderId);

    @Query("SELECT trans FROM InvTransaction trans JOIN Item item ON item.id = trans.itemId" +
            "    WHERE trans.companyId = :companyId " +
            "       AND (item.code LIKE CONCAT('%', :keyword, '%') OR :keyword = '#') " +
            "       AND (-1 = :status OR trans.status = :status) " +
            "    ORDER BY trans.createDate DESC ")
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
                    trans.invHeaderId AS invHeaderId,
                    i.name AS itemName,
                    i.code AS itemCode,
                    i.pricingMethod AS itemPricingMethod,
                    site.code AS siteCode,
                    warehouse.code AS warehouseCode,
                    location.code AS locationCode,
                    trans.locationPath AS locationPath,
                    trans.locationType AS locationType,
                    trans.quantity AS quantity,
                    trans.totalAmount AS totalAmount,
                    trans.unitCost AS unitCost,
                    trans.unit AS unit,
                    trans.itemPackagingId AS itemPackagingId,
                    trans.packagingCode AS packagingCode,
                    trans.packagingBarcode AS packagingBarcode,
                    trans.packagingSelectionSource AS packagingSelectionSource,
                    trans.description AS description
                FROM InvTransaction trans
                    INNER JOIN Item i ON i.id = trans.itemId
                    INNER JOIN Site site ON site.id = trans.siteId
                    INNER JOIN Warehouse warehouse ON warehouse.id = trans.warehouseId
                    LEFT JOIN WarehouseLocation location ON location.id = trans.locationId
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
                    trans.invHeaderId AS invHeaderId,
                    i.name AS itemName,
                    i.code AS itemCode,
                    i.pricingMethod AS itemPricingMethod,
                    site.code AS siteCode,
                    warehouse.code AS warehouseCode,
                    location.code AS locationCode,
                    trans.locationPath AS locationPath,
                    trans.quantity AS quantity,
                    trans.totalAmount AS totalAmount,
                    trans.unitCost AS unitCost,
                    trans.unit AS unit,
                    trans.itemPackagingId AS itemPackagingId,
                    trans.packagingCode AS packagingCode,
                    trans.packagingBarcode AS packagingBarcode,
                    trans.packagingSelectionSource AS packagingSelectionSource,
                    trans.coaId AS coaId,
                    trans.sobId AS sobId,
                    trans.debit AS debit,
                    trans.credit AS credit,
                    trans.description AS description
                FROM InvTransaction trans
                INNER JOIN Item i ON i.id = trans.itemId
                INNER JOIN Site site ON site.id = trans.siteId
                INNER JOIN Warehouse warehouse ON warehouse.id = trans.warehouseId
                LEFT JOIN WarehouseLocation location ON location.id = trans.locationId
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
                trans.inv_header_id AS invHeaderId,
                i.name AS itemName,
                i.code AS itemCode,
                i.unit AS baseUnit,
                i.pricing_method AS itemPricingMethod,
                site.code AS siteCode,
                warehouse.code AS warehouseCode,
                location.code AS locationCode,
                trans.location_path AS locationPath,
                trans.location_type AS locationType,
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
                trans.item_packaging_id AS itemPackagingId,
                trans.packaging_code AS packagingCode,
                trans.packaging_barcode AS packagingBarcode,
                trans.packaging_selection_source AS packagingSelectionSource,
                trans.description AS description,
                trans.create_by AS createBy,
                trans.create_date AS createDate,
                trans.modified_date AS modifiedDate,
                trans.update_by AS updateBy,
                COALESCE(iwh.available, 0) AS available,
                ex_data.exchanges AS exchanges,
                ex_data.infoExchanges AS infoExchanges,
                jsonb_build_object(
                    'id', lm.id,
                    'quantity', lm.quantity,
                    'available', COALESCE(lm.available, 0),
                    'unitCost', lm.unit_cost,
                )::text AS lotInfo
            FROM {h-schema}inv_transaction trans
            INNER JOIN {h-schema}item i
                ON i.id = trans.item_id
            INNER JOIN {h-schema}site site ON site.id = trans.site_id
            INNER JOIN {h-schema}warehouse warehouse ON warehouse.id = trans.warehouse_id
            LEFT JOIN {h-schema}warehouse_location location ON location.id = trans.location_id
            LEFT JOIN {h-schema}item_warehouse iwh
                ON iwh.item_id = trans.item_id
               AND iwh.warehouse_id = trans.warehouse_id
               AND iwh.location_id IS NOT DISTINCT FROM trans.location_id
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
                                       'rate', COALESCE(e3.rate, 1),
                                       'available',
                                           CASE
                                               WHEN ex_unit = i.unit
                                                   THEN COALESCE(iwh.available, 0)
                                               ELSE (COALESCE(iwh.available, 0)
                                                     / NULLIF(COALESCE(e3.rate, 1), 0)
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
                trans.inv_header_id,
                i.name,
                i.code,
                i.pricing_method,
                i.unit,
                site.code,
                warehouse.code,
                location.code,
                trans.location_path,
                trans.location_type,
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
                trans.inv_header_id AS invHeaderId,
                i.name AS itemName,
                i.code AS itemCode,
                i.unit AS baseUnit,
                i.pricing_method AS itemPricingMethod,
                site.code AS siteCode,
                warehouse.code AS warehouseCode,
                location.code AS locationCode,
                trans.location_path AS locationPath,
                trans.location_type AS locationType,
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
                trans.item_packaging_id AS itemPackagingId,
                trans.packaging_code AS packagingCode,
                trans.packaging_barcode AS packagingBarcode,
                trans.packaging_selection_source AS packagingSelectionSource,
                trans.description AS description,
                trans.create_by AS createBy,
                trans.create_date AS createDate,
                trans.modified_date AS modifiedDate,
                trans.update_by AS updateBy,
                COALESCE(iwh.available, 0) AS available,
                ex_data.exchanges AS exchanges,
                ex_data.infoExchanges AS infoExchanges,
                jsonb_build_object(
                    'id', lm.id,
                    'code', lm.code,
                    'quantity', lm.quantity,
                    'available', COALESCE(lm.available, 0),
                    'unitCost', lm.unit_cost
                )::text AS lotInfo
            FROM {h-schema}inv_transaction trans
            INNER JOIN {h-schema}item i
                ON i.id = trans.item_id
            INNER JOIN {h-schema}site site ON site.id = trans.site_id
            INNER JOIN {h-schema}warehouse warehouse ON warehouse.id = trans.warehouse_id
            LEFT JOIN {h-schema}warehouse_location location ON location.id = trans.location_id
            LEFT JOIN {h-schema}item_warehouse iwh
                ON iwh.item_id = trans.item_id
               AND iwh.warehouse_id = trans.warehouse_id
               AND iwh.location_id IS NOT DISTINCT FROM trans.location_id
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
                                       'rate', COALESCE(e3.rate, 1),
                                       'available',
                                           CASE
                                               WHEN ex_unit = i.unit
                                                   THEN COALESCE(iwh.available, 0)
                                               ELSE (COALESCE(iwh.available, 0)
                                                     / NULLIF(COALESCE(e3.rate, 1), 0)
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
                trans.inv_header_id,
                i.name,
                i.code,
                i.pricing_method,
                i.unit,
                site.code,
                warehouse.code,
                location.code,
                trans.location_path,
                trans.location_type,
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

    @Query(value = """
            SELECT
                it.ref_header_code                 AS refHeaderCode,
                it.ref_code                        AS refCode,
                COALESCE(SUM(it.quantity), 0)      AS quantity,
                it.unit                            AS unit,
                lt.unit                            AS baseUnit,
                COALESCE(SUM(lt.quantity), 0)      AS baseQuantity
            FROM {h-schema}inv_transaction it
            INNER JOIN {h-schema}inv_header ih
                    ON ih.id = it.inv_header_id
            LEFT JOIN {h-schema}lot_transaction lt
                   ON lt.inv_transaction_id = it.id
            WHERE it.company_id = :cid
              AND ih.status = :status
              AND ih.transaction = :transaction
              AND it.ref_code IN (:refCodes)
            GROUP BY
                it.ref_header_code,
                it.ref_code,
                it.unit,
                lt.unit
            """, nativeQuery = true)
    Stream<QuantitySummaryResponse> getQuantitySummaryBy(
            @Param("cid") Long cid,
            @Param("status") Integer status,
            @Param("transaction") String transaction,
            @Param("refCodes") Set<String> refCodes
    );

    @Query("SELECT trans FROM InvTransaction trans JOIN Item item ON item.id = trans.itemId" +
            "    WHERE trans.companyId = :companyId " +
            "       AND item.code = :itemCode " +
            "       AND (item.code LIKE CONCAT('%', :keyword, '%') OR :keyword = '#') " +
            "       AND (-1 = :status OR trans.status = :status) " +
            "    ORDER BY trans.createDate DESC ")
    Page<InvTransaction> findByCompanyIdAndItemCode(
            @Param("companyId") Long companyId,
            @Param("itemCode") String itemCode,
            @Param("keyword") String keyword,
            @Param("status") Integer status,
            Pageable pageable
    );

    @Query("""
            SELECT NEW com.xdp.scm_inv.sdk.dto.InvTransactionDTO(
                trans.id, trans.code, header.type, trans.refId, trans.refCode, trans.refHeaderCode,
                trans.invHeaderId, it.code, it.unit, it.shelfLife,
                it.pricingMethod, header.transCode, header.transType, header.transaction, header.transDate,
                site.code, warehouse.code, trans.credit, trans.debit, trans.coaId,trans.sobId,
                location.code, trans.locationPath, trans.locationType, trans.quantity,
                trans.unit, trans.itemPackagingId, trans.packagingCode, trans.packagingBarcode,
                trans.packagingSelectionSource, it.standardCost, trans.unitCost, trans.totalAmount,
                trans.state, trans.description, header.status,
                trans.companyId, trans.createDate, trans.createBy, trans.modifiedDate,
                trans.updateBy, trans.version, trans.status
            )
            FROM InvTransaction trans
                INNER JOIN Item it ON it.id = trans.itemId
                INNER JOIN InvHeader header ON header.id = trans.invHeaderId
                INNER JOIN Site site ON site.id = trans.siteId
                INNER JOIN Warehouse warehouse ON warehouse.id = trans.warehouseId
                LEFT JOIN WarehouseLocation location ON location.id = trans.locationId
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
                trans.invHeaderId, it.code, it.unit, it.shelfLife,
                it.pricingMethod, header.transCode, header.transType, header.transaction, header.transDate,
                site.code, warehouse.code, trans.credit, trans.debit, trans.coaId,trans.sobId,
                location.code, trans.locationPath, trans.locationType, trans.quantity,
                trans.unit, trans.itemPackagingId, trans.packagingCode, trans.packagingBarcode,
                trans.packagingSelectionSource, it.standardCost, trans.unitCost, trans.totalAmount,
                trans.state, trans.description, header.status,
                trans.companyId, trans.createDate, trans.createBy, trans.modifiedDate,
                trans.updateBy, trans.version, trans.status
            )
            FROM InvTransaction trans
            LEFT JOIN Item it ON it.id = trans.itemId
            INNER JOIN InvHeader header ON header.id = trans.invHeaderId
            INNER JOIN Site site ON site.id = trans.siteId
            INNER JOIN Warehouse warehouse ON warehouse.id = trans.warehouseId
            LEFT JOIN WarehouseLocation location ON location.id = trans.locationId
            WHERE trans.companyId = :cid
              AND (trans.invHeaderId IN :invHeaderIds)
            ORDER BY trans.createDate DESC
            """)
    Stream<InvTransactionDTO> findByHeaderIds(
            @Param("cid") Long cid,
            @Param("invHeaderIds") Set<Long> invHeaderIds
    );

    @Query("""
            SELECT NEW com.xdp.scm_inv.sdk.dto.InvTransactionDTO(
                trans.id, trans.code, header.type, trans.refId, trans.refCode, trans.refHeaderCode,
                trans.invHeaderId, it.code, it.unit, it.shelfLife,
                it.pricingMethod, header.transCode, header.transType, header.transaction, header.transDate,
                site.code, warehouse.code, trans.credit, trans.debit, trans.coaId,trans.sobId,
                location.code, trans.locationPath, trans.locationType, trans.quantity,
                trans.unit, trans.itemPackagingId, trans.packagingCode, trans.packagingBarcode,
                trans.packagingSelectionSource, it.standardCost, trans.unitCost, trans.totalAmount,
                trans.state, trans.description, header.status,
                trans.companyId, trans.createDate, trans.createBy, trans.modifiedDate,
                trans.updateBy, trans.version, trans.status
            )
            FROM InvTransaction trans
                INNER JOIN Item it ON it.id = trans.itemId
                INNER JOIN InvHeader header ON header.id = trans.invHeaderId
                INNER JOIN Site site ON site.id = trans.siteId
                INNER JOIN Warehouse warehouse ON warehouse.id = trans.warehouseId
                LEFT JOIN WarehouseLocation location ON location.id = trans.locationId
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
                trans.invHeaderId, it.code, it.unit, it.shelfLife,
                it.pricingMethod, header.transCode, header.transType, header.transaction, header.transDate,
                site.code, warehouse.code, trans.credit, trans.debit, trans.coaId,trans.sobId,
                location.code, trans.locationPath, trans.locationType, trans.quantity,
                trans.unit, trans.itemPackagingId, trans.packagingCode, trans.packagingBarcode,
                trans.packagingSelectionSource, it.standardCost, trans.unitCost, trans.totalAmount,
                trans.state, trans.description, header.status,
                trans.companyId, trans.createDate, trans.createBy, trans.modifiedDate,
                trans.updateBy, trans.version, trans.status
            )
            FROM InvTransaction trans
                INNER JOIN Item it ON it.id = trans.itemId
                INNER JOIN InvHeader header ON header.id = trans.invHeaderId
                INNER JOIN Site site ON site.id = trans.siteId
                INNER JOIN Warehouse warehouse ON warehouse.id = trans.warehouseId
                LEFT JOIN WarehouseLocation location ON location.id = trans.locationId
            WHERE trans.companyId = :cid
              AND (trans.refCode IN :refCodes)
              AND header.status = :status
            ORDER BY trans.createDate DESC
            """)
    Stream<InvTransactionDTO> getListByRefCode(
            @Param("cid") Long cid,
            @Param("refCodes") Set<String> refCodes,
            @Param("status") Integer status
    );

    @Query(value = """
                SELECT
                    item.code               AS sourceItemCode,
                    it.ref_header_code      AS sourceCode,
                    it.ref_id               AS sourceTransId,
                    'GR'                    AS sourceType,
                    it.ref_header_code      AS targetCode,
                    it.id                   AS targetTransId,
                    'INV-GR'                AS targetType,
                    item.id                 AS targetItemId,
                    item.code               AS targetItemCode,
                    it.unit                 AS unit,
                    it.quantity             AS quantity
                FROM {h-schema}inv_header ih
                INNER JOIN {h-schema}inv_transaction it
                    ON it.inv_header_id = ih.id
                INNER JOIN {h-schema}item item
                    ON item.id = it.item_id
                WHERE ih.company_id = :cid
                  AND (ih.code IN :codes)
                  AND (ih.application = 'scm-po-service')
                  AND EXISTS (
                        SELECT 1
                        FROM {h-schema}inv_header ihc
                        WHERE ihc.ref_code = ih.code
                  )
            """, nativeQuery = true)
    Stream<RefUsageProjection> getInfoCancelDocumentByRefUsageGRPO(
            Long cid,
            Set<String> codes
    );

    @Query("""
                SELECT new com.xdp.inv.dto.PeriodicCostTransaction(
                    trans.id,
                    warehouse.code,
                    lot.code,
                    trans.description,
                    it.code,
                    site.code,
                    trans.unit,
                    trans.quantity,
                    trans.totalAmount,
                    header.transDate,
                    header.transaction
                )
                FROM InvTransaction trans
                JOIN InvHeader header ON header.id = trans.invHeaderId
                JOIN Item it ON it.id = trans.itemId
                JOIN Site site ON site.id = trans.siteId
                JOIN Warehouse warehouse ON warehouse.id = trans.warehouseId
                LEFT JOIN LotMaster lot ON lot.id = trans.lotId
                JOIN Category c ON c.id = it.goodsTypeId
                WHERE header.companyId = :companyId
                  AND header.status = 1
                  AND header.transDate >= :fromDate
                  AND header.transDate <= :toDate
                  AND header.transaction = :type
                  AND c.itemType = 'item'
                  AND NOT EXISTS (
                      SELECT 1
                      FROM InvHeader cancelHeader
                      WHERE cancelHeader.companyId = header.companyId
                        AND cancelHeader.refType = 'DOCUMENT-CANCEL'
                        AND cancelHeader.refCode = header.code
                       )
                ORDER BY header.transDate ASC
            """)
    List<PeriodicCostTransaction> findAllByTypeAndDateRange(
            @Param("companyId") Long companyId,
            @Param("fromDate") Instant fromDate,
            @Param("toDate") Instant toDate,
            @Param("type") String type
    );

}
