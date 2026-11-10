package com.xdp.inv.repository;

import com.xdp.inv.dto.filter.InvHeaderFilter;
import com.xdp.inv.dto.report.response.InvHeaderResponse;
import com.xdp.inv.dto.projection.InvHeaderProjection;
import com.xdp.inv.dto.response.TaskCountResponse;
import com.xdp.inv.mobile.dto.response.InvHeaderMobileResponse;
import com.xdp.inv.model.InvHeader;
import com.xdp.lib.repo.BaseRepo;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.dto.SoldQuantityLineDTO;
import com.xdp.scm_inv.sdk.dto.GiProdIssueLineDTO;
import com.xdp.scm_inv.sdk.dto.GrProdReceiptLineDTO;
import com.xdp.scm_inv.sdk.dto.PrdProdReceiptLineDTO;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;

@Repository
public interface InvHeaderRepo extends BaseRepo<InvHeader, Long> {

    @Query(value = """
            SELECT it.site_id
            FROM {h-schema}inv_transaction it
            JOIN {h-schema}inv_header ih ON ih.id = it.inv_header_id AND ih.company_id = it.company_id
            WHERE ih.company_id = :companyId
              AND ih.transaction = 'GR'
              AND ('#' IN (:transactions) OR ih.transaction IN (:transactions))
              AND it.site_id IS NOT NULL
            UNION
            SELECT lt.site_id
            FROM {h-schema}lot_transaction lt
            JOIN {h-schema}inv_header ih ON ih.id = lt.inv_header_id AND ih.company_id = lt.company_id
            WHERE ih.company_id = :companyId
              AND ih.transaction IN ('GI', 'ADJ-IN', 'ADJ-OUT', 'TRANSFER')
              AND ('#' IN (:transactions) OR ih.transaction IN (:transactions))
              AND lt.site_id IS NOT NULL
            """, nativeQuery = true)
    Set<Long> findReadSiteIds(@Param("companyId") Long companyId, @Param("transactions") Set<String> transactions);

    @Query(value = """
    SELECT ih.id
    FROM InvHeader ih
    WHERE ih.companyId = :companyId
      AND ih.refCode IN :refCodes
    """)
    List<Long> findCancelHeaderIdsByRefCodes(@Param("companyId") Long companyId,
                                             @Param("refCodes") Set<String> refCodes);

    @Query("""
            SELECT ih FROM InvHeader ih
            WHERE ih.companyId = :companyId
                AND ih.transDate >= :fromDate
                AND ih.transDate <= :toDate
                AND ih.transaction IN :types
                AND ih.status = 1
                AND (
                    ih.refType IS NULL
                    OR ih.refType NOT IN ('DOCUMENT-CANCEL', 'DOCUMENT-REPOST')
                )
                AND ih.syncStatus IS NULL
                 AND NOT EXISTS (
                      SELECT 1
                      FROM InvHeader c
                      WHERE c.companyId = ih.companyId
                        AND c.refType IN ('DOCUMENT-CANCEL', 'DOCUMENT-REPOST')
                        AND c.refCode = ih.code
                       )
            """)
    List<InvHeader> findAllByTypeInAndPeriodAndCompanyId(@Param("companyId") Long companyId,
                                                         @Param("fromDate") Instant fromDate,
                                                         @Param("toDate") Instant toDate,
                                                         @Param("types") List<String> types);

    @Query("""
            SELECT ih FROM InvHeader ih
            WHERE ih.companyId = :companyId
                AND ih.transDate >= :fromDate
                AND ih.transDate <= :toDate
                AND ih.transaction IN :types
                AND ih.status = 1
                AND ih.syncStatus = 'FAILED'
            """)
    List<InvHeader> findAllByTypeInAndPeriodAndCompanyIdAndSyncStatus(@Param("companyId") Long companyId,
                                                         @Param("fromDate") Instant fromDate,
                                                         @Param("toDate") Instant toDate,
                                                         @Param("types") List<String> types);

    @Transactional
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            UPDATE InvHeader ih
            SET ih.syncStatus = :syncStatus
            WHERE ih.companyId = :companyId
            AND ih.id IN :ids
            """)
    void updateSyncStatusByIdIn(@Param("ids") List<Long> ids,
                                @Param("companyId") Long companyId, @Param("syncStatus") String syncStatus);

    Optional<InvHeader> findByCompanyIdAndId(Long cid, Long id);

    Optional<InvHeader> findByCompanyIdAndCode(Long cid, String code);

    Optional<InvHeader> findByCompanyIdAndApplicationAndCode(Long companyId, String application, String code);

    List<InvHeader> findAllByCompanyIdAndCodeIn(Long companyId, Set<String> codes);

    /**
    @Query("""
            SELECT header
            FROM InvHeader header
            WHERE header.companyId = :companyId
              AND header.transaction = :transactionType
              AND header.status = :approvedStatus
              AND NOT EXISTS (
                    SELECT cancelledHeader.id
                    FROM InvHeader cancelledHeader
                    WHERE cancelledHeader.companyId = :companyId
                      AND cancelledHeader.refType = 'DOCUMENT-CANCEL'
                      AND cancelledHeader.refCode = header.code
                      AND cancelledHeader.status NOT IN :excludedCancelStatuses
              )
              AND (
                    :keyword = '#'
                    OR LOWER(header.code) LIKE LOWER(CONCAT('%', :keyword, '%'))
                    OR LOWER(COALESCE(header.documentNo, '')) LIKE LOWER(CONCAT('%', :keyword, '%'))
                    OR LOWER(COALESCE(header.description, '')) LIKE LOWER(CONCAT('%', :keyword, '%'))
              )
              AND EXISTS (
                    SELECT transaction.id
                    FROM InvTransaction transaction
                    JOIN Item sourceItem ON sourceItem.id = transaction.itemId
                    WHERE transaction.companyId = :companyId
                      AND transaction.invHeaderId = header.id
                      AND sourceItem.stock = TRUE
                      AND COALESCE(transaction.quantity, 0) - COALESCE((
                            SELECT SUM(taskLine.quantity)
                            FROM WmsTaskLine taskLine
                            JOIN WmsTask task ON task.id = taskLine.taskId
                            WHERE task.companyId = :companyId
                              AND task.taskType = :taskType
                              AND task.status NOT IN :excludedTaskStatuses
                              AND taskLine.refId = transaction.id
                              AND taskLine.state <> :cancelledLineState
                      ), 0) > :epsilon
              )
            ORDER BY header.transDate DESC, header.createDate DESC
            """)
    Page<InvHeader> searchAvailablePutAwaySources(
            @Param("companyId") Long companyId,
            @Param("keyword") String keyword,
            @Param("transactionType") String transactionType,
            @Param("approvedStatus") Integer approvedStatus,
            @Param("taskType") String taskType,
            @Param("excludedTaskStatuses") Set<Integer> excludedTaskStatuses,
            @Param("excludedCancelStatuses") Set<Integer> excludedCancelStatuses,
            @Param("cancelledLineState") String cancelledLineState,
            @Param("epsilon") BigDecimal epsilon,
            Pageable pageable
    );
    */

    @Query("""
            SELECT DISTINCT transaction.itemId
            FROM InvHeader header
            JOIN InvTransaction transaction ON transaction.invHeaderId = header.id AND transaction.companyId = header.companyId
            WHERE header.companyId = :companyId
              AND header.transaction = :transactionType
              AND header.status = :approvedStatus
              AND NOT EXISTS (
                    SELECT cancelledHeader.id
                    FROM InvHeader cancelledHeader
                    WHERE cancelledHeader.companyId = :companyId
                      AND cancelledHeader.refType = 'DOCUMENT-CANCEL'
                      AND cancelledHeader.refCode = header.code
                      AND cancelledHeader.status NOT IN :excludedCancelStatuses
              )
              AND (
                    :keyword = '#'
                    OR LOWER(header.code) LIKE LOWER(CONCAT('%', :keyword, '%'))
                    OR LOWER(COALESCE(header.documentNo, '')) LIKE LOWER(CONCAT('%', :keyword, '%'))
                    OR LOWER(COALESCE(header.description, '')) LIKE LOWER(CONCAT('%', :keyword, '%'))
              )
            """)
    Set<Long> findPutAwaySourceItemIds(
            @Param("companyId") Long companyId,
            @Param("keyword") String keyword,
            @Param("transactionType") String transactionType,
            @Param("approvedStatus") Integer approvedStatus,
            @Param("excludedCancelStatuses") Set<Integer> excludedCancelStatuses
    );

    @Query("""
            SELECT header
            FROM InvHeader header
            WHERE header.companyId = :companyId
              AND header.transaction = :transactionType
              AND header.status = :approvedStatus
              AND NOT EXISTS (
                    SELECT cancelledHeader.id
                    FROM InvHeader cancelledHeader
                    WHERE cancelledHeader.companyId = :companyId
                      AND cancelledHeader.refType = 'DOCUMENT-CANCEL'
                      AND cancelledHeader.refCode = header.code
                      AND cancelledHeader.status NOT IN :excludedCancelStatuses
              )
              AND (
                    :keyword = '#'
                    OR LOWER(header.code) LIKE LOWER(CONCAT('%', :keyword, '%'))
                    OR LOWER(COALESCE(header.documentNo, '')) LIKE LOWER(CONCAT('%', :keyword, '%'))
                    OR LOWER(COALESCE(header.description, '')) LIKE LOWER(CONCAT('%', :keyword, '%'))
              )
              AND EXISTS (
                    SELECT transaction.id
                    FROM InvTransaction transaction
                    WHERE transaction.companyId = :companyId
                      AND transaction.invHeaderId = header.id
                      AND transaction.itemId IN :stockItemIds
                      AND COALESCE(transaction.quantity, 0) - COALESCE((
                            SELECT SUM(taskLine.quantity)
                            FROM WmsTaskLine taskLine
                            JOIN WmsTask task ON task.id = taskLine.taskId
                            WHERE task.companyId = :companyId
                              AND task.taskType = :taskType
                              AND task.status NOT IN :excludedTaskStatuses
                              AND taskLine.refId = transaction.id
                              AND taskLine.state <> :cancelledLineState
                      ), 0) > :epsilon
              )
            ORDER BY header.transDate DESC, header.createDate DESC
            """)
    Page<InvHeader> searchAvailablePutAwaySources(
            @Param("companyId") Long companyId,
            @Param("keyword") String keyword,
            @Param("transactionType") String transactionType,
            @Param("approvedStatus") Integer approvedStatus,
            @Param("taskType") String taskType,
            @Param("excludedTaskStatuses") Set<Integer> excludedTaskStatuses,
            @Param("excludedCancelStatuses") Set<Integer> excludedCancelStatuses,
            @Param("cancelledLineState") String cancelledLineState,
            @Param("epsilon") BigDecimal epsilon,
            @Param("stockItemIds") Set<Long> stockItemIds,
            Pageable pageable
    );

    @Query("""
            SELECT ih FROM InvHeader ih
            WHERE ih.companyId = :cid
                AND ih.invoiceNo = :invoiceNo
                AND ih.status = :status
            """)
    Optional<List<InvHeader>> findByCompanyIdAndInvoiceNoAndStatus(
            @Param("cid") Long cid,
            @Param("invoiceNo") String invoiceNo,
            @Param("status") Integer status
    );



    boolean existsByCompanyIdAndBillId(Long companyId, String billId);

    boolean existsByCompanyIdAndBillIdAndTransType(Long companyId, String billId, String transType);

    Optional<InvHeader> findByCompanyIdAndRefCodeAndRefType(Long companyId, String refCode, String refType);

    boolean existsByCompanyIdAndRefCodeAndRefTypeAndStatusNotIn(
            Long companyId,
            String refCode,
            String refType,
            Collection<Integer> statuses
    );

    @Query("""
            SELECT ih FROM InvHeader ih
            WHERE ih.companyId = :companyId
              AND ih.billId = :billId
              AND ih.transCode = :transCode
              AND ih.transType = :transType
              AND ih.status = :status
            """)
    Optional<InvHeader> findActiveByCompanyIdAndBillId(
            @Param("companyId") Long companyId,
            @Param("billId") String billId,
            @Param("transCode") String transCode,
            @Param("transType") String transType,
            @Param("status") Integer status
    );

    @Query("""
            SELECT ih FROM InvHeader ih
            WHERE ih.companyId = :companyId
              AND ih.billId = :billId
              AND ih.transType IN :transTypes
              AND ih.status = :status
            """)
    List<InvHeader> findBomSlipsByBillId(
            @Param("companyId") Long companyId,
            @Param("billId") String billId,
            @Param("transTypes") java.util.Collection<String> transTypes,
            @Param("status") Integer status
    );

    boolean existsAllByCompanyIdAndCode(Long cid, String code);

    boolean existsAllByCompanyIdAndRefCodeInAndStatusIn(Long cid, Set<String> refCode, Set<Integer> status);

    Stream<InvHeader> findByCompanyIdAndIdIn(Long cid, Set<Long> ids);

    /**
    @Query("""
            SELECT NEW com.xdp.scm_inv.sdk.dto.GrProdReceiptLineDTO(
                ih.id, ih.code, ih.transType, ih.status, ih.transDate, ih.documentDate,
                ih.productionOrderId,
                it.itemId, i.code, i.name, it.quantity, it.unit, it.siteId, it.warehouseId,
                it.unitCost
            )
            FROM InvHeader ih
            JOIN InvTransaction it ON it.invHeaderId = ih.id AND it.companyId = ih.companyId
            LEFT JOIN Item i ON i.id = it.itemId AND i.companyId = ih.companyId
            WHERE ih.companyId = :companyId
              AND ih.transType = 'GR-PROD'
              AND ih.transDate >= :fromDate
              AND ih.transDate <= :toDate
              AND (ih.refType IS NULL OR ih.refType <> 'DOCUMENT-CANCEL')
            ORDER BY ih.transDate ASC, ih.code ASC
            """)
    @Deprecated(since = "2026-09", forRemoval = true)
    List<com.xdp.scm_inv.sdk.dto.GrProdReceiptLineDTO> findGrProdReceiptLines(
            @Param("companyId") Long companyId,
            @Param("fromDate") Instant fromDate,
            @Param("toDate") Instant toDate
    );
    */

    @Query("""
            SELECT NEW com.xdp.scm_inv.sdk.dto.GrProdReceiptLineDTO(
                ih.id,
                ih.code,
                ih.transType,
                ih.status,
                ih.transDate,
                ih.documentDate,
                ih.productionOrderId,
                it.itemId,
                it.quantity,
                it.unit,
                it.siteId,
                it.warehouseId,
                it.unitCost
            )
            FROM InvHeader ih
            JOIN InvTransaction it ON it.invHeaderId = ih.id AND it.companyId = ih.companyId
            WHERE ih.companyId = :companyId
              AND ih.transType = 'GR-PROD'
              AND ih.transDate >= :fromDate
              AND ih.transDate <= :toDate
              AND (ih.refType IS NULL OR ih.refType <> 'DOCUMENT-CANCEL')
            ORDER BY ih.transDate ASC, ih.code ASC
            """)
    @Deprecated(since = "2026-09", forRemoval = true)
    List<GrProdReceiptLineDTO> findGrProdReceiptLines(
            @Param("companyId") Long companyId,
            @Param("fromDate") Instant fromDate,
            @Param("toDate") Instant toDate
    );

    /**
     * Tap ma phieu (trong danh sach truyen vao) co ton tai chung tu huy tro toi - dung tinh cot
     * "canceled". Dung chung cho ca GR-PROD (findGrProdReceiptLines) va GI-PROD
     * (findGiProdIssueLines) - query khong phu thuoc prefix ma phieu.
     */
    @Query("""
            SELECT c.refCode
            FROM InvHeader c
            WHERE c.companyId = :companyId
              AND c.refType = 'DOCUMENT-CANCEL'
              AND c.refCode IN :docCodes
            """)
    Set<String> findCanceledDocumentCodes(@Param("companyId") Long companyId, @Param("docCodes") Set<String> docCodes);

    /**
    @Query("""
            SELECT NEW com.xdp.scm_inv.sdk.dto.GiProdIssueLineDTO(
                ih.id, ih.code, ih.transType, ih.status, ih.transDate, ih.documentDate,
                ih.productionOrderId,
                it.itemId, i.code, i.name, it.quantity, it.unit, it.siteId, it.warehouseId,
                it.unitCost, it.totalAmount
            )
            FROM InvHeader ih
            JOIN InvTransaction it ON it.invHeaderId = ih.id AND it.companyId = ih.companyId
            LEFT JOIN Item i ON i.id = it.itemId AND i.companyId = ih.companyId
            WHERE ih.companyId = :companyId
              AND ih.transType = 'GI-PROD'
              AND ih.transDate >= :fromDate
              AND ih.transDate <= :toDate
              AND (ih.refType IS NULL OR ih.refType <> 'DOCUMENT-CANCEL')
              AND (:itemId IS NULL OR it.itemId = :itemId)
            ORDER BY ih.transDate ASC, ih.code ASC
            """)
    @Deprecated(since = "2026-09", forRemoval = true)
    List<com.xdp.scm_inv.sdk.dto.GiProdIssueLineDTO> findGiProdIssueLines(
            @Param("companyId") Long companyId,
            @Param("fromDate") Instant fromDate,
            @Param("toDate") Instant toDate,
            @Param("itemId") Long itemId
    );
    */

    @Query("""
            SELECT NEW com.xdp.scm_inv.sdk.dto.GiProdIssueLineDTO(
                ih.id,
                ih.code,
                ih.transType,
                ih.status,
                ih.transDate,
                ih.documentDate,
                ih.productionOrderId,
                it.itemId,
                it.quantity,
                it.unit,
                it.siteId,
                it.warehouseId,
                it.unitCost,
                it.totalAmount
            )
            FROM InvHeader ih
            JOIN InvTransaction it ON it.invHeaderId = ih.id AND it.companyId = ih.companyId
            WHERE ih.companyId = :companyId
              AND ih.transType = 'GI-PROD'
              AND ih.transDate >= :fromDate
              AND ih.transDate <= :toDate
              AND (ih.refType IS NULL OR ih.refType <> 'DOCUMENT-CANCEL')
              AND (:itemId IS NULL OR it.itemId = :itemId)
            ORDER BY ih.transDate ASC, ih.code ASC
            """)
    @Deprecated(since = "2026-09", forRemoval = true)
    List<GiProdIssueLineDTO> findGiProdIssueLines(
            @Param("companyId") Long companyId,
            @Param("fromDate") Instant fromDate,
            @Param("toDate") Instant toDate,
            @Param("itemId") Long itemId
    );

    /**
     * SL da xuat ban (GI-SO) trong ky, gom san (SUM) theo item - nguon Q_xuat cho B11a (cum Gia
     * thanh mrp-service, dieu chinh hoi to 632/155). Loai bo ca dong la chung tu huy (refType nam
     * tren chinh dong do) lan dong GOC da bi 1 chung tu huy khac tro toi (NOT EXISTS).
     */
    /**
    @Query("""
            SELECT NEW com.xdp.scm_inv.sdk.dto.SoldQuantityLineDTO(
                it.itemId, i.code, SUM(it.quantity)
            )
            FROM InvHeader ih
            JOIN InvTransaction it ON it.invHeaderId = ih.id AND it.companyId = ih.companyId
            LEFT JOIN Item i ON i.id = it.itemId AND i.companyId = ih.companyId
            WHERE ih.companyId = :companyId
              AND ih.transType = 'GI-SO'
              AND ih.transDate >= :fromDate
              AND ih.transDate <= :toDate
              AND (ih.refType IS NULL OR ih.refType <> 'DOCUMENT-CANCEL')
              AND NOT EXISTS (
                  SELECT 1 FROM InvHeader c
                  WHERE c.companyId = ih.companyId
                    AND c.refType = 'DOCUMENT-CANCEL'
                    AND c.refCode = ih.code
              )
            GROUP BY it.itemId, i.code
            """)
    List<com.xdp.scm_inv.sdk.dto.SoldQuantityLineDTO> findSoldQuantities(
            @Param("companyId") Long companyId,
            @Param("fromDate") Instant fromDate,
            @Param("toDate") Instant toDate
    );
    */

    @Query("""
            SELECT NEW com.xdp.scm_inv.sdk.dto.SoldQuantityLineDTO(
                it.itemId,
                SUM(it.quantity)
            )
            FROM InvHeader ih
            JOIN InvTransaction it ON it.invHeaderId = ih.id AND it.companyId = ih.companyId
            WHERE ih.companyId = :companyId
              AND ih.transType = 'GI-SO'
              AND ih.transDate >= :fromDate
              AND ih.transDate <= :toDate
              AND (ih.refType IS NULL OR ih.refType <> 'DOCUMENT-CANCEL')
              AND NOT EXISTS (
                  SELECT 1 FROM InvHeader c
                  WHERE c.companyId = ih.companyId
                    AND c.refType = 'DOCUMENT-CANCEL'
                    AND c.refCode = ih.code
              )
            GROUP BY it.itemId
            """)
    List<SoldQuantityLineDTO> findSoldQuantities(
            @Param("companyId") Long companyId,
            @Param("fromDate") Instant fromDate,
            @Param("toDate") Instant toDate
    );

    /**
    @Query(value = """
            SELECT
                ih.id AS id,
                ih.code AS code,
                ih.type AS type,
                ih.ref_code AS refCode,
                ih.ref_type AS refType,
                ih.application AS application,
                ih.trans_code AS transCode,
                ih.trans_type AS transType,
                ih.trans_date AS transDate,
                ih.transaction AS transaction,
                ih.period AS period,
                ih.currency AS currency,
                ih.exchange_rate AS exchangeRate,
                ih.exchange_type AS exchangeType,
                ih.exchange_effect_date AS exchangeEffectDate,
                ih.invoice_no AS invoiceNo,
                ih.document_no AS documentNo,
                ih.document_date AS documentDate,
                ih.total_amount AS totalAmount,
                ih.expired_date AS expiredDate,
                ih.description AS description,
                CAST(ih.data AS text) AS data,
                ih.company_id AS companyId,
                ih.create_date AS createDate,
                ih.create_by AS createBy,
                ih.modified_date AS modifiedDate,
                ih.update_by AS updateBy,
                ih.version AS version,
                ih.status AS status,
                ih.request_source_type AS requestSourceType,
                ih.vendor_id AS vendorId,
                ih.customer_id AS customerId,
                CASE
                    WHEN ih.status = 1
                        AND (ih.application IS NULL OR ih.application IN ('scm-inv-service', 'scm-po-service'))
                        AND ih.trans_type NOT IN ('GI-SO')
                        AND (ih.ref_type IS NULL OR ih.ref_type <> 'DOCUMENT-CANCEL')
                        AND NOT EXISTS (
                            SELECT 1
                            FROM {h-schema}inv_header c
                            WHERE c.company_id = ih.company_id
                                AND c.ref_code = ih.code
                                AND c.ref_type = 'DOCUMENT-CANCEL'
                        )
                    THEN TRUE
                    ELSE FALSE
                END AS cancelable
            FROM {h-schema}inv_header ih
            WHERE ih.company_id = :cid
                AND (ih.ref_type IS NULL OR ih.ref_type <> 'DOCUMENT-REPOST')
                AND (
                    LOWER(CONCAT(
                        COALESCE(ih.code, ''),
                        COALESCE(ih.document_no, ''),
                        COALESCE(ih.invoice_no, '')
                    )) LIKE CONCAT('%', LOWER(:keyword), '%')
                    OR :keyword = '#'
                )
                AND ('#' IN (:transactions) OR ih.transaction IN (:transactions))
                AND ('#' IN (:tranTypes) OR ih.trans_type IN (:tranTypes))
                AND ('#' IN (:creators) OR ih.create_by IN (:creators))
                AND (:checkFromDate = FALSE OR ih.document_date >= :fromDocumentDate)
                AND (:checkToDate = FALSE OR ih.document_date <= :toDocumentDate)
                AND (-1 IN (:statuses) OR ih.status IN (:statuses))
                AND (:hasDetailFilter = FALSE OR EXISTS (
                    SELECT 1
                    FROM {h-schema}inv_transaction it
                    LEFT JOIN {h-schema}item itm ON itm.id = it.item_id AND itm.company_id = :cid
                    WHERE it.company_id = :cid
                        AND it.inv_header_id = ih.id
                        AND (-1 IN (:siteIds) OR it.site_id IN (:siteIds))
                        AND (-1 IN (:warehouseIds) OR it.warehouse_id IN (:warehouseIds))
                        AND (-1 IN (:itemCodeIds) OR it.item_id IN (:itemCodeIds))
                        AND ('#' IN (:itemCodes) OR itm.code IN (:itemCodes))
                ))
                AND (
                  (:statusWork = 0 AND ih.create_by = :uid)
                   OR (:statusWork IN (1, 2)
                    AND (
                    EXISTS (
                        SELECT 1
                        FROM {h-schema}workflow_task wt
                        INNER JOIN {h-schema}workflow_task_involve wi ON wt.id = wi.task_id
                        WHERE wt.root_id = ih.id
                            AND wi.involve_type = 'user'
                            AND wi.role = 'responsible'
                            AND wi.involve_id = :uid
                            AND (
                                (:statusWork = 1 AND wt.status IN (0, 1))
                                OR (:statusWork = 2 AND wt.status IN (2, 3))
                            )
                        )
                    OR EXISTS (
                        SELECT 1
                        FROM {h-schema}workflow_task wt
                        INNER JOIN {h-schema}workflow_task_involve wi ON wt.id = wi.task_id
                        INNER JOIN {h-schema}workflow_group wg ON wi.involve_id = wg.code AND wg.company_id = :cid
                        WHERE wt.root_id = ih.id
                            AND wi.involve_type = 'group'
                            AND wi.role = 'responsible'
                            AND array_position(wg.involve_ids, :uid) IS NOT NULL
                            AND (
                                (:statusWork = 1 AND wt.status IN (0, 1))
                                OR (:statusWork = 2 AND wt.status IN (2, 3))
                            )
                        )
                    )
                    )
                )
            ORDER BY ih.create_date DESC
            """, nativeQuery = true)
    Page<InvHeaderProjection> searchWithTask(
            @Param("cid") Long cid,
            @Param("uid") String uid,
            @Param("keyword") String keyword,
            @Param("transactions") Set<String> transactions,
            @Param("tranTypes") Set<String> tranTypes,
            @Param("creators") Set<String> creators,
            @Param("fromDocumentDate") Instant fromDocumentDate,
            @Param("toDocumentDate") Instant toDocumentDate,
            @Param("checkFromDate") boolean checkFromDate,
            @Param("checkToDate") boolean checkToDate,
            @Param("statuses") Set<Integer> statuses,
            @Param("statusWork") Integer statusWork,
            @Param("hasDetailFilter") boolean hasDetailFilter,
            @Param("siteIds") Set<Long> siteIds,
            @Param("warehouseIds") Set<Long> warehouseIds,
            @Param("itemCodeIds") Set<Long> itemCodeIds,
            @Param("itemCodes") Set<String> itemCodes,
            Pageable pageable
    );
    */

    @Query(value = """
            SELECT
                ih.id AS id,
                ih.code AS code,
                ih.type AS type,
                ih.ref_code AS refCode,
                ih.ref_type AS refType,
                ih.application AS application,
                ih.trans_code AS transCode,
                ih.trans_type AS transType,
                ih.trans_date AS transDate,
                ih.transaction AS transaction,
                ih.period AS period,
                ih.currency AS currency,
                ih.exchange_rate AS exchangeRate,
                ih.exchange_type AS exchangeType,
                ih.exchange_effect_date AS exchangeEffectDate,
                ih.invoice_no AS invoiceNo,
                ih.document_no AS documentNo,
                ih.document_date AS documentDate,
                ih.total_amount AS totalAmount,
                ih.expired_date AS expiredDate,
                ih.description AS description,
                CAST(ih.data AS text) AS data,
                ih.company_id AS companyId,
                ih.create_date AS createDate,
                ih.create_by AS createBy,
                ih.modified_date AS modifiedDate,
                ih.update_by AS updateBy,
                ih.version AS version,
                ih.status AS status,
                ih.request_source_type AS requestSourceType,
                ih.vendor_id AS vendorId,
                ih.customer_id AS customerId,
                CASE
                    WHEN ih.status = 1
                        AND (ih.application IS NULL OR ih.application IN ('scm-inv-service', 'scm-po-service'))
                        AND ih.trans_type NOT IN ('GI-SO')
                        AND (ih.ref_type IS NULL OR ih.ref_type <> 'DOCUMENT-CANCEL')
                        AND NOT EXISTS (
                            SELECT 1
                            FROM {h-schema}inv_header c
                            WHERE c.company_id = ih.company_id
                                AND c.ref_code = ih.code
                                AND c.ref_type = 'DOCUMENT-CANCEL'
                        )
                    THEN TRUE
                    ELSE FALSE
                END AS cancelable
            FROM {h-schema}inv_header ih
            WHERE ih.company_id = :cid
                AND (ih.ref_type IS NULL OR ih.ref_type <> 'DOCUMENT-REPOST')
                AND (
                    LOWER(CONCAT(
                        COALESCE(ih.code, ''),
                        COALESCE(ih.document_no, ''),
                        COALESCE(ih.invoice_no, '')
                    )) LIKE CONCAT('%', LOWER(:keyword), '%')
                    OR :keyword = '#'
                )
                AND ('#' IN (:transactions) OR ih.transaction IN (:transactions))
                AND ('#' IN (:tranTypes) OR ih.trans_type IN (:tranTypes))
                AND ('#' IN (:creators) OR ih.create_by IN (:creators))
                AND (:checkFromDate = FALSE OR ih.document_date >= :fromDocumentDate)
                AND (:checkToDate = FALSE OR ih.document_date <= :toDocumentDate)
                AND (-1 IN (:statuses) OR ih.status IN (:statuses))
                AND (:hasDetailFilter = FALSE OR EXISTS (
                    SELECT 1
                    FROM {h-schema}inv_transaction it
                    WHERE it.company_id = :cid
                        AND it.inv_header_id = ih.id
                        AND (-1 IN (:siteIds) OR it.site_id IN (:siteIds))
                        AND (-1 IN (:warehouseIds) OR it.warehouse_id IN (:warehouseIds))
                        AND (-1 IN (:itemCodeIds) OR it.item_id IN (:itemCodeIds))
                        AND (-1 IN (:resolvedItemIds) OR it.item_id IN (:resolvedItemIds))
                ))
                AND (
                  (:statusWork = 0 AND ih.create_by = :uid)
                   OR (:statusWork IN (1, 2)
                    AND (
                    EXISTS (
                        SELECT 1
                        FROM {h-schema}workflow_task wt
                        INNER JOIN {h-schema}workflow_task_involve wi ON wt.id = wi.task_id
                        WHERE wt.root_id = ih.id
                            AND wi.involve_type = 'user'
                            AND wi.role = 'responsible'
                            AND wi.involve_id = :uid
                            AND (
                                (:statusWork = 1 AND wt.status IN (0, 1))
                                OR (:statusWork = 2 AND wt.status IN (2, 3))
                            )
                        )
                    OR EXISTS (
                        SELECT 1
                        FROM {h-schema}workflow_task wt
                        INNER JOIN {h-schema}workflow_task_involve wi ON wt.id = wi.task_id
                        INNER JOIN {h-schema}workflow_group wg ON wi.involve_id = wg.code AND wg.company_id = :cid
                        WHERE wt.root_id = ih.id
                            AND wi.involve_type = 'group'
                            AND wi.role = 'responsible'
                            AND array_position(wg.involve_ids, :uid) IS NOT NULL
                            AND (
                                (:statusWork = 1 AND wt.status IN (0, 1))
                                OR (:statusWork = 2 AND wt.status IN (2, 3))
                            )
                        )
                    )
                    )
                )
            ORDER BY ih.create_date DESC
            """, nativeQuery = true)
    Page<InvHeaderProjection> searchWithTask(
            @Param("cid") Long cid,
            @Param("uid") String uid,
            @Param("keyword") String keyword,
            @Param("transactions") Set<String> transactions,
            @Param("tranTypes") Set<String> tranTypes,
            @Param("creators") Set<String> creators,
            @Param("fromDocumentDate") Instant fromDocumentDate,
            @Param("toDocumentDate") Instant toDocumentDate,
            @Param("checkFromDate") boolean checkFromDate,
            @Param("checkToDate") boolean checkToDate,
            @Param("statuses") Set<Integer> statuses,
            @Param("statusWork") Integer statusWork,
            @Param("hasDetailFilter") boolean hasDetailFilter,
            @Param("siteIds") Set<Long> siteIds,
            @Param("warehouseIds") Set<Long> warehouseIds,
            @Param("itemCodeIds") Set<Long> itemCodeIds,
            @Param("resolvedItemIds") Set<Long> resolvedItemIds,
            Pageable pageable
    );

    /**
    @Query(value = """
            SELECT
                ih.id AS id,
                ih.code AS code,
                ih.type AS type,
                ih.ref_code AS refCode,
                ih.ref_type AS refType,
                ih.application AS application,
                ih.trans_code AS transCode,
                ih.trans_type AS transType,
                ih.trans_date AS transDate,
                ih.transaction AS transaction,
                ih.period AS period,
                ih.currency AS currency,
                ih.exchange_rate AS exchangeRate,
                ih.exchange_type AS exchangeType,
                ih.exchange_effect_date AS exchangeEffectDate,
                ih.invoice_no AS invoiceNo,
                ih.document_no AS documentNo,
                ih.document_date AS documentDate,
                ih.total_amount AS totalAmount,
                ih.expired_date AS expiredDate,
                ih.description AS description,
                CAST(ih.data AS text) AS data,
                ih.company_id AS companyId,
                ih.create_date AS createDate,
                ih.create_by AS createBy,
                ih.modified_date AS modifiedDate,
                ih.update_by AS updateBy,
                ih.version AS version,
                ih.status AS status,
                ih.request_source_type AS requestSourceType,
                CASE
                    WHEN ih.status = 1
                        AND (ih.application IS NULL OR ih.application IN ('scm-inv-service', 'scm-po-service'))
                        AND ih.trans_type NOT IN ('GI-SO')
                        AND (ih.ref_type IS NULL OR ih.ref_type <> 'DOCUMENT-CANCEL')
                        AND NOT EXISTS (
                            SELECT 1
                            FROM {h-schema}inv_header c
                            WHERE c.company_id = ih.company_id
                                AND c.ref_code = ih.code
                                AND c.ref_type = 'DOCUMENT-CANCEL'
                        )
                    THEN TRUE
                    ELSE FALSE
                END AS cancelable
            FROM {h-schema}inv_header ih
            WHERE ih.company_id = :cid
                AND (ih.ref_type IS NULL OR ih.ref_type <> 'DOCUMENT-REPOST')
                AND (
                    LOWER(CONCAT(
                        COALESCE(ih.code, ''),
                        COALESCE(ih.document_no, ''),
                        COALESCE(ih.invoice_no, '')
                    )) LIKE CONCAT('%', LOWER(:keyword), '%')
                    OR :keyword = '#'
                )
                AND ('#' IN (:transactions) OR ih.transaction IN (:transactions))
                AND ('#' IN (:tranTypes) OR ih.trans_type IN (:tranTypes))
                AND ('#' IN (:creators) OR ih.create_by IN (:creators))
                AND (:checkFromDate = FALSE OR ih.document_date >= :fromDocumentDate)
                AND (:checkToDate = FALSE OR ih.document_date <= :toDocumentDate)
                AND (-1 IN (:statuses) OR ih.status IN (:statuses))
                AND (:hasDetailFilter = FALSE OR EXISTS (
                    SELECT 1
                    FROM {h-schema}inv_transaction it
                    LEFT JOIN {h-schema}item itm ON itm.id = it.item_id AND itm.company_id = :cid
                    WHERE it.company_id = :cid
                        AND it.inv_header_id = ih.id
                        AND (-1 IN (:siteIds) OR it.site_id IN (:siteIds))
                        AND (-1 IN (:warehouseIds) OR it.warehouse_id IN (:warehouseIds))
                        AND (-1 IN (:itemCodeIds) OR it.item_id IN (:itemCodeIds))
                        AND ('#' IN (:itemCodes) OR itm.code IN (:itemCodes))
                ))
                AND (
                       (EXISTS (
                            SELECT 1
                            FROM {h-schema}involve i
                            JOIN {h-schema}site s ON s.id = i.entity_id
                            WHERE i.company_id = :cid
                                AND i.entity = 'Site'
                                AND i.involve_id = :uid
                                AND s.company_id = :cid
                                AND (
                                    (
                                        ih.transaction = 'GR'
                                        AND EXISTS (
                                            SELECT 1
                                            FROM {h-schema}inv_transaction it
                                            WHERE it.company_id = :cid
                                                AND it.inv_header_id = ih.id
                                                AND it.site_id = i.entity_id
                                        )
                                    )
                                    OR (
                                        ih.transaction IN ('GI', 'ADJ-IN', 'ADJ-OUT', 'TRANSFER')
                                        AND EXISTS (
                                            SELECT 1
                                            FROM {h-schema}lot_transaction lt
                                            WHERE lt.company_id = :cid
                                                AND lt.inv_header_id = ih.id
                                                AND lt.site_id = i.entity_id
                                        )
                                    )
                                )
                                AND (
                                    i.role = 'admin'
                                    OR (
                                        i.role = 'member'
                                        AND (
                                            (s.permission = 'READ_ONLY' AND ih.create_by = :uid)
                                            OR (s.permission = 'READ_GROUP')
                                        )
                                    )
                                )
                            )
                       )
                       OR (ih.create_by = :uid)
                       OR (EXISTS (
                            SELECT 1
                            FROM {h-schema}workflow_task wt
                            INNER JOIN {h-schema}workflow_task_involve wi ON wt.id = wi.task_id
                            WHERE wt.root_id = ih.id
                                AND wi.involve_type = 'user'
                                AND wi.role = 'responsible'
                                AND wi.involve_id = :uid)
                       )
                       OR EXISTS (
                            SELECT 1
                            FROM {h-schema}workflow_task wt
                            INNER JOIN {h-schema}workflow_task_involve wi ON wt.id = wi.task_id
                            INNER JOIN {h-schema}workflow_group wg ON wi.involve_id = wg.code AND wg.company_id = :cid
                            WHERE wt.root_id = ih.id
                              AND wi.involve_type = 'group'
                              AND wi.role = 'responsible'
                              AND array_position(wg.involve_ids, :uid) IS NOT NULL
                       )

                )
            ORDER BY ih.create_date DESC
            """, nativeQuery = true)
    Page<InvHeaderProjection> searchAll(
            @Param("cid") Long cid,
            @Param("uid") String uid,
            @Param("keyword") String keyword,
            @Param("transactions") Set<String> transactions,
            @Param("tranTypes") Set<String> tranTypes,
            @Param("creators") Set<String> creators,
            @Param("fromDocumentDate") Instant fromDocumentDate,
            @Param("toDocumentDate") Instant toDocumentDate,
            @Param("checkFromDate") boolean checkFromDate,
            @Param("checkToDate") boolean checkToDate,
            @Param("statuses") Set<Integer> statuses,
            @Param("hasDetailFilter") boolean hasDetailFilter,
            @Param("siteIds") Set<Long> siteIds,
            @Param("warehouseIds") Set<Long> warehouseIds,
            @Param("itemCodeIds") Set<Long> itemCodeIds,
            @Param("itemCodes") Set<String> itemCodes,
            Pageable pageable
    );
    */

    @Query(value = """
            SELECT
                ih.id AS id,
                ih.code AS code,
                ih.type AS type,
                ih.ref_code AS refCode,
                ih.ref_type AS refType,
                ih.application AS application,
                ih.trans_code AS transCode,
                ih.trans_type AS transType,
                ih.trans_date AS transDate,
                ih.transaction AS transaction,
                ih.period AS period,
                ih.currency AS currency,
                ih.exchange_rate AS exchangeRate,
                ih.exchange_type AS exchangeType,
                ih.exchange_effect_date AS exchangeEffectDate,
                ih.invoice_no AS invoiceNo,
                ih.document_no AS documentNo,
                ih.document_date AS documentDate,
                ih.total_amount AS totalAmount,
                ih.expired_date AS expiredDate,
                ih.description AS description,
                CAST(ih.data AS text) AS data,
                ih.company_id AS companyId,
                ih.create_date AS createDate,
                ih.create_by AS createBy,
                ih.modified_date AS modifiedDate,
                ih.update_by AS updateBy,
                ih.version AS version,
                ih.status AS status,
                ih.request_source_type AS requestSourceType,
                CASE
                    WHEN ih.status = 1
                        AND (ih.application IS NULL OR ih.application IN ('scm-inv-service', 'scm-po-service'))
                        AND ih.trans_type NOT IN ('GI-SO')
                        AND (ih.ref_type IS NULL OR ih.ref_type <> 'DOCUMENT-CANCEL')
                        AND NOT EXISTS (
                            SELECT 1
                            FROM {h-schema}inv_header c
                            WHERE c.company_id = ih.company_id
                                AND c.ref_code = ih.code
                                AND c.ref_type = 'DOCUMENT-CANCEL'
                        )
                    THEN TRUE
                    ELSE FALSE
                END AS cancelable
            FROM {h-schema}inv_header ih
            WHERE ih.company_id = :cid
                AND (ih.ref_type IS NULL OR ih.ref_type <> 'DOCUMENT-REPOST')
                AND (
                    LOWER(CONCAT(
                        COALESCE(ih.code, ''),
                        COALESCE(ih.document_no, ''),
                        COALESCE(ih.invoice_no, '')
                    )) LIKE CONCAT('%', LOWER(:keyword), '%')
                    OR :keyword = '#'
                )
                AND ('#' IN (:transactions) OR ih.transaction IN (:transactions))
                AND ('#' IN (:tranTypes) OR ih.trans_type IN (:tranTypes))
                AND ('#' IN (:creators) OR ih.create_by IN (:creators))
                AND (:checkFromDate = FALSE OR ih.document_date >= :fromDocumentDate)
                AND (:checkToDate = FALSE OR ih.document_date <= :toDocumentDate)
                AND (-1 IN (:statuses) OR ih.status IN (:statuses))
                AND (:hasDetailFilter = FALSE OR EXISTS (
                    SELECT 1
                    FROM {h-schema}inv_transaction it
                    WHERE it.company_id = :cid
                        AND it.inv_header_id = ih.id
                        AND (-1 IN (:siteIds) OR it.site_id IN (:siteIds))
                        AND (-1 IN (:warehouseIds) OR it.warehouse_id IN (:warehouseIds))
                        AND (-1 IN (:itemCodeIds) OR it.item_id IN (:itemCodeIds))
                        AND (-1 IN (:resolvedItemIds) OR it.item_id IN (:resolvedItemIds))
                ))
                AND (
                       ((
                            (ih.transaction = 'GR' AND EXISTS (
                                SELECT 1
                                FROM {h-schema}inv_transaction it
                                WHERE it.company_id = :cid
                                  AND it.inv_header_id = ih.id
                                  AND it.site_id IN (:readAllSiteIds)
                            ))
                            OR (ih.transaction IN ('GI', 'ADJ-IN', 'ADJ-OUT', 'TRANSFER') AND EXISTS (
                                SELECT 1
                                FROM {h-schema}lot_transaction lt
                                WHERE lt.company_id = :cid
                                  AND lt.inv_header_id = ih.id
                                  AND lt.site_id IN (:readAllSiteIds)
                            ))
                       )
                       )
                       OR (ih.create_by = :uid)
                       OR (EXISTS (
                            SELECT 1
                            FROM {h-schema}workflow_task wt
                            INNER JOIN {h-schema}workflow_task_involve wi ON wt.id = wi.task_id
                            WHERE wt.root_id = ih.id
                                AND wi.involve_type = 'user'
                                AND wi.role = 'responsible'
                                AND wi.involve_id = :uid)
                       )
                       OR EXISTS (
                            SELECT 1
                            FROM {h-schema}workflow_task wt
                            INNER JOIN {h-schema}workflow_task_involve wi ON wt.id = wi.task_id
                            INNER JOIN {h-schema}workflow_group wg ON wi.involve_id = wg.code AND wg.company_id = :cid
                            WHERE wt.root_id = ih.id
                              AND wi.involve_type = 'group'
                              AND wi.role = 'responsible'
                              AND array_position(wg.involve_ids, :uid) IS NOT NULL
                       )
                )
            ORDER BY ih.create_date DESC
            """, nativeQuery = true)
    Page<InvHeaderProjection> searchAll(
            @Param("cid") Long cid,
            @Param("uid") String uid,
            @Param("keyword") String keyword,
            @Param("transactions") Set<String> transactions,
            @Param("tranTypes") Set<String> tranTypes,
            @Param("creators") Set<String> creators,
            @Param("fromDocumentDate") Instant fromDocumentDate,
            @Param("toDocumentDate") Instant toDocumentDate,
            @Param("checkFromDate") boolean checkFromDate,
            @Param("checkToDate") boolean checkToDate,
            @Param("statuses") Set<Integer> statuses,
            @Param("hasDetailFilter") boolean hasDetailFilter,
            @Param("siteIds") Set<Long> siteIds,
            @Param("warehouseIds") Set<Long> warehouseIds,
            @Param("itemCodeIds") Set<Long> itemCodeIds,
            @Param("resolvedItemIds") Set<Long> resolvedItemIds,
            @Param("readAllSiteIds") Set<Long> readAllSiteIds,
            Pageable pageable
    );

    @Query(value = """
            SELECT
                ih.id AS id,
                ih.code AS code,
                ih.type AS type,
                ih.ref_code AS refCode,
                ih.ref_type AS refType,
                ih.application AS application,
                ih.trans_code AS transCode,
                ih.trans_type AS transType,
                ih.trans_date AS transDate,
                ih.transaction AS transaction,
                ih.period AS period,
                ih.currency AS currency,
                ih.exchange_rate AS exchangeRate,
                ih.exchange_type AS exchangeType,
                ih.exchange_effect_date AS exchangeEffectDate,
                ih.invoice_no AS invoiceNo,
                ih.document_no AS documentNo,
                ih.document_date AS documentDate,
                ih.total_amount AS totalAmount,
                ih.expired_date AS expiredDate,
                ih.description AS description,
                CAST(ih.data AS text) AS data,
                ih.company_id AS companyId,
                ih.create_date AS createDate,
                ih.create_by AS createBy,
                ih.modified_date AS modifiedDate,
                ih.update_by AS updateBy,
                ih.version AS version,
                ih.status AS status,
                ih.request_source_type AS requestSourceType,
                ih.vendor_id AS vendorId,
                ih.customer_id AS customerId,
                CASE
                    WHEN ih.status = 1
                        AND (ih.application IS NULL OR ih.application IN ('scm-inv-service', 'scm-po-service'))
                        AND ih.trans_type NOT IN ('GI-SO')
                        AND (ih.ref_type IS NULL OR ih.ref_type <> 'DOCUMENT-CANCEL')
                        AND NOT EXISTS (
                            SELECT 1
                            FROM {h-schema}inv_header c
                            WHERE c.company_id = ih.company_id
                                AND c.ref_code = ih.code
                                AND c.ref_type = 'DOCUMENT-CANCEL'
                        )
                    THEN TRUE
                    ELSE FALSE
                END AS cancelable
            FROM {h-schema}inv_header ih
            WHERE ih.company_id = :cid
                AND (
                    LOWER(CONCAT(
                        COALESCE(ih.code, ''),
                        COALESCE(ih.document_no, ''),
                        COALESCE(ih.invoice_no, '')
                    )) LIKE CONCAT('%', LOWER(:keyword), '%')
                    OR :keyword = '#'
                )
                AND ('#' IN (:transactions) OR ih.transaction IN (:transactions))
                AND ('#' IN (:tranTypes) OR ih.trans_code IN (:tranTypes))
                AND ('#' IN (:creators) OR ih.create_by IN (:creators))
                AND (:checkFromDate = false OR ih.document_date >= :fromDocumentDate)
                AND (:checkToDate = false OR ih.document_date <= :toDocumentDate)
                AND (-1 IN (:statuses) OR ih.status IN (:statuses))
                AND (
                  (:statusWork = 0 AND ih.create_by = :uid)
                   OR (:statusWork IN (1, 2)
                    AND (
                    EXISTS (
                        SELECT 1
                        FROM {h-schema}workflow_task wt
                        INNER JOIN {h-schema}workflow_task_involve wi ON wt.id = wi.task_id
                        WHERE wt.root_id = ih.id
                            AND wi.involve_type = 'user'
                            AND wi.role = 'responsible'
                            AND wi.involve_id = :uid
                            AND (
                                (:statusWork = 1 AND wt.status IN (0, 1))
                                OR (:statusWork = 2 AND wt.status IN (2, 3))
                            )
                        )
                    OR EXISTS (
                        SELECT 1
                        FROM {h-schema}workflow_task wt
                        INNER JOIN {h-schema}workflow_task_involve wi ON wt.id = wi.task_id
                        INNER JOIN {h-schema}workflow_group wg ON wi.involve_id = wg.code AND wg.company_id = :cid
                        WHERE wt.root_id = ih.id
                            AND wi.involve_type = 'group'
                            AND wi.role = 'responsible'
                            AND array_position(wg.involve_ids, :uid) IS NOT NULL
                            AND (
                                (:statusWork = 1 AND wt.status IN (0, 1))
                                OR (:statusWork = 2 AND wt.status IN (2, 3))
                            )
                        )
                    )
                    )
                )
            ORDER BY ih.document_date DESC
            """, nativeQuery = true)
    List<InvHeaderProjection> searchWithTask(
            @Param("cid") Long cid,
            @Param("uid") String uid,
            @Param("keyword") String keyword,
            @Param("transactions") Set<String> transactions,
            @Param("tranTypes") Set<String> tranTypes,
            @Param("creators") Set<String> creators,
            @Param("fromDocumentDate") Instant fromDocumentDate,
            @Param("toDocumentDate") Instant toDocumentDate,
            @Param("checkFromDate") boolean checkFromDate,
            @Param("checkToDate") boolean checkToDate,
            @Param("statuses") Set<Integer> statuses,
            @Param("statusWork") Integer statusWork
    );

    /**
    @Query(value = """
            SELECT
                ih.id AS id,
                ih.code AS code,
                ih.type AS type,
                ih.ref_code AS refCode,
                ih.ref_type AS refType,
                ih.application AS application,
                ih.trans_code AS transCode,
                ih.trans_type AS transType,
                ih.trans_date AS transDate,
                ih.transaction AS transaction,
                ih.period AS period,
                ih.currency AS currency,
                ih.exchange_rate AS exchangeRate,
                ih.exchange_type AS exchangeType,
                ih.exchange_effect_date AS exchangeEffectDate,
                ih.invoice_no AS invoiceNo,
                ih.document_no AS documentNo,
                ih.document_date AS documentDate,
                ih.total_amount AS totalAmount,
                ih.expired_date AS expiredDate,
                ih.description AS description,
                CAST(ih.data AS text) AS data,
                ih.company_id AS companyId,
                ih.create_date AS createDate,
                ih.create_by AS createBy,
                ih.modified_date AS modifiedDate,
                ih.update_by AS updateBy,
                ih.version AS version,
                ih.status AS status,
                ih.request_source_type AS requestSourceType,
                ih.vendor_id AS vendorId,
                ih.customer_id AS customerId,
                CASE
                    WHEN ih.status = 1
                        AND (ih.application IS NULL OR ih.application IN ('scm-inv-service', 'scm-po-service'))
                        AND ih.trans_type NOT IN ('GI-SO')
                        AND (ih.ref_type IS NULL OR ih.ref_type <> 'DOCUMENT-CANCEL')
                        AND NOT EXISTS (
                            SELECT 1
                            FROM {h-schema}inv_header c
                            WHERE c.company_id = ih.company_id
                                AND c.ref_code = ih.code
                                AND c.ref_type = 'DOCUMENT-CANCEL'
                        )
                    THEN TRUE
                    ELSE FALSE
                END AS cancelable
            FROM {h-schema}inv_header ih
            WHERE ih.company_id = :cid
                AND (
                    LOWER(CONCAT(
                        COALESCE(ih.code, ''),
                        COALESCE(ih.document_no, ''),
                        COALESCE(ih.invoice_no, '')
                    )) LIKE CONCAT('%', LOWER(:keyword), '%')
                    OR :keyword = '#'
                )
                AND ('#' IN (:transactions) OR ih.transaction IN (:transactions))
                AND ('#' IN (:tranTypes) OR ih.trans_code IN (:tranTypes))
                AND ('#' IN (:creators) OR ih.create_by IN (:creators))
                AND (:checkFromDate = false OR ih.document_date >= :fromDocumentDate)
                AND (:checkToDate = false OR ih.document_date <= :toDocumentDate)
                AND (-1 IN (:statuses) OR ih.status IN (:statuses))
                AND (
                       (EXISTS (
                            SELECT 1
                            FROM {h-schema}involve i
                            JOIN {h-schema}site s ON s.id = i.entity_id
                            WHERE i.company_id = :cid
                                AND i.entity = 'Site'
                                AND i.involve_id = :uid
                                AND s.company_id = :cid
                                AND (
                                    (
                                        ih.transaction = 'GR'
                                        AND EXISTS (
                                            SELECT 1
                                            FROM {h-schema}inv_transaction it
                                            WHERE it.company_id = :cid
                                                AND it.inv_header_id = ih.id
                                                AND it.site_id = i.entity_id
                                        )
                                    )
                                    OR (
                                        ih.transaction IN ('GI', 'ADJ-IN', 'ADJ-OUT', 'TRANSFER')
                                        AND EXISTS (
                                            SELECT 1
                                            FROM {h-schema}lot_transaction lt
                                            WHERE lt.company_id = :cid
                                                AND lt.inv_header_id = ih.id
                                                AND lt.site_id = i.entity_id
                                        )
                                    )
                                )
                                AND (
                                    i.role = 'admin'
                                    OR (
                                        i.role = 'member'
                                        AND (
                                            (s.permission = 'READ_ONLY' AND ih.create_by = :uid)
                                            OR (s.permission = 'READ_GROUP')
                                        )
                                    )
                                )
                            )
                       )
                       OR (ih.create_by = :uid)
                       OR (EXISTS (
                            SELECT 1
                            FROM {h-schema}workflow_task wt
                            INNER JOIN {h-schema}workflow_task_involve wi ON wt.id = wi.task_id
                            WHERE wt.root_id = ih.id
                                AND wi.involve_type = 'user'
                                AND wi.role = 'responsible'
                                AND wi.involve_id = :uid)
                       )
                       OR EXISTS (
                            SELECT 1
                            FROM {h-schema}workflow_task wt
                            INNER JOIN {h-schema}workflow_task_involve wi ON wt.id = wi.task_id
                            INNER JOIN {h-schema}workflow_group wg ON wi.involve_id = wg.code AND wg.company_id = :cid
                            WHERE wt.root_id = ih.id
                              AND wi.involve_type = 'group'
                              AND wi.role = 'responsible'
                              AND array_position(wg.involve_ids, :uid) IS NOT NULL
                       )
                )
            ORDER BY ih.document_date DESC
            """, nativeQuery = true)
    List<InvHeaderProjection> searchAll(
            @Param("cid") Long cid,
            @Param("uid") String uid,
            @Param("keyword") String keyword,
            @Param("transactions") Set<String> transactions,
            @Param("tranTypes") Set<String> tranTypes,
            @Param("creators") Set<String> creators,
            @Param("fromDocumentDate") Instant fromDocumentDate,
            @Param("toDocumentDate") Instant toDocumentDate,
            @Param("checkFromDate") boolean checkFromDate,
            @Param("checkToDate") boolean checkToDate,
            @Param("statuses") Set<Integer> statuses
    );
    */

    @Query(value = """
            SELECT
                ih.id AS id,
                ih.code AS code,
                ih.type AS type,
                ih.ref_code AS refCode,
                ih.ref_type AS refType,
                ih.application AS application,
                ih.trans_code AS transCode,
                ih.trans_type AS transType,
                ih.trans_date AS transDate,
                ih.transaction AS transaction,
                ih.period AS period,
                ih.currency AS currency,
                ih.exchange_rate AS exchangeRate,
                ih.exchange_type AS exchangeType,
                ih.exchange_effect_date AS exchangeEffectDate,
                ih.invoice_no AS invoiceNo,
                ih.document_no AS documentNo,
                ih.document_date AS documentDate,
                ih.total_amount AS totalAmount,
                ih.expired_date AS expiredDate,
                ih.description AS description,
                CAST(ih.data AS text) AS data,
                ih.company_id AS companyId,
                ih.create_date AS createDate,
                ih.create_by AS createBy,
                ih.modified_date AS modifiedDate,
                ih.update_by AS updateBy,
                ih.version AS version,
                ih.status AS status,
                ih.request_source_type AS requestSourceType,
                CASE
                    WHEN ih.status = 1
                        AND (ih.application IS NULL OR ih.application IN ('scm-inv-service', 'scm-po-service'))
                        AND ih.trans_type NOT IN ('GI-SO')
                        AND (ih.ref_type IS NULL OR ih.ref_type <> 'DOCUMENT-CANCEL')
                        AND NOT EXISTS (
                            SELECT 1
                            FROM {h-schema}inv_header c
                            WHERE c.company_id = ih.company_id
                                AND c.ref_code = ih.code
                                AND c.ref_type = 'DOCUMENT-CANCEL'
                        )
                    THEN TRUE
                    ELSE FALSE
                END AS cancelable
            FROM {h-schema}inv_header ih
            WHERE ih.company_id = :cid
                AND (
                    LOWER(CONCAT(
                        COALESCE(ih.code, ''),
                        COALESCE(ih.document_no, ''),
                        COALESCE(ih.invoice_no, '')
                    )) LIKE CONCAT('%', LOWER(:keyword), '%')
                    OR :keyword = '#'
                )
                AND ('#' IN (:transactions) OR ih.transaction IN (:transactions))
                AND ('#' IN (:tranTypes) OR ih.trans_code IN (:tranTypes))
                AND ('#' IN (:creators) OR ih.create_by IN (:creators))
                AND (:checkFromDate = false OR ih.document_date >= :fromDocumentDate)
                AND (:checkToDate = false OR ih.document_date <= :toDocumentDate)
                AND (-1 IN (:statuses) OR ih.status IN (:statuses))
                AND (
                       ((
                            (ih.transaction = 'GR' AND EXISTS (
                                SELECT 1
                                FROM {h-schema}inv_transaction it
                                WHERE it.company_id = :cid
                                  AND it.inv_header_id = ih.id
                                  AND it.site_id IN (:readAllSiteIds)
                            ))
                            OR (ih.transaction IN ('GI', 'ADJ-IN', 'ADJ-OUT', 'TRANSFER') AND EXISTS (
                                SELECT 1
                                FROM {h-schema}lot_transaction lt
                                WHERE lt.company_id = :cid
                                  AND lt.inv_header_id = ih.id
                                  AND lt.site_id IN (:readAllSiteIds)
                            ))
                       )
                       )
                       OR (ih.create_by = :uid)
                       OR (EXISTS (
                            SELECT 1
                            FROM {h-schema}workflow_task wt
                            INNER JOIN {h-schema}workflow_task_involve wi ON wt.id = wi.task_id
                            WHERE wt.root_id = ih.id
                                AND wi.involve_type = 'user'
                                AND wi.role = 'responsible'
                                AND wi.involve_id = :uid)
                       )
                       OR EXISTS (
                            SELECT 1
                            FROM {h-schema}workflow_task wt
                            INNER JOIN {h-schema}workflow_task_involve wi ON wt.id = wi.task_id
                            INNER JOIN {h-schema}workflow_group wg ON wi.involve_id = wg.code AND wg.company_id = :cid
                            WHERE wt.root_id = ih.id
                              AND wi.involve_type = 'group'
                              AND wi.role = 'responsible'
                              AND array_position(wg.involve_ids, :uid) IS NOT NULL
                       )
                )
            ORDER BY ih.document_date DESC
            """, nativeQuery = true)
    List<InvHeaderProjection> searchAll(
            @Param("cid") Long cid,
            @Param("uid") String uid,
            @Param("keyword") String keyword,
            @Param("transactions") Set<String> transactions,
            @Param("tranTypes") Set<String> tranTypes,
            @Param("creators") Set<String> creators,
            @Param("fromDocumentDate") Instant fromDocumentDate,
            @Param("toDocumentDate") Instant toDocumentDate,
            @Param("checkFromDate") boolean checkFromDate,
            @Param("checkToDate") boolean checkToDate,
            @Param("statuses") Set<Integer> statuses,
            @Param("readAllSiteIds") Set<Long> readAllSiteIds
    );

    /**
    @Query(value = """
                SELECT
                    COUNT(ih.id) AS countAll,
                    COALESCE(SUM(
                        CASE WHEN (EXISTS (
                            SELECT 1
                            FROM {h-schema}workflow_task wt
                            INNER JOIN {h-schema}workflow_task_involve wi ON wt.id = wi.task_id
                            WHERE wt.root_id = ih.id
                                AND wi.involve_type = 'user'
                                AND wi.role = 'responsible'
                                AND wi.involve_id = :uid
                                AND wt.status IN (0, 1)
                        ) OR EXISTS (
                            SELECT 1
                            FROM {h-schema}workflow_task wt
                            INNER JOIN {h-schema}workflow_task_involve wi ON wt.id = wi.task_id
                            INNER JOIN {h-schema}workflow_group wg ON wi.involve_id = wg.code AND wg.company_id = :cid
                            WHERE wt.root_id = ih.id
                              AND wi.involve_type = 'group'
                              AND wi.role = 'responsible'
                              AND array_position(wg.involve_ids, :uid) IS NOT NULL
                              AND wt.status IN (0, 1)
                        )) THEN 1 ELSE 0 END
                    ), 0) AS countPending,
                    COALESCE(SUM(
                        CASE WHEN (EXISTS (
                            SELECT 1
                            FROM {h-schema}workflow_task wt
                            INNER JOIN {h-schema}workflow_task_involve wi ON wt.id = wi.task_id
                            WHERE wt.root_id = ih.id
                                AND wi.involve_type = 'user'
                                AND wi.role = 'responsible'
                                AND wi.involve_id = :uid
                                AND wt.status IN (2, 3)
                        ) OR EXISTS (
                            SELECT 1
                            FROM {h-schema}workflow_task wt
                            INNER JOIN {h-schema}workflow_task_involve wi ON wt.id = wi.task_id
                            INNER JOIN {h-schema}workflow_group wg ON wi.involve_id = wg.code AND wg.company_id = :cid
                            WHERE wt.root_id = ih.id
                              AND wi.involve_type = 'group'
                              AND wi.role = 'responsible'
                              AND array_position(wg.involve_ids, :uid) IS NOT NULL
                              AND wt.status IN (2, 3)
                        )) THEN 1 ELSE 0 END
                    ), 0) AS countApproved,
                    COALESCE(SUM(
                        CASE WHEN ih.create_by = :uid THEN 1 ELSE 0 END
                    ), 0) AS countRequest

                FROM {h-schema}inv_header ih
                WHERE ih.company_id = :cid
                AND (ih.ref_type IS NULL OR ih.ref_type <> 'DOCUMENT-REPOST')
                AND (
                       (EXISTS (
                            SELECT 1
                            FROM {h-schema}involve i
                            JOIN {h-schema}site s ON s.id = i.entity_id
                            WHERE i.company_id = :cid
                                AND i.entity = 'Site'
                                AND i.involve_id = :uid
                                AND s.company_id = :cid
                                AND (
                                    (
                                        ih.transaction = 'GR'
                                        AND EXISTS (
                                            SELECT 1
                                            FROM {h-schema}inv_transaction it
                                            WHERE it.company_id = :cid
                                                AND it.inv_header_id = ih.id
                                                AND it.site_id = i.entity_id
                                        )
                                    )
                                    OR (
                                        ih.transaction IN ('GI', 'ADJ-IN', 'ADJ-OUT', 'TRANSFER')
                                        AND EXISTS (
                                            SELECT 1
                                            FROM {h-schema}lot_transaction lt
                                            WHERE lt.company_id = :cid
                                                AND lt.inv_header_id = ih.id
                                                AND lt.site_id = i.entity_id
                                        )
                                    )
                                )
                                AND (
                                    i.role = 'admin'
                                    OR (
                                        i.role = 'member'
                                        AND (
                                            (s.permission = 'READ_ONLY' AND ih.create_by = :uid)
                                            OR (s.permission = 'READ_GROUP')
                                        )
                                    )
                                )
                            )
                       )
                       OR (ih.create_by = :uid)
                       OR (EXISTS (
                            SELECT 1
                            FROM {h-schema}workflow_task wt
                            INNER JOIN {h-schema}workflow_task_involve wi ON wt.id = wi.task_id
                            WHERE wt.root_id = ih.id
                                AND wi.involve_type = 'user'
                                AND wi.role = 'responsible'
                                AND wi.involve_id = :uid)
                       )
                       OR EXISTS (
                            SELECT 1
                            FROM {h-schema}workflow_task wt
                            INNER JOIN {h-schema}workflow_task_involve wi ON wt.id = wi.task_id
                            INNER JOIN {h-schema}workflow_group wg ON wi.involve_id = wg.code AND wg.company_id = :cid
                            WHERE wt.root_id = ih.id
                              AND wi.involve_type = 'group'
                              AND wi.role = 'responsible'
                              AND array_position(wg.involve_ids, :uid) IS NOT NULL
                       )
                )
                AND ih.transaction IN (:transactions)
            """, nativeQuery = true)
    TaskCountResponse countTaskSummary(
            @Param("cid") Long cid,
            @Param("uid") String uid,
            @Param("transactions") Set<String> transactions
    );
    */

    @Query(value = """
                SELECT
                    COUNT(ih.id) AS countAll,
                    COALESCE(SUM(
                        CASE WHEN (EXISTS (
                            SELECT 1
                            FROM {h-schema}workflow_task wt
                            INNER JOIN {h-schema}workflow_task_involve wi ON wt.id = wi.task_id
                            WHERE wt.root_id = ih.id
                                AND wi.involve_type = 'user'
                                AND wi.role = 'responsible'
                                AND wi.involve_id = :uid
                                AND wt.status IN (0, 1)
                        ) OR EXISTS (
                            SELECT 1
                            FROM {h-schema}workflow_task wt
                            INNER JOIN {h-schema}workflow_task_involve wi ON wt.id = wi.task_id
                            INNER JOIN {h-schema}workflow_group wg ON wi.involve_id = wg.code AND wg.company_id = :cid
                            WHERE wt.root_id = ih.id
                              AND wi.involve_type = 'group'
                              AND wi.role = 'responsible'
                              AND array_position(wg.involve_ids, :uid) IS NOT NULL
                              AND wt.status IN (0, 1)
                        )) THEN 1 ELSE 0 END
                    ), 0) AS countPending,
                    COALESCE(SUM(
                        CASE WHEN (EXISTS (
                            SELECT 1
                            FROM {h-schema}workflow_task wt
                            INNER JOIN {h-schema}workflow_task_involve wi ON wt.id = wi.task_id
                            WHERE wt.root_id = ih.id
                                AND wi.involve_type = 'user'
                                AND wi.role = 'responsible'
                                AND wi.involve_id = :uid
                                AND wt.status IN (2, 3)
                        ) OR EXISTS (
                            SELECT 1
                            FROM {h-schema}workflow_task wt
                            INNER JOIN {h-schema}workflow_task_involve wi ON wt.id = wi.task_id
                            INNER JOIN {h-schema}workflow_group wg ON wi.involve_id = wg.code AND wg.company_id = :cid
                            WHERE wt.root_id = ih.id
                              AND wi.involve_type = 'group'
                              AND wi.role = 'responsible'
                              AND array_position(wg.involve_ids, :uid) IS NOT NULL
                              AND wt.status IN (2, 3)
                        )) THEN 1 ELSE 0 END
                    ), 0) AS countApproved,
                    COALESCE(SUM(
                        CASE WHEN ih.create_by = :uid THEN 1 ELSE 0 END
                    ), 0) AS countRequest
                FROM {h-schema}inv_header ih
                WHERE ih.company_id = :cid
                AND (ih.ref_type IS NULL OR ih.ref_type <> 'DOCUMENT-REPOST')
                AND (
                       ((
                            (ih.transaction = 'GR' AND EXISTS (
                                SELECT 1
                                FROM {h-schema}inv_transaction it
                                WHERE it.company_id = :cid
                                  AND it.inv_header_id = ih.id
                                  AND it.site_id IN (:readAllSiteIds)
                            ))
                            OR (ih.transaction IN ('GI', 'ADJ-IN', 'ADJ-OUT', 'TRANSFER') AND EXISTS (
                                SELECT 1
                                FROM {h-schema}lot_transaction lt
                                WHERE lt.company_id = :cid
                                  AND lt.inv_header_id = ih.id
                                  AND lt.site_id IN (:readAllSiteIds)
                            ))
                       )
                       )
                       OR (ih.create_by = :uid)
                       OR (EXISTS (
                            SELECT 1
                            FROM {h-schema}workflow_task wt
                            INNER JOIN {h-schema}workflow_task_involve wi ON wt.id = wi.task_id
                            WHERE wt.root_id = ih.id
                                AND wi.involve_type = 'user'
                                AND wi.role = 'responsible'
                                AND wi.involve_id = :uid)
                       )
                       OR EXISTS (
                            SELECT 1
                            FROM {h-schema}workflow_task wt
                            INNER JOIN {h-schema}workflow_task_involve wi ON wt.id = wi.task_id
                            INNER JOIN {h-schema}workflow_group wg ON wi.involve_id = wg.code AND wg.company_id = :cid
                            WHERE wt.root_id = ih.id
                              AND wi.involve_type = 'group'
                              AND wi.role = 'responsible'
                              AND array_position(wg.involve_ids, :uid) IS NOT NULL
                       )
                )
                AND ih.transaction IN (:transactions)
                """, nativeQuery = true)
    TaskCountResponse countTaskSummary(
            @Param("cid") Long cid,
            @Param("uid") String uid,
            @Param("transactions") Set<String> transactions,
            @Param("readAllSiteIds") Set<Long> readAllSiteIds
    );

    @Query("""
            SELECT NEW com.xdp.scm_inv.sdk.dto.InvHeaderDTO(
                ih.id, ih.code, ih.type, ih.refCode, ih.refType, ih.application,
                ih.transCode, ih.transType, ih.transDate,
                ih.transaction, ih.period, ih.currency, ih.exchangeRate, ih.exchangeType, ih.exchangeEffectDate,
                ih.invoiceNo, ih.documentNo, ih.documentDate, ih.totalAmount, ih.expiredDate, ih.description,
                ih.data,
                ih.companyId, ih.createDate, ih.createBy, ih.modifiedDate,
                ih.updateBy, ih.version, ih.status,
                CASE
                    WHEN ih.status = 1
                        AND (ih.application IS NULL OR ih.application IN ('scm-inv-service', 'scm-po-service'))
                        AND ih.transType NOT IN ('GI-SO')
                        AND (ih.refType IS NULL OR ih.refType <> 'DOCUMENT-CANCEL')
                        AND NOT EXISTS (
                            SELECT 1
                            FROM InvHeader c
                            WHERE c.companyId = ih.companyId
                                AND c.refCode = ih.code
                                AND c.refType = 'DOCUMENT-CANCEL'
                        )
                    THEN TRUE
                    ELSE FALSE
                END,
                ih.requestSourceType,
                ih.productionOrderId,
                ih.productionOrderCode,
                ih.vendorId,
                ih.customerId
            )
            FROM InvHeader ih
            WHERE ih.companyId = :cid
                AND ih.id = :id
            """)
    Optional<InvHeaderDTO> getById(Long cid, Long id);

    @Query("""
            SELECT NEW com.xdp.scm_inv.sdk.dto.InvHeaderDTO(
                ih.id, ih.code, ih.type, ih.refCode, ih.refType, ih.application,
                ih.transCode, ih.transType, ih.transDate,
                ih.transaction, ih.period, ih.currency, ih.exchangeRate, ih.exchangeType, ih.exchangeEffectDate,
                ih.invoiceNo, ih.documentNo, ih.documentDate, ih.totalAmount, ih.expiredDate, ih.description,
                ih.data,
                ih.companyId, ih.createDate, ih.createBy, ih.modifiedDate,
                ih.updateBy, ih.version, ih.status,
                CASE
                    WHEN ih.status = 1
                        AND (ih.application IS NULL OR ih.application IN ('scm-inv-service', 'scm-po-service'))
                        AND ih.transType NOT IN ('GI-SO')
                        AND (ih.refType IS NULL OR ih.refType <> 'DOCUMENT-CANCEL')
                        AND NOT EXISTS (
                            SELECT 1
                            FROM InvHeader c
                            WHERE c.companyId = ih.companyId
                                AND c.refCode = ih.code
                                AND c.refType = 'DOCUMENT-CANCEL'
                        )
                    THEN TRUE
                    ELSE FALSE
                END,
                ih.requestSourceType,
                ih.productionOrderId,
                ih.productionOrderCode,
                ih.vendorId,
                ih.customerId
            )
            FROM InvHeader ih
            WHERE ih.companyId = :cid
                AND ih.id IN :ids
            """)
    Stream<InvHeaderDTO> getByIds(Long cid, Set<Long> ids);

    @Query("""
            SELECT NEW com.xdp.scm_inv.sdk.dto.InvHeaderDTO(
                ih.id, ih.code, ih.type, ih.refCode, ih.refType, ih.application,
                ih.transCode, ih.transType, ih.transDate,
                ih.transaction, ih.period, ih.currency, ih.exchangeRate, ih.exchangeType, ih.exchangeEffectDate,
                ih.invoiceNo, ih.documentNo, ih.documentDate, ih.totalAmount, ih.expiredDate, ih.description,
                ih.data,
                ih.companyId, ih.createDate, ih.createBy, ih.modifiedDate,
                ih.updateBy, ih.version, ih.status,
                CASE
                    WHEN ih.status = 1
                        AND (ih.application IS NULL OR ih.application IN ('scm-inv-service', 'scm-po-service'))
                        AND ih.transType NOT IN ('GI-SO')
                        AND (ih.refType IS NULL OR ih.refType <> 'DOCUMENT-CANCEL')
                        AND NOT EXISTS (
                            SELECT 1
                            FROM InvHeader c
                            WHERE c.companyId = ih.companyId
                                AND c.refCode = ih.code
                                AND c.refType = 'DOCUMENT-CANCEL'
                        )
                    THEN TRUE
                    ELSE FALSE
                END,
                ih.requestSourceType,
                ih.productionOrderId,
                ih.productionOrderCode,
                ih.vendorId,
                ih.customerId
            )
            FROM InvHeader ih
            WHERE ih.companyId = :cid
                AND ih.id IN (
                        SELECT h2.id
                        FROM InvHeader h2
                        WHERE h2.companyId = :cid
                          AND h2.code IN (
                                SELECT h1.refCode
                                FROM InvHeader h1
                                WHERE h1.companyId = :cid
                                  AND h1.id IN :ids
                          )
                 )
            """)
    Stream<InvHeaderDTO> getRefByIds(Long cid, Set<Long> ids);

    @Query("SELECT i FROM InvHeader i WHERE i.companyId = :cid AND i.code IN :codes")
    Stream<InvHeader> getByCodes(@Param("cid") Long cid, @Param("codes") Set<String> codes);

    @Query("SELECT i FROM InvHeader i WHERE i.companyId = :cid   AND i.id IN :ids")
    Stream<InvHeader> findByIds(@Param("cid") Long cid, @Param("ids") Set<Long> ids);

    @Transactional
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            UPDATE InvHeader h
            SET h.status = :status
            WHERE h.companyId = :cid
              AND h.id IN :headerIds
            """)
    int updateStatus(@Param("cid") Long cid,
                     @Param("headerIds") Set<Long> headerIds,
                     @Param("status") Integer status);

    @Transactional
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
                UPDATE InvHeader h
                SET h.canceled = TRUE
                WHERE h.companyId = :cid
                  AND h.code IN (
                        SELECT c.refCode
                        FROM InvHeader c
                        WHERE c.companyId = :cid
                          AND c.id IN :headerIds
                          AND c.refType = 'DOCUMENT-CANCEL'
                  )
                """)
    int markCanceledByRef(
            @Param("cid") Long cid,
            @Param("headerIds") Set<Long> headerIds
    );

    @Transactional
    @Modifying
    @Query(value = """
            WITH transaction_summary AS (
                SELECT
                    inv_header_id,
                    SUM(total_amount) AS sum_total_amount
                FROM {h-schema}inv_transaction
                WHERE company_id=:companyId and inv_header_id = :headerId
                GROUP BY inv_header_id
            )
            UPDATE {h-schema}inv_header h
            SET total_amount = t.sum_total_amount
            FROM transaction_summary t
            WHERE h.id = t.inv_header_id
              and h.company_id= :companyId
              AND h.id = :headerId
            """, nativeQuery = true)
    void updateTotalAmount(@Param("companyId") Long companyId, @Param("headerId") Long headerId);

    @Transactional
    @Modifying
    @Query(
            value = """
                    WITH transaction_summary AS (
                        SELECT
                            inv_header_id,
                            SUM(total_amount) AS sum_total_amount
                        FROM {h-schema}inv_transaction
                        WHERE company_id = :cid
                            AND inv_header_id IN (:headerIds)
                        GROUP BY inv_header_id
                    )
                    UPDATE {h-schema}inv_header h
                    SET total_amount = t.sum_total_amount
                    FROM transaction_summary t
                    WHERE h.id = t.inv_header_id
                      and h.company_id = :cid
                      AND h.id IN (:headerIds)
                    """,
            nativeQuery = true
    )
    void updateTotalAmount(@Param("cid") Long cid, @Param("headerIds") Set<Long> headerIds);

    @Transactional
    @Modifying
    @Query(value = """
            WITH transaction_summary AS (
                SELECT
                    inv_header_id,
                    SUM(unit_cost * ABS(quantity)) AS sum_total_amount
                FROM {h-schema}lot_transaction
                WHERE company_id = :cid
                  AND inv_header_id = :headerId
                  AND ('#' = :refType OR ref_type = :refType)
                  AND (-1 IN :ignoreIds OR id NOT IN (:ignoreIds))
                GROUP BY inv_header_id
            )
            UPDATE {h-schema}inv_header h
            SET total_amount = t.sum_total_amount
            FROM transaction_summary t
            WHERE h.company_id = :cid
              AND h.id = t.inv_header_id
              AND h.id = :headerId
            """,
            nativeQuery = true)
    void updateTotalAmountByLotTrans(
            @Param("cid") Long cid,
            @Param("headerId") Long headerId,
            @Param("refType") String refType,
            @Param("ignoreIds") Set<Long> ignoreIds
    );

    // nhập kho
    @Deprecated(forRemoval = true)
    @Query(value = """
                SELECT
                    item.id AS itemId,
                    ih.code         AS transactionCode,
                    ih.document_no  AS documentNo,
                    ih.trans_date   AS transDate,
                    lot.id AS lotId,
                    site.id AS siteId,
                    warehouse.id AS warehouseId,
                    it.credit      AS credit,
                    it.debit        AS debit,
                    CASE
                        WHEN lh."action" = 'GR' THEN
                        CASE
                            WHEN lh.command = 'DECREASE' THEN -lh.quantity
                            ELSE lh.quantity
                        END
                    END AS quantity,
                    COALESCE(lh.unit_cost, 0) AS unitCost,
                    CASE
                        WHEN lh."action" = 'GR' THEN
                        CASE
                            WHEN lh.command = 'DECREASE' THEN -lh.total_amount
                            ELSE lh.total_amount
                        END
                    END AS totalAmount,
                    CASE
                        WHEN ih."transaction" = 'GR' THEN 'Nhập hàng'
                    END AS transactionType,
                    ih.canceled,
                    ih.ref_code AS refCode,
                    ih.ref_type AS refType
                FROM scm_inv_service.inv_header ih
                JOIN scm_inv_service.inv_transaction it
                    ON ih.id = it.inv_header_id
                    AND it.company_id = :companyId
                JOIN scm_inv_service.item item ON item.id = it.item_id
                JOIN scm_inv_service.site site ON site.id = it.site_id
                JOIN scm_inv_service.warehouse warehouse ON warehouse.id = it.warehouse_id
                LEFT JOIN scm_inv_service.lot_master lot
                    ON it.lot_id = lot.id
                    AND lot.company_id = :companyId
                JOIN scm_inv_service.lot_history lh
                    ON lot.id = lh.lot_id
                    AND lot.item_id = lh.item_id
                    AND lh."action" = 'GR'
                   and lh.inv_header_id = ih.id
                    AND lh.company_id = :companyId
                WHERE ih.company_id = :companyId
                  AND ih.status = 1
                  AND ih."transaction" = 'GR'
            """, nativeQuery = true)
    List<InvHeaderResponse> loadInbound(@Param("companyId") Long companyId);

    // xuất kho tb
    @Deprecated(forRemoval = true)
    @Query(value = """
            SELECT
                i2.id AS itemId,
                ih.code             AS transactionCode,
                ih.document_no      AS documentNo,
                ih.trans_date       AS transDate,
                lot.id AS lotId,
                site.id AS siteId,
                warehouse.id AS warehouseId,
                it.credit          AS credit,
                it.debit            AS debit,
                CASE
                    WHEN lth."action" = 'GI' THEN
                      CASE
                          WHEN lth.command = 'DECREASE' THEN -lt.quantity
                          WHEN lth.command = 'INCREASE' THEN lt.quantity
                      END
                    END AS quantity,
                lh.average_cost AS averageCost,
                CASE
                WHEN lth."action" = 'GI' THEN
                    CASE
                        WHEN lth.command = 'DECREASE' THEN -(lt.quantity * lh.average_cost)
                        WHEN lth.command = 'INCREASE' THEN  (lt.quantity * lh.average_cost)
                    END
                END AS totalAmount,
                'Xuất hàng' AS transactionType,
                ih.canceled,
                ih.ref_code AS refCode,
                ih.ref_type AS refType
            FROM scm_inv_service.inv_header ih
            JOIN scm_inv_service.inv_transaction it
                ON ih.id = it.inv_header_id
                AND it.company_id = :companyId
            LEFT JOIN scm_inv_service.lot_transaction lt
                ON it.id = lt.inv_transaction_id
                AND lt.company_id = :companyId
            JOIN scm_inv_service.item i2
                ON i2.id = it.item_id
                AND i2.pricing_method = 'MOVING_AVERAGE'
                AND i2.company_id = :companyId
            JOIN scm_inv_service.lot_history lth
                ON lth.inv_header_id = ih.id
                AND lth.item_id = it.item_id
                AND lth."action" = 'GI'
                AND lth.company_id = :companyId
            LEFT JOIN LATERAL (
                SELECT ish.average_cost, ish.create_date
                FROM scm_inv_service.item_site_history ish
                WHERE ish.item_id = it.item_id
                  AND ish.company_id = :companyId
                ORDER BY ish.create_date DESC
                LIMIT 1
            ) lh ON true
            LEFT JOIN scm_inv_service.lot_master lot ON lot.id = lt.lot_id
            JOIN scm_inv_service.site site ON site.id = lt.site_id
            JOIN scm_inv_service.warehouse warehouse ON warehouse.id = lt.warehouse_id
            WHERE ih.company_id = :companyId
              AND ih.status = 1
              AND ih.transaction = 'GI'
            """, nativeQuery = true)
    List<InvHeaderResponse> loadOutboundAlert(@Param("companyId") Long companyId);

    // xuất kho khác
    @Deprecated(forRemoval = true)
    @Query(value = """
            SELECT
                i2.id AS itemId,
                ih.code             AS transactionCode,
                ih.document_no      AS documentNo,
                ih.trans_date       AS transDate,
                lot.id AS lotId,
                site.id AS siteId,
                warehouse.id AS warehouseId,
                it.credit          AS credit,
                it.debit            AS debit,
                CASE
                WHEN ih."transaction" = 'GI' THEN
                    CASE
                        WHEN lth.command = 'DECREASE' THEN -lt.quantity
                        WHEN lth.command = 'INCREASE' THEN lt.quantity
                    END
                END AS quantity,
                COALESCE(lh.unit_cost, 0) AS unitCost,
                CASE
                    WHEN ih."transaction" = 'GI' THEN
                    CASE
                        WHEN lth.command = 'DECREASE' THEN -(lt.quantity * lh.unit_cost)
                        WHEN lth.command = 'INCREASE' THEN  (lt.quantity * lh.unit_cost)
                    END
                END AS totalAmount,
                'Xuất hàng' AS transactionType,
                ih.canceled,
                ih.ref_code AS refCode,
                ih.ref_type AS refType
            FROM scm_inv_service.inv_header ih
            JOIN scm_inv_service.inv_transaction it
                ON ih.id = it.inv_header_id
                AND it.company_id = :companyId
            LEFT JOIN scm_inv_service.lot_transaction lt
                ON it.id = lt.inv_transaction_id
                AND lt.company_id = :companyId
            JOIN scm_inv_service.item i2
                ON i2.id = it.item_id
                AND i2.pricing_method <> 'MOVING_AVERAGE'
                AND i2.company_id = :companyId
            JOIN scm_inv_service.lot_history lth
                ON lth.inv_header_id = ih.id
                AND lth.item_id = it.item_id
                AND lth."action" = 'GI'
                AND lth.company_id = :companyId
            LEFT JOIN LATERAL (
                SELECT lh1.unit_cost, lh1.trans_date
                FROM scm_inv_service.lot_history lh1
                WHERE lh1.lot_id = it.lot_id
                  AND lh1.item_id = it.item_id
                  AND lh1.company_id = :companyId
                ORDER BY lh1.trans_date DESC
                LIMIT 1
            ) lh ON true
            LEFT JOIN scm_inv_service.lot_master lot ON lot.id = lt.lot_id
            JOIN scm_inv_service.site site ON site.id = lt.site_id
            JOIN scm_inv_service.warehouse warehouse ON warehouse.id = lt.warehouse_id
            WHERE ih.company_id = :companyId
              AND ih.status = 1
              AND ih.transaction = 'GI'
            """, nativeQuery = true)
    List<InvHeaderResponse> loadOtherOutbound(@Param("companyId") Long companyId);

    // điều chỉnh
    @Deprecated(forRemoval = true)
    @Query(value = """
            SELECT
                item.id AS itemId,
                ih.code             AS transactionCode,
                ih.document_no      AS documentNo,
                ih.trans_date       AS transDate,
                lot.id AS lotId,
                site.id AS siteId,
                warehouse.id AS warehouseId,
                it.credit          AS credit,
                it.debit            AS debit,
                CASE
                    WHEN ih.transaction = 'ADJ-IN' THEN lt.quantity
                    WHEN ih.transaction = 'ADJ-OUT' THEN lt.quantity
                END AS quantity,
                COALESCE(it.unit_cost, 0) AS unitCost,
                CASE
                    WHEN ih.transaction = 'ADJ-IN' THEN it.total_amount
                    WHEN ih.transaction = 'ADJ-OUT' THEN it.total_amount
                END AS totalAmount,
                CASE
                    WHEN ih.transaction = 'ADJ-IN' THEN 'Điều chỉnh tăng'
                    WHEN ih.transaction = 'ADJ-OUT' THEN 'Điều chỉnh giảm'
                END AS transactionType,
                ih.canceled,
                ih.ref_code AS refCode,
                ih.ref_type AS refType
            FROM scm_inv_service.inv_header ih
            JOIN scm_inv_service.inv_transaction it
                ON ih.id = it.inv_header_id
                AND it.company_id = :companyId
            LEFT JOIN scm_inv_service.lot_transaction lt
                ON it.id = lt.inv_transaction_id
                AND lt.company_id = :companyId
            JOIN scm_inv_service.item item ON item.id = it.item_id
            LEFT JOIN scm_inv_service.lot_master lot ON lot.id = lt.lot_id
            JOIN scm_inv_service.site site ON site.id = lt.site_id
            JOIN scm_inv_service.warehouse warehouse ON warehouse.id = lt.warehouse_id
            WHERE ih.company_id = :companyId
              AND ih.status = 1
              AND ih.transaction IN ('ADJ-IN','ADJ-OUT')
            """, nativeQuery = true)
    List<InvHeaderResponse> loadAdjustment(@Param("companyId") Long companyId);

    // điều chỉnh kk
    @Deprecated(forRemoval = true)
    @Query(value = """
            SELECT
                item.id AS itemId,
                ih.code             AS transactionCode,
                ih.document_no      AS documentNo,
                ih.trans_date       AS transDate,
                lot.id AS lotId,
                site.id AS siteId,
                warehouse.id AS warehouseId,
                it.credit          AS credit,
                it.debit            AS debit,
                CASE
                    WHEN ih.transaction = 'ADJ-IN' THEN lt.quantity
                    WHEN ih.transaction = 'ADJ-OUT' THEN -lt.quantity
                END AS quantity,
                COALESCE(lt.unit_cost, 0) AS unitCost,
                CASE
                    WHEN ih.transaction = 'ADJ-IN' THEN (lt.quantity * lt.unit_cost)
                    WHEN ih.transaction = 'ADJ-OUT' THEN -(lt.quantity * lt.unit_cost)
                END AS totalAmount,
                CASE
                    WHEN ih.transaction = 'ADJ-IN' THEN 'Điều chỉnh tăng'
                    WHEN ih.transaction = 'ADJ-OUT' THEN 'Điều chỉnh giảm'
                END AS transactionType,
                ih.canceled,
                ih.ref_code AS refCode,
                ih.ref_type AS refType
            FROM scm_inv_service.inv_header ih
            JOIN scm_inv_service.inv_transaction it
                ON ih.id = it.inv_header_id
                AND it.company_id = :companyId
            INNER JOIN scm_inv_service.inv_audit ia
                ON ih.ref_code = ia.code
            INNER JOIN scm_inv_service.lot_transaction lt
                ON ih.id = lt.inv_header_id
                AND lt.company_id = :companyId
            JOIN scm_inv_service.item item ON item.id = lt.item_id
            LEFT JOIN scm_inv_service.lot_master lot ON lot.id = lt.lot_id
            JOIN scm_inv_service.site site ON site.id = lt.site_id
            JOIN scm_inv_service.warehouse warehouse ON warehouse.id = lt.warehouse_id
            WHERE ih.company_id = :companyId
              AND ih.status = 1
              AND ih.transaction IN ('ADJ-IN', 'ADJ-OUT')
            """, nativeQuery = true)
    List<InvHeaderResponse> loadStockTakeAdjustment(@Param("companyId") Long companyId);

    // điều chuyển
    @Deprecated(forRemoval = true)
    @Query(value = """
            SELECT
                item.id AS itemId,
                ih.code             AS transactionCode,
                ih.document_no      AS documentNo,
                ih.trans_date       AS transDate,
                lot.id AS lotId,
                site.id AS siteId,
                warehouse.id AS warehouseId,
                it.credit          AS credit,
                it.debit            AS debit,
                CASE
                    WHEN UPPER(lt.ref_type) = 'SOURCE' THEN lt.quantity
                    WHEN UPPER(lt.ref_type) = 'TARGET' THEN lt.quantity
                END AS quantity,
                COALESCE(lt.unit_cost, 0) AS unitCost,
                CASE
                    WHEN UPPER(lt.ref_type) = 'SOURCE' THEN (lt.quantity * lt.unit_cost)
                    WHEN UPPER(lt.ref_type) = 'TARGET' THEN (lt.quantity * lt.unit_cost)
                END AS totalAmount,
                CASE
                    WHEN UPPER(lt.ref_type) = 'SOURCE' THEN 'Điều chuyển từ'
                    WHEN UPPER(lt.ref_type) = 'TARGET' THEN 'Điều chuyển đến'
                END AS transactionType,
                ih.canceled,
                ih.ref_code AS refCode,
                ih.ref_type AS refType
            FROM scm_inv_service.inv_header ih
            JOIN scm_inv_service.lot_transaction lt
                ON lt.inv_header_id = ih.id
                AND lt.company_id = ih.company_id
                AND lt.status <> 0
            LEFT JOIN scm_inv_service.inv_transaction it
                ON it.id = lt.inv_transaction_id
                AND it.company_id = lt.company_id
            JOIN scm_inv_service.item item ON item.id = lt.item_id AND item.company_id = ih.company_id
            LEFT JOIN scm_inv_service.lot_master lot ON lot.id = lt.lot_id AND lot.company_id = ih.company_id
            JOIN scm_inv_service.site site ON site.id = lt.site_id AND site.company_id = ih.company_id
            JOIN scm_inv_service.warehouse warehouse ON warehouse.id = lt.warehouse_id AND warehouse.company_id = ih.company_id
            WHERE ih.company_id = :companyId
              AND ih.status = 1
              AND (it.id IS NULL OR it.status <> 0)
              AND ih.transaction = 'TRANSFER'
            """, nativeQuery = true)
    List<InvHeaderResponse> loadTransfer(@Param("companyId") Long companyId);

    // tach lô
    @Deprecated(forRemoval = true)
    @Query(value = """
            SELECT
                item.id AS itemId,
                ih.code             AS transactionCode,
                ih.document_no      AS documentNo,
                lh.trans_date       AS transDate,
                lot.id AS lotId,
                site.id AS siteId,
                warehouse.id AS warehouseId,
                it.credit          AS credit,
                it.debit            AS debit,
                CASE
                    WHEN lh.action = 'SPLIT' AND lh.command = 'DECREASE' THEN lh.quantity
                    WHEN lh.action = 'SPLIT' AND lh.command = 'INCREASE' THEN lh.quantity
                END AS quantity,
                COALESCE(lh.unit_cost, 0) AS unitCost,
                CASE
                    WHEN lh.action = 'SPLIT' AND lh.command = 'DECREASE' THEN lh.total_amount
                    WHEN lh.action = 'SPLIT' AND lh.command = 'INCREASE' THEN lh.total_amount
                END AS totalAmount,
                CASE
                    WHEN lh.action = 'SPLIT' AND lh.command = 'DECREASE' THEN 'Tách lô giảm'
                    WHEN lh.action = 'SPLIT' AND lh.command = 'INCREASE' THEN 'Lô tách mới'
                END AS transactionType,
                ih.canceled,
                ih.ref_code AS refCode,
                ih.ref_type AS refType
            FROM scm_inv_service.inv_header ih
            JOIN scm_inv_service.inv_transaction it
                ON ih.id = it.inv_header_id
                AND it.company_id = :companyId
            INNER JOIN scm_inv_service.lot_master lot
                ON ih.id = lot.inv_header_id
                AND lot.company_id = :companyId
            INNER JOIN scm_inv_service.lot_history lh
                ON lot.id = lh.lot_id
                AND lot.item_id = lh.item_id
                AND lh.action = 'SPLIT'
                AND lh.company_id = :companyId
            JOIN scm_inv_service.item item ON item.id = lh.item_id
            JOIN scm_inv_service.site site ON site.id = lh.site_id
            JOIN scm_inv_service.warehouse warehouse ON warehouse.id = lh.warehouse_id
            WHERE ih.company_id = :companyId
              AND ih.status = 1
              AND ih.transaction = 'GR'
            """, nativeQuery = true)
    List<InvHeaderResponse> loadLotSplit(@Param("companyId") Long companyId);

    // dieu_chuyen_gop
    @Deprecated(forRemoval = true)
    @Query(value = """
            SELECT
                item.id AS itemId,
                ih.code             AS transactionCode,
                ih.document_no      AS documentNo,
                lh.trans_date       AS transDate,
                lot.id AS lotId,
                site.id AS siteId,
                warehouse.id AS warehouseId,
                it.credit          AS credit,
                it.debit            AS debit,
                CASE
                    WHEN lh.action = 'MERGE' AND lh.command = 'DECREASE' THEN lh.quantity
                    WHEN lh.action = 'MERGE' AND lh.command = 'INCREASE' THEN lh.quantity
                END AS quantity,
                COALESCE(lh.unit_cost, 0) AS unitCost,
                CASE
                    WHEN lh.action = 'MERGE' AND lh.command = 'DECREASE' THEN lh.total_amount
                    WHEN lh.action = 'MERGE' AND lh.command = 'INCREASE' THEN lh.total_amount
                END AS totalAmount,
                CASE
                    WHEN lh.action = 'MERGE' AND lh.command = 'DECREASE' THEN 'Gộp lô giảm'
                    WHEN lh.action = 'MERGE' AND lh.command = 'INCREASE' THEN 'Gộp lô tăng'
                END AS transactionType,
                ih.canceled,
                ih.ref_code AS refCode,
                ih.ref_type AS refType
            FROM scm_inv_service.inv_header ih
            JOIN scm_inv_service.inv_transaction it
                ON ih.id = it.inv_header_id
                AND it.company_id = :companyId
            INNER JOIN scm_inv_service.lot_master lot
                ON ih.id = lot.inv_header_id
                AND lot.company_id = :companyId
            INNER JOIN scm_inv_service.lot_history lh
                ON lot.id = lh.lot_id
                AND lot.item_id = lh.item_id
                AND lh.action = 'MERGE'
                AND lh.company_id = :companyId
            JOIN scm_inv_service.item item ON item.id = lh.item_id
            JOIN scm_inv_service.site site ON site.id = lh.site_id
            JOIN scm_inv_service.warehouse warehouse ON warehouse.id = lh.warehouse_id
            WHERE ih.company_id = :companyId
              AND ih.status = 1
            """, nativeQuery = true)
    List<InvHeaderResponse> loadTransferMerge(@Param("companyId") Long companyId);

    // điều chỉnh kiểm kê 2
    /**
     * @deprecated Query for legacy reports scheduled for removal.
     */
    @Deprecated(forRemoval = true)
    @Query(value = """
            SELECT
                item.id AS itemId,
                ih.code             AS transactionCode,
                ih.document_no      AS documentNo,
                ih.trans_date       AS transDate,
                lot.id AS lotId,
                site.id AS siteId,
                warehouse.id AS warehouseId,
                CASE
                    WHEN ih.transaction = 'ADJ-IN' THEN lt.quantity
                    WHEN ih.transaction = 'ADJ-OUT' THEN lt.quantity
                END AS quantity,
                COALESCE(lt.unit_cost, 0) AS unitCost,
                CASE
                    WHEN ih.transaction = 'ADJ-IN' THEN (lt.quantity * lt.unit_cost)
                    WHEN ih.transaction = 'ADJ-OUT' THEN (lt.quantity * lt.unit_cost)
                END AS totalAmount,
                CASE
                    WHEN ih.transaction = 'ADJ-IN' THEN 'Điều chỉnh tăng'
                    WHEN ih.transaction = 'ADJ-OUT' THEN 'Điều chỉnh giảm'
                END AS transactionType,
                ih.canceled,
                ih.ref_code AS refCode,
                ih.ref_type AS refType
            FROM scm_inv_service.inv_header ih
            INNER JOIN scm_inv_service.inv_audit ia
                ON ih.ref_code = ia.code
            INNER JOIN scm_inv_service.lot_transaction lt
                ON ih.id = lt.inv_header_id
                AND lt.company_id = :companyId
            JOIN scm_inv_service.item item ON item.id = lt.item_id
            LEFT JOIN scm_inv_service.lot_master lot ON lot.id = lt.lot_id
            JOIN scm_inv_service.site site ON site.id = lt.site_id
            JOIN scm_inv_service.warehouse warehouse ON warehouse.id = lt.warehouse_id
            WHERE ih.company_id = :companyId
              AND ih.status = 1
              AND ih.transaction IN ('ADJ-IN','ADJ-OUT')
            """, nativeQuery = true)
    List<InvHeaderResponse> loadStockTakeAdjustments(@Param("companyId") Long companyId);

    // 1. NHẬP KHO (GR) 2
    /**
     * @deprecated Query for legacy reports scheduled for removal.
     */
    @Deprecated(forRemoval = true)
    @Query(value = """
                SELECT
                    item.code,
                    ih.code,
                    ih.document_no,
                    ih.trans_date,
                    lot.code,
                    site.code,
                    warehouse.code,
                    CASE
                      WHEN lh."action" = 'GR' THEN
                      CASE
                          WHEN lh.command = 'DECREASE' THEN -lh.quantity
                          ELSE lh.quantity
                      END
                    END AS quantity,
                    lh.unit_cost,
                    CASE
                      WHEN lh."action" = 'GR' THEN
                      CASE
                          WHEN lh.command = 'DECREASE' THEN -lh.total_amount
                          ELSE lh.total_amount
                      END
                    END AS thanh_tien,
                    'Nhập hàng',
                    it.credit,
                    it.debit,
                    ih.canceled,
                    ih.ref_code,
                    ih.ref_type
                FROM scm_inv_service.inv_header ih
                JOIN scm_inv_service.inv_transaction it
                    ON ih.id = it.inv_header_id
                    AND it.company_id = :cid
                LEFT JOIN scm_inv_service.lot_history lh
                    ON lh.inv_header_id = ih.id
                    AND lh.item_id = it.item_id
                    AND lh.lot_id = it.lot_id
                    AND lh.action = 'GR'
                    AND lh.company_id = :cid
                JOIN scm_inv_service.item item ON item.id = it.item_id
                LEFT JOIN scm_inv_service.lot_master lot ON lot.id = it.lot_id
                JOIN scm_inv_service.site site ON site.id = it.site_id
                JOIN scm_inv_service.warehouse warehouse ON warehouse.id = it.warehouse_id
                WHERE ih.company_id = :cid
                    AND ih.status = 1
                    AND ih.transaction = 'GR'
            """, nativeQuery = true)
    List<Object[]> inbound(@Param("cid") Long cid);

    // 2. XUẤT KHO tb 2
    /**
     * @deprecated Query for legacy reports scheduled for removal.
     */
    @Deprecated(forRemoval = true)
    @Query(value = """
                SELECT
                    i.code,
                    ih.code,
                    ih.document_no,
                    ih.trans_date,
                    lot.code,
                    site.code,
                    warehouse.code,
                    CASE
                      WHEN lth."action" = 'GI' THEN
                          CASE
                          WHEN lth.command = 'DECREASE' THEN -lt.quantity
                          WHEN lth.command = 'INCREASE' THEN lt.quantity
                          END
                      END AS quantity,
                      lh.average_cost,
                      CASE
                      WHEN lth."action" = 'GI' THEN
                          CASE
                            WHEN lth.command = 'DECREASE' THEN -(lt.quantity * lh.average_cost)
                            WHEN lth.command = 'INCREASE' THEN  (lt.quantity * lh.average_cost)
                          END
                      END AS thanh_tien,
                    'Xuất hàng',
                    it.credit,
                    it.debit,
                    ih.canceled,
                    ih.ref_code,
                    ih.ref_type
                FROM scm_inv_service.inv_header ih
                JOIN scm_inv_service.inv_transaction it
                    ON ih.id = it.inv_header_id
                    AND it.company_id = :cid
                LEFT JOIN scm_inv_service.lot_transaction lt
                    ON it.id = lt.inv_transaction_id
                    AND lt.company_id = :cid
                JOIN scm_inv_service.item i
                    ON i.id = it.item_id
                    AND i.pricing_method = 'MOVING_AVERAGE'
                    AND i.company_id     = :cid
                LEFT JOIN scm_inv_service.lot_history lth
                    ON lth.inv_header_id = ih.id
                    AND lth.item_id = it.item_id
                    AND lth.lot_id = lt.lot_id
                    AND lth."action" = 'GI'
                    AND lth.company_id = :cid
                LEFT JOIN LATERAL (
                    SELECT ish.average_cost
                    FROM scm_inv_service.item_site_history ish
                    WHERE ish.item_id = it.item_id
                      AND ish.company_id = :cid
                      AND ish.inv_header_id = ih.id
                    ORDER BY ish.create_date DESC
                    LIMIT 1
                ) lh ON true
                LEFT JOIN scm_inv_service.lot_master lot ON lot.id = lt.lot_id
                JOIN scm_inv_service.site site ON site.id = lt.site_id
                JOIN scm_inv_service.warehouse warehouse ON warehouse.id = lt.warehouse_id
                WHERE ih.company_id = :cid
                  AND ih.status      = 1
                  AND ih.transaction = 'GI'
            """, nativeQuery = true)
    List<Object[]> outboundAvg(@Param("cid") Long cid);

    // 3. XUẤT KHO KHÁC
    /**
     * @deprecated Query for legacy reports scheduled for removal.
     */
    @Deprecated(forRemoval = true)
    @Query(value = """
                SELECT
                    i.code,
                    ih.code,
                    ih.document_no,
                    ih.trans_date,
                    lot.code,
                    site.code,
                    warehouse.code,
                    CASE
                       WHEN ih."transaction" = 'GI' THEN
                            CASE
                                    WHEN lth.command = 'DECREASE' THEN -lt.quantity
                                    WHEN lth.command = 'INCREASE' THEN lt.quantity
                            END
                    END AS quantity,

                    lh.unit_cost,

                    CASE
                        WHEN ih."transaction" = 'GI' THEN
                            CASE
                                    WHEN lth.command = 'DECREASE' THEN -(lt.quantity * lh.unit_cost)
                                    WHEN lth.command = 'INCREASE' THEN  (lt.quantity * lh.unit_cost)
                            END
                    END AS thanh_tien,
                    'Xuất hàng',
                    it.credit,
                    it.debit,
                    ih.canceled,
                    ih.ref_code,
                    ih.ref_type
                FROM scm_inv_service.inv_header ih
                JOIN scm_inv_service.inv_transaction it
                    ON ih.id = it.inv_header_id
                    AND it.company_id = :cid
                LEFT JOIN scm_inv_service.lot_transaction lt
                    ON it.id = lt.inv_transaction_id
                    AND lt.company_id = :cid
                JOIN scm_inv_service.item i
                    ON i.id = it.item_id
                    AND i.pricing_method <> 'MOVING_AVERAGE'
                    AND i.company_id     = :cid
                JOIN scm_inv_service.lot_history lth
                    ON lth.inv_header_id = ih.id
                    AND lth.item_id = it.item_id
                    AND lth."action" = 'GI'
                    AND lth.company_id = :cid
                LEFT JOIN LATERAL (
                    SELECT lh1.unit_cost
                    FROM scm_inv_service.lot_history lh1
                    WHERE lh1.lot_id = it.lot_id
                      AND lh1.item_id = it.item_id
                      AND lh1.trans_date   <= ih.trans_date
                      AND lh1.company_id   = :cid
                    ORDER BY lh1.trans_date DESC
                    LIMIT 1
                ) lh ON true
                LEFT JOIN scm_inv_service.lot_master lot ON lot.id = lt.lot_id
                JOIN scm_inv_service.site site ON site.id = lt.site_id
                JOIN scm_inv_service.warehouse warehouse ON warehouse.id = lt.warehouse_id
                WHERE ih.company_id = :cid
                  AND ih.status      = 1
                  AND ih.transaction = 'GI'
            """, nativeQuery = true)
    List<Object[]> outboundOther(@Param("cid") Long cid);

    // 4. ĐIỀU CHỈNH THƯỜNG 2
    /**
     * @deprecated Query for legacy reports scheduled for removal.
     */
    @Deprecated(forRemoval = true)
    @Query(value = """
                SELECT
                    item.code,
                    ih.code,
                    ih.document_no,
                    ih.trans_date,
                    lot.code,
                    site.code,
                    warehouse.code,
                    COALESCE(lt.quantity,     0),
                    COALESCE(it.unit_cost,    0),
                    COALESCE(it.total_amount, 0),
                    CASE WHEN ih.transaction = 'ADJ-IN' THEN 'Điều chỉnh tăng' ELSE 'Điều chỉnh giảm' END,
                    NULL,
                    NULL,
                    ih.canceled,
                    ih.ref_code,
                    ih.ref_type
                FROM scm_inv_service.inv_header ih
                JOIN scm_inv_service.inv_transaction it
                    ON ih.id = it.inv_header_id
                    AND it.company_id = :cid
                LEFT JOIN scm_inv_service.lot_transaction lt
                    ON it.id = lt.inv_transaction_id
                    AND lt.company_id = :cid
                JOIN scm_inv_service.item item ON item.id = it.item_id
                LEFT JOIN scm_inv_service.lot_master lot ON lot.id = lt.lot_id
                JOIN scm_inv_service.site site ON site.id = lt.site_id
                JOIN scm_inv_service.warehouse warehouse ON warehouse.id = lt.warehouse_id
                WHERE ih.company_id = :cid
                  AND ih.status      = 1
                  AND ih.transaction IN ('ADJ-IN', 'ADJ-OUT')
                -- ĐÃ XÓA NOT EXISTS
            """, nativeQuery = true)
    List<Object[]> adjustment(@Param("cid") Long cid);

    // 5. ĐIỀU CHUYỂN TRANSFER 2
    /**
     * @deprecated Query for legacy reports scheduled for removal.
     */
    @Deprecated(forRemoval = true)
    @Query(value = """
                SELECT
                    item.code,
                    ih.code,
                    ih.document_no,
                    ih.trans_date,
                    lot.code,
                    site.code,
                    warehouse.code,
                    COALESCE(lt.quantity,  0),
                    COALESCE(lt.unit_cost, 0),
                    COALESCE(lt.quantity, 0) * COALESCE(lt.unit_cost, 0),
                    CASE WHEN UPPER(lt.ref_type) = 'SOURCE' THEN 'Điều chuyển từ' ELSE 'Điều chuyển đến' END,
                    NULL,
                    NULL,
                    ih.canceled,
                    ih.ref_code,
                    ih.ref_type
                FROM scm_inv_service.inv_header ih
                JOIN scm_inv_service.lot_transaction lt
                    ON lt.inv_header_id = ih.id
                    AND lt.company_id   = :cid
                    AND lt.status <> 0
                JOIN scm_inv_service.item item ON item.id = lt.item_id AND item.company_id = ih.company_id
                LEFT JOIN scm_inv_service.lot_master lot ON lot.id = lt.lot_id AND lot.company_id = ih.company_id
                JOIN scm_inv_service.site site ON site.id = lt.site_id AND site.company_id = ih.company_id
                JOIN scm_inv_service.warehouse warehouse ON warehouse.id = lt.warehouse_id AND warehouse.company_id = ih.company_id
                WHERE ih.company_id = :cid
                  AND ih.status      = 1
                  AND ih.transaction = 'TRANSFER'
            """, nativeQuery = true)
    List<Object[]> transfer(@Param("cid") Long cid);

    // 6. TÁCH LÔ (SPLIT) 2
    /**
     * @deprecated Query for legacy reports scheduled for removal.
     */
    @Deprecated(forRemoval = true)
    @Query(value = """
                SELECT
                    item.code,
                    ih.code,
                    ih.document_no,
                    lh.trans_date,
                    lot.code,
                    site.code,
                    warehouse.code,
                    COALESCE(lh.quantity,     0),
                    COALESCE(lh.unit_cost,    0),
                    COALESCE(lh.total_amount, 0),
                    CASE WHEN lh.command = 'DECREASE' THEN 'Tách lô giảm' ELSE 'Lô tách mới' END,
                    NULL,
                    NULL,
                    ih.canceled,
                    ih.ref_code,
                    ih.ref_type
                FROM scm_inv_service.inv_header ih
                JOIN scm_inv_service.lot_master lot
                    ON ih.id = lot.inv_header_id
                    AND lot.company_id = :cid
                JOIN scm_inv_service.lot_history lh
                    ON lot.id = lh.lot_id
                    AND lot.item_id = lh.item_id
                    AND lh.action  = 'SPLIT'
                    AND lh.company_id = :cid
                JOIN scm_inv_service.item item ON item.id = lh.item_id
                JOIN scm_inv_service.site site ON site.id = lh.site_id
                JOIN scm_inv_service.warehouse warehouse ON warehouse.id = lh.warehouse_id
                WHERE ih.company_id = :cid
                  AND ih.status      = 1
                  AND ih.transaction = 'GR'
            """, nativeQuery = true)
    List<Object[]> splitLot(@Param("cid") Long cid);

    // 7. ĐIỀU CHỈNH KIỂM KÊ 2
    /**
     * @deprecated Query for legacy reports scheduled for removal.
     */
    @Deprecated(forRemoval = true)
    @Query(value = """
                SELECT
                    item.code,
                    ih.code,
                    ih.document_no,
                    ih.trans_date,
                    lot.code,
                    site.code,
                    warehouse.code,
                    COALESCE(lt.quantity,  0),
                    COALESCE(lt.unit_cost, 0),
                    COALESCE(lt.quantity, 0) * COALESCE(lt.unit_cost, 0),
                    CASE WHEN ih.transaction = 'ADJ-IN' THEN 'Điều chỉnh tăng' ELSE 'Điều chỉnh giảm' END,
                    NULL,
                    NULL,
                    ih.canceled,
                    ih.ref_code,
                    ih.ref_type
                FROM scm_inv_service.inv_header ih
                INNER JOIN scm_inv_service.inv_audit ia
                    ON ih.ref_code = ia.code
                INNER JOIN scm_inv_service.lot_transaction lt
                    ON ih.id = lt.inv_header_id
                    AND lt.company_id = :cid
                JOIN scm_inv_service.item item ON item.id = lt.item_id
                LEFT JOIN scm_inv_service.lot_master lot ON lot.id = lt.lot_id
                JOIN scm_inv_service.site site ON site.id = lt.site_id
                JOIN scm_inv_service.warehouse warehouse ON warehouse.id = lt.warehouse_id
                WHERE ih.company_id = :cid
                  AND ih.status      = 1
                  AND ih.transaction IN ('ADJ-IN', 'ADJ-OUT')
            """, nativeQuery = true)
    List<Object[]> stockTakeAdjust(@Param("cid") Long cid);

    // 8. GỘP LÔ (MERGE) 2
    /**
     * @deprecated Query for legacy reports scheduled for removal.
     */
    @Deprecated(forRemoval = true)
    @Query(value = """
                SELECT
                    item.code,
                    ih.code,
                    ih.document_no,
                    lh.trans_date,
                    lot.code,
                    site.code,
                    warehouse.code,
                    COALESCE(lh.quantity,     0),
                    COALESCE(lh.unit_cost,    0),
                    COALESCE(lh.total_amount, 0),
                    CASE WHEN lh.command = 'DECREASE' THEN 'Gộp lô giảm' ELSE 'Gộp lô tăng' END,
                    NULL,
                    NULL,
                    ih.canceled,
                    ih.ref_code,
                    ih.ref_type
                FROM scm_inv_service.inv_header ih
                JOIN scm_inv_service.lot_master lot
                    ON ih.id = lot.inv_header_id
                    AND lot.company_id = :cid
                JOIN scm_inv_service.lot_history lh
                    ON lot.id = lh.lot_id
                    AND lot.item_id = lh.item_id
                    AND lh.action  = 'MERGE'
                    AND lh.company_id = :cid
                JOIN scm_inv_service.item item ON item.id = lh.item_id
                JOIN scm_inv_service.site site ON site.id = lh.site_id
                JOIN scm_inv_service.warehouse warehouse ON warehouse.id = lh.warehouse_id
                WHERE ih.company_id = :cid
                  AND ih.status      = 1
            """, nativeQuery = true)
    List<Object[]> mergeLot(@Param("cid") Long cid);


    // 2. Xuất kho – mặt hàng tính giá trung bình (AVERAGE) – thêm dấu âm
    /**
     * @deprecated Query for legacy reports scheduled for removal.
     */
    @Deprecated(forRemoval = true)
    @Query(value = """
            SELECT
                i2.id AS itemId,
                ih.code             AS transactionCode,
                ih.document_no      AS documentNo,
                ih.trans_date       AS transDate,
                lot.id AS lotId,
                site.id AS siteId,
                warehouse.id AS warehouseId,
                CASE
                    WHEN lth."action" = 'GI' THEN
                        CASE
                            WHEN lth.command = 'DECREASE' THEN -lt.quantity
                            WHEN lth.command = 'INCREASE' THEN lt.quantity
                        END
                    END AS quantity,
                lh.average_cost     AS averageCost,
                lh.average_cost     AS unitCost,
                CASE
                    WHEN lth."action" = 'GI' THEN
                        CASE
                            WHEN lth.command = 'DECREASE' THEN -(lt.quantity * lh.average_cost)
                            WHEN lth.command = 'INCREASE' THEN  (lt.quantity * lh.average_cost)
                        END
                    END AS totalAmount,
                'Xuất hàng' AS transactionType,
                ih.canceled,
                ih.ref_code AS refCode,
                ih.ref_type AS refType
            FROM scm_inv_service.inv_header ih
            JOIN scm_inv_service.inv_transaction it
            ON ih.id = it.inv_header_id AND it.company_id = :companyId
            LEFT JOIN scm_inv_service.lot_transaction lt
            ON it.id = lt.inv_transaction_id AND lt.company_id = :companyId
            JOIN scm_inv_service.item i2
            ON i2.id = it.item_id AND i2.pricing_method = 'MOVING_AVERAGE' AND i2.company_id = :companyId
            JOIN scm_inv_service.lot_history lth
                            ON lth.inv_header_id = ih.id
                            AND lth.item_id = it.item_id
                            AND lth."action" = 'GI'
                            AND lth.company_id = :companyId
            LEFT JOIN LATERAL (
            SELECT ish.average_cost
            FROM scm_inv_service.item_site_history ish
            WHERE ish.item_id = it.item_id
                AND ish.company_id = :companyId
                AND ish.inv_header_id = ih.id
            ORDER BY ish.create_date DESC
            LIMIT 1
            ) lh ON true
            LEFT JOIN scm_inv_service.lot_master lot ON lot.id = lt.lot_id
            JOIN scm_inv_service.site site ON site.id = lt.site_id
            JOIN scm_inv_service.warehouse warehouse ON warehouse.id = lt.warehouse_id
            WHERE ih.company_id = :companyId
            AND ih.status = 1
            AND ih.transaction = 'GI'
            """, nativeQuery = true)
    List<InvHeaderResponse> loadOutboundAlertS(@Param("companyId") Long companyId);

    // 3. Xuất kho – mặt hàng không tính giá trung bình (FIFO, LIFO,...) – thêm dấu âm
    /**
     * @deprecated Query for legacy reports scheduled for removal.
     */
    @Deprecated(forRemoval = true)
    @Query(value = """
            SELECT
                i2.id AS itemId,
                ih.code             AS transactionCode,
                ih.document_no      AS documentNo,
                ih.trans_date       AS transDate,
                lot.id AS lotId,
                site.id AS siteId,
                warehouse.id AS warehouseId,
                CASE
                    WHEN ih."transaction" = 'GI' THEN
                        CASE
                            WHEN lth.command = 'DECREASE' THEN -lt.quantity
                            WHEN lth.command = 'INCREASE' THEN lt.quantity
                        END
                    END AS quantity,
                lh.unit_cost AS unitCost,
                CASE
                    WHEN ih."transaction" = 'GI' THEN
                        CASE
                            WHEN lth.command = 'DECREASE' THEN -(lt.quantity * lh.unit_cost)
                            WHEN lth.command = 'INCREASE' THEN  (lt.quantity * lh.unit_cost)
                        END
                    END AS totalAmount,
                'Xuất hàng' AS transactionType,
                ih.canceled,
                ih.ref_code AS refCode,
                ih.ref_type AS refType
            FROM scm_inv_service.inv_header ih
            JOIN scm_inv_service.inv_transaction it
            ON ih.id = it.inv_header_id AND it.company_id = :companyId
            LEFT JOIN scm_inv_service.lot_transaction lt
            ON it.id = lt.inv_transaction_id AND lt.company_id = :companyId
            JOIN scm_inv_service.item i2
            ON i2.id = it.item_id AND i2.pricing_method <> 'MOVING_AVERAGE' AND i2.company_id = :companyId
            JOIN scm_inv_service.lot_history lth
                ON lth.inv_header_id = ih.id
                AND lth.item_id = it.item_id
                AND lth."action" = 'GI'
                AND lth.company_id = :companyId
            -- FIX: dùng lt.lot_id (lot_transaction) thay vì it.lot_id (inv_transaction).
            -- Với FIFO/AVG, inv_transaction.lot_id luôn NULL vì 1 phiếu xuất có thể trải qua nhiều lô
            -- → LATERAL WHERE lot_id = NULL không trả về gì → unit_cost = NULL → hiển thị 0.
            -- lot_transaction.lot_id luôn có giá trị đúng cho từng lô được xuất,
            -- và LATERAL chạy theo từng row của lt nên mỗi lô lấy đúng unit_cost của lô đó.
            LEFT JOIN LATERAL (
            SELECT lh1.unit_cost
            FROM scm_inv_service.lot_history lh1
            WHERE lh1.lot_id = lt.lot_id
            AND lh1.item_id = it.item_id
            AND lh1.trans_date <= ih.trans_date
            AND lh1.company_id = :companyId
            ORDER BY lh1.trans_date DESC
            LIMIT 1
            ) lh ON true
            LEFT JOIN scm_inv_service.lot_master lot ON lot.id = lt.lot_id
            JOIN scm_inv_service.site site ON site.id = lt.site_id
            JOIN scm_inv_service.warehouse warehouse ON warehouse.id = lt.warehouse_id
            WHERE ih.company_id = :companyId
            AND ih.status = 1
            AND ih.transaction = 'GI'
            """, nativeQuery = true)
    List<InvHeaderResponse> loadOtherOutboundS(@Param("companyId") Long companyId);

    // 4. Điều chỉnh – thêm dấu âm cho trường hợp ADJ-OUT
    /**
     * @deprecated Query for legacy reports scheduled for removal.
     */
    @Deprecated(forRemoval = true)
    @Query(value = """
            SELECT
                item.id AS itemId,
                ih.code             AS transactionCode,
                ih.document_no      AS documentNo,
                ih.trans_date       AS transDate,
                lot.id AS lotId,
                site.id AS siteId,
                warehouse.id AS warehouseId,
                CASE
                    WHEN ih.transaction = 'ADJ-IN' THEN lt.quantity
                    WHEN ih.transaction = 'ADJ-OUT' THEN -lt.quantity
                END AS quantity,
                it.unit_cost AS unitCost,
                CASE
                    WHEN ih.transaction = 'ADJ-IN' THEN it.total_amount
                    WHEN ih.transaction = 'ADJ-OUT' THEN -it.total_amount
                END AS totalAmount,
                CASE
                    WHEN ih.transaction = 'ADJ-IN' THEN 'Điều chỉnh tăng'
                    WHEN ih.transaction = 'ADJ-OUT' THEN 'Điều chỉnh giảm'
                END AS transactionType,
                ih.canceled,
                ih.ref_code AS refCode,
                ih.ref_type AS refType
            FROM scm_inv_service.inv_header ih
            JOIN scm_inv_service.inv_transaction it
            ON ih.id = it.inv_header_id AND it.company_id = :companyId
            LEFT JOIN scm_inv_service.lot_transaction lt
            ON it.id = lt.inv_transaction_id AND lt.company_id = :companyId
            JOIN scm_inv_service.item item ON item.id = it.item_id
            LEFT JOIN scm_inv_service.lot_master lot ON lot.id = lt.lot_id
            JOIN scm_inv_service.site site ON site.id = lt.site_id
            JOIN scm_inv_service.warehouse warehouse ON warehouse.id = lt.warehouse_id
            WHERE ih.company_id = :companyId
            AND ih.status = 1
            AND ih.transaction IN ('ADJ-IN','ADJ-OUT')
            """, nativeQuery = true)
    List<InvHeaderResponse> loadAdjustmentS(@Param("companyId") Long companyId);

    // 5. Điều chỉnh kiểm kê – KHÔNG dấu âm (giống CTE dieu_chinh_kk)
    /**
     * @deprecated Query for legacy reports scheduled for removal.
     */
    @Deprecated(forRemoval = true)
    @Query(value = """
            SELECT
                item.id AS itemId,
                ih.code             AS transactionCode,
                ih.document_no      AS documentNo,
                ih.trans_date       AS transDate,
                lot.id AS lotId,
                site.id AS siteId,
                warehouse.id AS warehouseId,
                lt.quantity         AS quantity,
                lt.unit_cost        AS unitCost,
                (lt.quantity * lt.unit_cost) AS totalAmount,
                CASE
                    WHEN ih.transaction = 'ADJ-IN' THEN 'Điều chỉnh tăng'
                    WHEN ih.transaction = 'ADJ-OUT' THEN 'Điều chỉnh giảm'
                END AS transactionType,
                ih.canceled,
                ih.ref_code AS refCode,
                ih.ref_type AS refType
            FROM scm_inv_service.inv_header ih
            INNER JOIN scm_inv_service.inv_audit ia ON ih.ref_code = ia.code
            INNER JOIN scm_inv_service.lot_transaction lt
            ON ih.id = lt.inv_header_id AND lt.company_id = :companyId
            JOIN scm_inv_service.item item ON item.id = lt.item_id
            LEFT JOIN scm_inv_service.lot_master lot ON lot.id = lt.lot_id
            JOIN scm_inv_service.site site ON site.id = lt.site_id
            JOIN scm_inv_service.warehouse warehouse ON warehouse.id = lt.warehouse_id
            WHERE ih.company_id = :companyId
            AND ih.status = 1
            AND ih.transaction IN ('ADJ-IN','ADJ-OUT')
            """, nativeQuery = true)
    List<InvHeaderResponse> loadStockTakeAdjustmentS(@Param("companyId") Long companyId);

    // 6. Điều chuyển – thêm dấu âm cho kho nguồn (source)
    /**
     * @deprecated Query for legacy reports scheduled for removal.
     */
    @Deprecated(forRemoval = true)
    @Query(value = """
            SELECT
                item.id AS itemId,
                ih.code             AS transactionCode,
                ih.document_no      AS documentNo,
                ih.trans_date       AS transDate,
                lot.id AS lotId,
                site.id AS siteId,
                warehouse.id AS warehouseId,
                CASE
                    WHEN UPPER(lt.ref_type) = 'SOURCE' THEN -lt.quantity
                    WHEN UPPER(lt.ref_type) = 'TARGET' THEN lt.quantity
                END AS quantity,
                lt.unit_cost AS unitCost,
                CASE
                    WHEN UPPER(lt.ref_type) = 'SOURCE' THEN -(lt.quantity * lt.unit_cost)
                    WHEN UPPER(lt.ref_type) = 'TARGET' THEN (lt.quantity * lt.unit_cost)
                END AS totalAmount,
                CASE
                    WHEN UPPER(lt.ref_type) = 'SOURCE' THEN 'Điều chuyển từ'
                    WHEN UPPER(lt.ref_type) = 'TARGET' THEN 'Điều chuyển đến'
                END AS transactionType,
                ih.canceled,
                ih.ref_code AS refCode,
                ih.ref_type AS refType
            FROM scm_inv_service.inv_header ih
            JOIN scm_inv_service.lot_transaction lt
              ON lt.inv_header_id = ih.id AND lt.company_id = ih.company_id AND lt.status <> 0
            JOIN scm_inv_service.item item ON item.id = lt.item_id AND item.company_id = ih.company_id
            LEFT JOIN scm_inv_service.lot_master lot ON lot.id = lt.lot_id AND lot.company_id = ih.company_id
            JOIN scm_inv_service.site site ON site.id = lt.site_id AND site.company_id = ih.company_id
            JOIN scm_inv_service.warehouse warehouse ON warehouse.id = lt.warehouse_id AND warehouse.company_id = ih.company_id
            WHERE ih.company_id = :companyId
            AND ih.status = 1
            AND ih.transaction = 'TRANSFER'
            """, nativeQuery = true)
    List<InvHeaderResponse> loadTransferS(@Param("companyId") Long companyId);

    // 7. Tách lô – thêm dấu âm cho lô giảm (DECREASE)
    /**
     * @deprecated Query for legacy reports scheduled for removal.
     */
    @Deprecated(forRemoval = true)
    @Query(value = """
            SELECT
                item.id AS itemId,
                ih.code             AS transactionCode,
                ih.document_no      AS documentNo,
                lh.trans_date       AS transDate,
                lot.id AS lotId,
                site.id AS siteId,
                warehouse.id AS warehouseId,
                CASE
                    WHEN lh.command = 'DECREASE' THEN -lh.quantity
                    WHEN lh.command = 'INCREASE' THEN lh.quantity
                END AS quantity,
                lh.unit_cost AS unitCost,
                CASE
                    WHEN lh.command = 'DECREASE' THEN -lh.total_amount
                    WHEN lh.command = 'INCREASE' THEN lh.total_amount
                END AS totalAmount,
                CASE
                    WHEN lh.command = 'DECREASE' THEN 'Tách lô giảm'
                    WHEN lh.command = 'INCREASE' THEN 'Lô tách mới'
                END AS transactionType,
                ih.canceled,
                ih.ref_code AS refCode,
                ih.ref_type AS refType
            FROM scm_inv_service.inv_header ih
            INNER JOIN scm_inv_service.lot_master lot
            ON ih.id = lot.inv_header_id AND lot.company_id = :companyId
            INNER JOIN scm_inv_service.lot_history lh
            ON lot.id = lh.lot_id AND lot.item_id = lh.item_id
            AND lh.action = 'SPLIT' AND lh.company_id = :companyId
            JOIN scm_inv_service.item item ON item.id = lh.item_id
            JOIN scm_inv_service.site site ON site.id = lh.site_id
            JOIN scm_inv_service.warehouse warehouse ON warehouse.id = lh.warehouse_id
            WHERE ih.company_id = :companyId
            AND ih.status = 1
            AND ih.transaction = 'GR'
            """, nativeQuery = true)
    List<InvHeaderResponse> loadLotSplitS(@Param("companyId") Long companyId);

    // 8. Gộp lô – thêm dấu âm cho lô giảm (DECREASE)
    /**
     * @deprecated Query for legacy reports scheduled for removal.
     */
    @Deprecated(forRemoval = true)
    @Query(value = """
            SELECT
                item.id AS itemId,
                ih.code             AS transactionCode,
                ih.document_no      AS documentNo,
                lh.trans_date       AS transDate,
                lot.id AS lotId,
                site.id AS siteId,
                warehouse.id AS warehouseId,
                CASE
                    WHEN lh.command = 'DECREASE' THEN -lh.quantity
                    WHEN lh.command = 'INCREASE' THEN lh.quantity
                END AS quantity,
                lh.unit_cost AS unitCost,
                CASE
                    WHEN lh.command = 'DECREASE' THEN -lh.total_amount
                    WHEN lh.command = 'INCREASE' THEN lh.total_amount
                END AS totalAmount,
                CASE
                    WHEN lh.command = 'DECREASE' THEN 'Gộp lô giảm'
                    WHEN lh.command = 'INCREASE' THEN 'Gộp lô tăng'
                END AS transactionType,
                ih.canceled,
                ih.ref_code AS refCode,
                ih.ref_type AS refType
            FROM scm_inv_service.inv_header ih
            INNER JOIN scm_inv_service.lot_master lot
            ON ih.id = lot.inv_header_id AND lot.company_id = :companyId
            INNER JOIN scm_inv_service.lot_history lh
            ON lot.id = lh.lot_id AND lot.item_id = lh.item_id
            AND lh.action = 'MERGE' AND lh.company_id = :companyId
            JOIN scm_inv_service.item item ON item.id = lh.item_id
            JOIN scm_inv_service.site site ON site.id = lh.site_id
            JOIN scm_inv_service.warehouse warehouse ON warehouse.id = lh.warehouse_id
            WHERE ih.company_id = :companyId
            AND ih.status = 1
            """, nativeQuery = true)
    List<InvHeaderResponse> loadTransferMergeS(@Param("companyId") Long companyId);

    // Nhập kho (GR)
    /**
     * @deprecated Query for legacy reports scheduled for removal.
     */
    @Deprecated(forRemoval = true)
    @Query(nativeQuery = true, value = """
            SELECT
                item.code,
                ih.code AS ma_gd,
                ih.document_no AS so_ct,
                ih.trans_date,
                lot.code,
                site.code,
                warehouse.code,
                location.code,
                CASE
                  WHEN lh."action" = 'GR' THEN
                  CASE
                      WHEN lh.command = 'DECREASE' THEN -lh.quantity
                      ELSE lh.quantity
                  END
                END AS quantity,
                lh.unit_cost,
                CASE
                  WHEN lh."action" = 'GR' THEN
                  CASE
                      WHEN lh.command = 'DECREASE' THEN -lh.total_amount
                      ELSE lh.total_amount
                  END
                END AS thanh_tien,
                CASE WHEN ih.transaction = 'GR' THEN 'Nhập hàng' END AS loai_gd
            FROM scm_inv_service.inv_header ih
            JOIN scm_inv_service.inv_transaction it ON ih.id = it.inv_header_id AND it.company_id = :companyId
            JOIN scm_inv_service.lot_master lot ON it.lot_id = lot.id AND lot.company_id = :companyId
            JOIN scm_inv_service.lot_history lh ON lot.id = lh.lot_id AND lot.item_id = lh.item_id AND lh.action = 'GR' AND lh.company_id = :companyId and lh.inv_header_id = ih.id
            JOIN scm_inv_service.item item ON item.id = it.item_id
            JOIN scm_inv_service.site site ON site.id = it.site_id
            JOIN scm_inv_service.warehouse warehouse ON warehouse.id = it.warehouse_id
            LEFT JOIN scm_inv_service.warehouse_location location ON location.id = lh.location_id
            WHERE ih.company_id = :companyId
              AND ih.status = 1
              AND ih.transaction = 'GR'
            """)
    List<Object[]> getGRTransactions(@Param("companyId") Long companyId);

    // Xuất kho theo phương pháp trung bình (GI - AVERAGE) + phương pháp khác (GI - không AVERAGE)
    /**
     * @deprecated Query for legacy reports scheduled for removal.
     */
    @Deprecated(forRemoval = true)
    @Query(nativeQuery = true,
            value = """

                            WITH base AS (
                        SELECT
                            i2.code,
                            ih.code AS ma_gd,
                            ih.document_no AS so_ct,
                            ih.trans_date,
                            lot.code,
                            site.code,
                            warehouse.code,
                            location.code,
                            i2.pricing_method,
                            lth.command,
                            lt.quantity,
                            it.item_id AS item_id,
                            lt.lot_id AS lot_id,
                            lt.site_id AS site_id,
                            lt.warehouse_id AS warehouse_id,
                            lt.location_id AS location_id,
                           \s
                            -- cost theo từng loại
                            CASE\s
                                WHEN i2.pricing_method = 'MOVING_AVERAGE' THEN ish.average_cost
                                ELSE lh1.unit_cost
                            END AS cost,

                            ROW_NUMBER() OVER (
                                PARTITION BY ih.id, it.item_id, lt.lot_id, lt.location_id
                                ORDER BY lth.create_date DESC
                            ) AS rn

                        FROM scm_inv_service.inv_header ih
                        JOIN scm_inv_service.inv_transaction it\s
                            ON ih.id = it.inv_header_id AND it.company_id = :companyId
                        LEFT JOIN scm_inv_service.lot_transaction lt\s
                            ON it.id = lt.inv_transaction_id AND lt.company_id = :companyId
                        JOIN scm_inv_service.item i2\s
                            ON i2.id = it.item_id AND i2.company_id = :companyId

                        -- lot_history chính (có thể gây duplicate)
                        JOIN scm_inv_service.lot_history lth
                            ON lth.inv_header_id = ih.id
                            AND lth.item_id = it.item_id
                            AND lth.action = 'GI'
                            AND lth.company_id = :companyId

                        -- average cost
                        LEFT JOIN LATERAL (
                            SELECT ish.average_cost
                            FROM scm_inv_service.item_site_history ish
                            WHERE ish.item_id = it.item_id
                              AND ish.inv_header_id = ih.id
                              AND ish.company_id = :companyId
                            ORDER BY ish.create_date DESC
                            LIMIT 1
                        ) ish ON true

                        -- unit cost
                        LEFT JOIN LATERAL (
                            SELECT lh1.unit_cost
                            FROM scm_inv_service.lot_history lh1
                            WHERE lh1.lot_id = it.lot_id
                              AND lh1.item_id = it.item_id
                              AND lh1.trans_date <= ih.trans_date
                              AND lh1.company_id = :companyId
                            ORDER BY lh1.trans_date DESC
                            LIMIT 1
                        ) lh1 ON true
                        LEFT JOIN scm_inv_service.lot_master lot ON lot.id = lt.lot_id
                        JOIN scm_inv_service.site site ON site.id = lt.site_id
                        JOIN scm_inv_service.warehouse warehouse ON warehouse.id = lt.warehouse_id
                        JOIN scm_inv_service.warehouse_location location ON location.id = lt.location_id

                        WHERE ih.company_id = :companyId
                          AND ih.status = 1
                          AND ih.transaction = 'GI'
                    )

                    SELECT
                        item_id,
                        ma_gd,
                        so_ct,
                        trans_date,
                        lot_id,
                        site_id,
                        warehouse_id,
                        location_id,

                        CASE
                            WHEN command = 'DECREASE' THEN -quantity
                            WHEN command = 'INCREASE' THEN quantity
                        END AS quantity,

                        cost,

                        CASE
                            WHEN command = 'DECREASE' THEN -(quantity * cost)
                            WHEN command = 'INCREASE' THEN  (quantity * cost)
                        END AS thanh_tien,

                        'Xuất hàng' AS loai_gd

                    FROM base
                    WHERE rn = 1;
                    """)
    List<Object[]> getGIAverageTransactions(@Param("companyId") Long companyId);

//    // Xuất kho các phương pháp khác (GI - không AVERAGE)
//    @Query(nativeQuery = true, value = """
//            SELECT
//                it.item_code,
//                ih.code AS ma_gd,
//                ih.document_no AS so_ct,
//                ih.trans_date,
//                lt.lot_code,
//                lt.site_code,
//                lt.warehouse_code,
//                lt.location_code,
//                CASE
//                   WHEN ih."transaction" = 'GI' THEN
//                        CASE
//                                WHEN lth.command = 'DECREASE' THEN -lt.quantity
//                                WHEN lth.command = 'INCREASE' THEN lt.quantity
//                        END
//                END AS quantity,
//
//                lh.unit_cost,
//
//                CASE
//                        WHEN ih."transaction" = 'GI' THEN
//                        CASE
//                                WHEN lth.command = 'DECREASE' THEN -(lt.quantity * lh.unit_cost)
//                                WHEN lth.command = 'INCREASE' THEN  (lt.quantity * lh.unit_cost)
//                        END
//                END AS thanh_tien,
//                CASE WHEN ih.transaction = 'GI' THEN 'Xuất hàng' END AS loai_gd
//            FROM scm_inv_service.inv_header ih
//            JOIN scm_inv_service.inv_transaction it ON ih.id = it.inv_header_id AND it.company_id = :companyId
//            LEFT JOIN scm_inv_service.lot_transaction lt ON it.id = lt.inv_transaction_id AND lt.company_id = :companyId
//            JOIN scm_inv_service.item i2 ON i2.code = it.item_code AND i2.pricing_method <> 'MOVING_AVERAGE' AND i2.company_id = :companyId
//            JOIN scm_inv_service.lot_history lth
//                ON lth.inv_header_id = ih.id
//                AND lth.item_code = it.item_code
//                AND lth."action" = 'GI'
//                AND lth.company_id = :companyId
//            LEFT JOIN LATERAL (
//                SELECT lh1.unit_cost
//                FROM scm_inv_service.lot_history lh1
//                WHERE lh1.lot_id = it.lot_id
//                  AND lh1.item_code = it.item_code
//                  AND lh1.trans_date <= ih.trans_date
//                  AND lh1.company_id = :companyId
//                ORDER BY lh1.trans_date DESC
//                LIMIT 1
//            ) lh ON true
//            WHERE ih.company_id = :companyId
//              AND ih.status = 1
//              AND ih.transaction = 'GI'
//            """)
//    List<Object[]> getGIOtherTransactions(@Param("companyId") Long companyId);

    // Điều chỉnh (ADJ-IN, ADJ-OUT) từ bảng inv_transaction
    @Deprecated(forRemoval = true)
    @Query(nativeQuery = true, value = """
            SELECT
                item.code,
                ih.code AS ma_gd,
                ih.document_no AS so_ct,
                ih.trans_date,
                lot.code,
                site.code,
                warehouse.code,
                location.code,
                CASE
                    WHEN ih.transaction = 'ADJ-IN' THEN lt.quantity
                    WHEN ih.transaction = 'ADJ-OUT' THEN lt.quantity
                END AS quantity,
                it.unit_cost AS unit_cost,
                CASE
                    WHEN ih.transaction = 'ADJ-IN' THEN it.total_amount
                    WHEN ih.transaction = 'ADJ-OUT' THEN it.total_amount
                END AS thanh_tien,
                CASE
                    WHEN ih.transaction = 'ADJ-IN' THEN 'Điều chỉnh tăng'
                    WHEN ih.transaction = 'ADJ-OUT' THEN 'Điều chỉnh giảm'
                END AS loai_gd
            FROM scm_inv_service.inv_header ih
            JOIN scm_inv_service.inv_transaction it ON ih.id = it.inv_header_id AND it.company_id = :companyId
            LEFT JOIN scm_inv_service.lot_transaction lt ON it.id = lt.inv_transaction_id AND lt.company_id = :companyId
            JOIN scm_inv_service.item item ON item.id = it.item_id
            LEFT JOIN scm_inv_service.lot_master lot ON lot.id = lt.lot_id
            JOIN scm_inv_service.site site ON site.id = lt.site_id
            JOIN scm_inv_service.warehouse warehouse ON warehouse.id = lt.warehouse_id
            LEFT JOIN scm_inv_service.warehouse_location location ON location.id = lt.location_id
            WHERE ih.company_id = :companyId
              AND ih.status = 1
              AND ih.transaction IN ('ADJ-IN', 'ADJ-OUT')
            """)
    List<Object[]> getAdjTransactions(@Param("companyId") Long companyId);

    // Điều chỉnh kiểm kê (ADJ-IN, ADJ-OUT) qua bảng inv_audit
    /**
     * @deprecated Query for legacy reports scheduled for removal.
     */
    @Deprecated(forRemoval = true)
    @Query(nativeQuery = true, value = """
            SELECT
                item.code,
                ih.code AS ma_gd,
                ih.document_no AS so_ct,
                ih.trans_date,
                lot.code,
                site.code,
                warehouse.code,
                location.code,
                CASE
                    WHEN ih.transaction = 'ADJ-IN' THEN lt.quantity
                    WHEN ih.transaction = 'ADJ-OUT' THEN lt.quantity
                END AS quantity,
                CASE
                    WHEN ih.transaction = 'ADJ-IN' THEN lt.unit_cost
                    WHEN ih.transaction = 'ADJ-OUT' THEN lt.unit_cost
                END AS unit_cost,
                CASE
                    WHEN ih.transaction = 'ADJ-IN' THEN (lt.quantity * lt.unit_cost)
                    WHEN ih.transaction = 'ADJ-OUT' THEN (lt.quantity * lt.unit_cost)
                END AS thanh_tien,
                CASE
                    WHEN ih.transaction = 'ADJ-IN' THEN 'Điều chỉnh tăng'
                    WHEN ih.transaction = 'ADJ-OUT' THEN 'Điều chỉnh giảm'
                END AS loai_gd
            FROM scm_inv_service.inv_header ih
            JOIN scm_inv_service.inv_audit ia ON ih.ref_code = ia.code
            JOIN scm_inv_service.lot_transaction lt ON ih.id = lt.inv_header_id AND lt.company_id = :companyId
            JOIN scm_inv_service.item item ON item.id = lt.item_id
            LEFT JOIN scm_inv_service.lot_master lot ON lot.id = lt.lot_id
            JOIN scm_inv_service.site site ON site.id = lt.site_id
            JOIN scm_inv_service.warehouse warehouse ON warehouse.id = lt.warehouse_id
            LEFT JOIN scm_inv_service.warehouse_location location ON location.id = lt.location_id
            WHERE ih.company_id = :companyId
              AND ih.status = 1
              AND ih.transaction IN ('ADJ-IN', 'ADJ-OUT')
            """)
    List<Object[]> getAdjAuditTransactions(@Param("companyId") Long companyId);

    // Điều chuyển kho TRANSFER
    /**
     * @deprecated Query for legacy reports scheduled for removal.
     */
    @Deprecated(forRemoval = true)
    @Query(nativeQuery = true, value = """
            SELECT
                item.code,
                ih.code AS ma_gd,
                ih.document_no AS so_ct,
                ih.trans_date,
                lot.code,
                site.code,
                warehouse.code,
                location.code,
                CASE
                    WHEN UPPER(lt.ref_type) = 'SOURCE' THEN lt.quantity
                    WHEN UPPER(lt.ref_type) = 'TARGET' THEN lt.quantity
                END AS quantity,
                lt.unit_cost AS unit_cost,
                CASE
                    WHEN UPPER(lt.ref_type) = 'SOURCE' THEN (lt.quantity * lt.unit_cost)
                    WHEN UPPER(lt.ref_type) = 'TARGET' THEN (lt.quantity * lt.unit_cost)
                END AS thanh_tien,
                CASE
                    WHEN UPPER(lt.ref_type) = 'SOURCE' THEN 'Điều chuyển từ'
                    WHEN UPPER(lt.ref_type) = 'TARGET' THEN 'Điều chuyển đến'
                END AS loai_gd
            FROM scm_inv_service.inv_header ih
            JOIN scm_inv_service.lot_transaction lt
              ON lt.inv_header_id = ih.id AND lt.company_id = ih.company_id AND lt.status <> 0
            JOIN scm_inv_service.item item ON item.id = lt.item_id AND item.company_id = ih.company_id
            LEFT JOIN scm_inv_service.lot_master lot ON lot.id = lt.lot_id AND lot.company_id = ih.company_id
            JOIN scm_inv_service.site site ON site.id = lt.site_id AND site.company_id = ih.company_id
            JOIN scm_inv_service.warehouse warehouse ON warehouse.id = lt.warehouse_id AND warehouse.company_id = ih.company_id
            LEFT JOIN scm_inv_service.warehouse_location location
              ON location.id = lt.location_id AND location.company_id = ih.company_id
            WHERE ih.company_id = :companyId
              AND ih.status = 1
              AND ih.transaction = 'TRANSFER'
            """)
    List<Object[]> getTransferTransactions(@Param("companyId") Long companyId);

    // Tách lô (SPLIT)
    /**
     * @deprecated Query for legacy reports scheduled for removal.
     */
    @Deprecated(forRemoval = true)
    @Query(nativeQuery = true, value = """
            SELECT
                item.code,
                ih.code AS ma_gd,
                ih.document_no AS so_ct,
                lh.trans_date,
                lot.code,
                site.code,
                warehouse.code,
                location.code,
                CASE
                    WHEN lh.action = 'SPLIT' AND lh.command = 'DECREASE' THEN lh.quantity
                    WHEN lh.action = 'SPLIT' AND lh.command = 'INCREASE' THEN lh.quantity
                END AS quantity,
                CASE
                    WHEN lh.action = 'SPLIT' AND lh.command = 'DECREASE' THEN lh.unit_cost
                    WHEN lh.action = 'SPLIT' AND lh.command = 'INCREASE' THEN lh.unit_cost
                END AS unit_cost,
                CASE
                    WHEN lh.action = 'SPLIT' AND lh.command = 'DECREASE' THEN lh.total_amount
                    WHEN lh.action = 'SPLIT' AND lh.command = 'INCREASE' THEN lh.total_amount
                END AS thanh_tien,
                CASE
                    WHEN lh.action = 'SPLIT' AND lh.command = 'DECREASE' THEN 'Tách lô giảm'
                    WHEN lh.action = 'SPLIT' AND lh.command = 'INCREASE' THEN 'Lô tách mới'
                END AS loai_gd
            FROM scm_inv_service.inv_header ih
            JOIN scm_inv_service.lot_master lot ON ih.id = lot.inv_header_id AND lot.company_id = :companyId
            JOIN scm_inv_service.lot_history lh ON lot.id = lh.lot_id AND lot.item_id = lh.item_id AND lh.action = 'SPLIT' AND lh.company_id = :companyId
            JOIN scm_inv_service.item item ON item.id = lh.item_id
            JOIN scm_inv_service.site site ON site.id = lh.site_id
            JOIN scm_inv_service.warehouse warehouse ON warehouse.id = lh.warehouse_id
            LEFT JOIN scm_inv_service.warehouse_location location ON location.id = lh.location_id
            WHERE ih.company_id = :companyId
              AND ih.status = 1
              AND ih.transaction = 'GR'
            """)
    List<Object[]> getSplitTransactions(@Param("companyId") Long companyId);

    // Gộp lô (MERGE)
    /**
     * @deprecated Query for legacy reports scheduled for removal.
     */
    @Deprecated(forRemoval = true)
    @Query(nativeQuery = true, value = """
            SELECT
                item.code,
                ih.code AS ma_gd,
                ih.document_no AS so_ct,
                lh.trans_date,
                lot.code,
                site.code,
                warehouse.code,
                location.code,
                CASE
                    WHEN lh.action = 'MERGE' AND lh.command = 'DECREASE' THEN lh.quantity
                    WHEN lh.action = 'MERGE' AND lh.command = 'INCREASE' THEN lh.quantity
                END AS quantity,
                CASE
                    WHEN lh.action = 'MERGE' AND lh.command = 'DECREASE' THEN lh.unit_cost
                    WHEN lh.action = 'MERGE' AND lh.command = 'INCREASE' THEN lh.unit_cost
                END AS unit_cost,
                CASE
                    WHEN lh.action = 'MERGE' AND lh.command = 'DECREASE' THEN lh.total_amount
                    WHEN lh.action = 'MERGE' AND lh.command = 'INCREASE' THEN lh.total_amount
                END AS thanh_tien,
                CASE
                    WHEN lh.action = 'MERGE' AND lh.command = 'DECREASE' THEN 'Gộp lô giảm'
                    WHEN lh.action = 'MERGE' AND lh.command = 'INCREASE' THEN 'Gộp lô tăng'
                END AS loai_gd
            FROM scm_inv_service.inv_header ih
            JOIN scm_inv_service.lot_master lot ON ih.id = lot.inv_header_id AND lot.company_id = :companyId
            JOIN scm_inv_service.lot_history lh ON lot.id = lh.lot_id AND lot.item_id = lh.item_id AND lh.action = 'MERGE' AND lh.company_id = :companyId
            JOIN scm_inv_service.item item ON item.id = lh.item_id
            JOIN scm_inv_service.site site ON site.id = lh.site_id
            JOIN scm_inv_service.warehouse warehouse ON warehouse.id = lh.warehouse_id
            LEFT JOIN scm_inv_service.warehouse_location location ON location.id = lh.location_id
            WHERE ih.company_id = :companyId
              AND ih.status = 1
              AND ih.transaction = 'GR'
            """)
    List<Object[]> getMergeTransactions(@Param("companyId") Long companyId); // 1. Nhập kho (GR)

    /**
     * @deprecated Query for legacy reports scheduled for removal.
     */
    @Deprecated(forRemoval = true)
    /** Item cần cấu hình MD cho cả nguồn transaction, transfer và split/merge trong kỳ. */
    @Query(value = """
            SELECT DISTINCT item_id FROM (
                SELECT it.item_id, ih.trans_date
                FROM {h-schema}inv_header ih
                JOIN {h-schema}inv_transaction it ON it.company_id = ih.company_id AND it.inv_header_id = ih.id
                WHERE ih.company_id = :#{#filter.companyId} AND ih.status = 1
                  AND ih.transaction IN ('GR', 'GI', 'ADJ-IN', 'ADJ-OUT')
                UNION
                SELECT lt.item_id, ih.trans_date
                FROM {h-schema}inv_header ih
                JOIN {h-schema}lot_transaction lt ON lt.company_id = ih.company_id AND lt.inv_header_id = ih.id
                WHERE ih.company_id = :#{#filter.companyId} AND ih.status = 1
                  AND ih.transaction IN ('GI', 'TRANSFER', 'ADJ-IN', 'ADJ-OUT')
                UNION
                SELECT lh.item_id, lh.trans_date
                FROM {h-schema}lot_master lot
                JOIN {h-schema}inv_header ih ON ih.company_id = lot.company_id AND ih.id = lot.inv_header_id
                JOIN {h-schema}lot_history lh ON lh.company_id = lot.company_id AND lh.lot_id = lot.id AND lh.item_id = lot.item_id
                WHERE ih.company_id = :#{#filter.companyId} AND ih.status = 1
                  AND lh.action IN ('SPLIT', 'MERGE')
                  AND (lh.action = 'MERGE' OR ih.transaction = 'GR')
            ) source
            WHERE item_id IS NOT NULL
              AND (:#{#filter.itemIdList == null || #filter.itemIdList.isEmpty()} = true OR item_id IN (:#{#filter.itemIdList}))
              AND (:#{#filter.startDate == null} = true OR trans_date >= :#{#filter.startDate})
              AND (:#{#filter.endDate == null} = true OR trans_date < :#{#filter.endDate})
            """, nativeQuery = true)
    Set<Long> findReportItemIds(@Param("filter") InvHeaderFilter filter);

    // Báo cáo V1 tiếp tục dùng query legacy theo phạm vi merge.
    @Deprecated(forRemoval = true)
    @Query(value = """
            SELECT
                item.code,
                ih.code AS ma_gd,
                ih.document_no AS so_ct,
                ih.trans_date,
                lot.code,
                site.code,
                warehouse.code,
                location.code,
                it.description,
                ih.create_by,
                CASE
                    WHEN lh."action" = 'GR' THEN
                        CASE
                            WHEN lh.command = 'DECREASE' THEN -lh.quantity
                            ELSE lh.quantity
                        END
                END AS quantity,
                lh.unit_cost,
                CASE
                    WHEN lh."action" = 'GR' THEN
                    CASE
                        WHEN lh.command = 'DECREASE' THEN -lh.total_amount
                        ELSE lh.total_amount
                    END
                END AS thanh_tien,
                'Nhập hàng' AS loai_gd,
                ih.canceled,
                ih.ref_code,
                ih.ref_type
            FROM scm_inv_service.inv_header ih
            JOIN scm_inv_service.inv_transaction it ON ih.id = it.inv_header_id AND it.company_id = :companyId
            JOIN scm_inv_service.lot_master lot ON it.lot_id = lot.id AND lot.company_id = :companyId
            JOIN scm_inv_service.item item ON item.id = it.item_id
            JOIN scm_inv_service.site site ON site.id = it.site_id
            JOIN scm_inv_service.warehouse warehouse ON warehouse.id = it.warehouse_id
            JOIN scm_inv_service.lot_history lh ON lot.id = lh.lot_id AND lot.item_id = lh.item_id AND lh.action = 'GR' AND lh.company_id = :companyId and lh.inv_header_id = ih.id
            LEFT JOIN scm_inv_service.warehouse_location location ON location.id = lh.location_id
            WHERE ih.company_id = :companyId
              AND ih.status = 1
              AND ih."transaction" = 'GR'
            """, nativeQuery = true)
    List<Object[]> Inbound(@Param("companyId") Long companyId);


    @Query(value = """
            WITH md_items AS (
                SELECT id, name, pricing_method
                FROM jsonb_to_recordset(CAST(:catalog AS jsonb))
                    AS item(id bigint, name varchar, pricing_method varchar)
            )
            SELECT
                it.item_id,
                ih.code AS ma_gd,
                ih.document_no AS so_ct,
                ih.trans_date,
                lot.code,
                it.site_id,
                it.warehouse_id,
                lh.location_id,
                it.description,
                ih.create_by,
                CASE
                    WHEN lh."action" = 'GR' THEN
                        CASE
                            WHEN lh.command = 'DECREASE' THEN -lh.quantity
                            ELSE lh.quantity
                        END
                END AS quantity,
                lh.unit_cost,
                CASE
                    WHEN lh."action" = 'GR' THEN
                    CASE
                        WHEN lh.command = 'DECREASE' THEN -lh.total_amount
                        ELSE lh.total_amount
                    END
                END AS thanh_tien,
                'Nhập hàng' AS loai_gd,
                ih.canceled,
                ih.ref_code,
                ih.ref_type
            FROM scm_inv_service.inv_header ih
            JOIN scm_inv_service.inv_transaction it ON ih.id = it.inv_header_id AND it.company_id = :companyId
            JOIN scm_inv_service.lot_master lot ON it.lot_id = lot.id AND lot.company_id = :companyId
            JOIN md_items item ON item.id = it.item_id
            JOIN scm_inv_service.lot_history lh ON lot.id = lh.lot_id AND lot.item_id = lh.item_id AND lh.action = 'GR' AND lh.company_id = :companyId and lh.inv_header_id = ih.id
            WHERE ih.company_id = :companyId
              AND ih.status = 1
              AND ih."transaction" = 'GR'
            """, nativeQuery = true)
    @Deprecated(forRemoval = true)
    List<Object[]> Inbound(@Param("companyId") Long companyId, @Param("catalog") String catalog);

    // 2. Xuất kho theo phương pháp trung bình (AVERAGE)
    /**
     * @deprecated Query for legacy reports scheduled for removal.
     */
    // Báo cáo V1 tiếp tục dùng query legacy theo phạm vi merge.
    @Deprecated(forRemoval = true)
    @Query(value = """
            SELECT
                i2.code,
                ih.code AS ma_gd,
                ih.document_no AS so_ct,
                ih.trans_date,
                lot.code,
                site.code,
                warehouse.code,
                location.code,
                it.description,
                ih.create_by,
                CASE
                    WHEN lth."action" = 'GI' THEN
                        CASE
                            WHEN lth.command = 'DECREASE' THEN -lt.quantity
                            WHEN lth.command = 'INCREASE' THEN lt.quantity
                        END
                END AS quantity,
                lh.average_cost,
                CASE
                    WHEN lth."action" = 'GI' THEN
                        CASE
                            WHEN lth.command = 'DECREASE' THEN -(lt.quantity * lh.average_cost)
                            WHEN lth.command = 'INCREASE' THEN  (lt.quantity * lh.average_cost)
                        END
                END AS thanh_tien,
                'Xuất hàng' AS loai_gd,
                ih.canceled,
                ih.ref_code,
                ih.ref_type
            FROM scm_inv_service.inv_header ih
            JOIN scm_inv_service.inv_transaction it ON ih.id = it.inv_header_id AND it.company_id = :companyId
            LEFT JOIN scm_inv_service.lot_transaction lt ON it.id = lt.inv_transaction_id AND lt.company_id = :companyId
            LEFT JOIN scm_inv_service.lot_master lot ON lot.id = lt.lot_id
            JOIN scm_inv_service.site site ON site.id = lt.site_id
            JOIN scm_inv_service.warehouse warehouse ON warehouse.id = lt.warehouse_id
            LEFT JOIN scm_inv_service.warehouse_location location ON location.id = lt.location_id
            JOIN scm_inv_service.item i2 ON i2.id = it.item_id AND i2.pricing_method = 'MOVING_AVERAGE' AND i2.company_id = :companyId
            JOIN scm_inv_service.lot_history lth
                        ON lth.inv_header_id = ih.id
                        AND lth.item_id = it.item_id
                        AND lth."action" = 'GI'
                        AND lth.company_id = :companyId
            LEFT JOIN LATERAL (
                SELECT ish.average_cost, ish.create_date
                FROM scm_inv_service.item_site_history ish
                INNER JOIN scm_inv_service.config c ON ish.company_id = c.company_id
                WHERE ish.item_id = it.item_id
                  AND (
                      (c.config::jsonb ->> 'type' = 'SITE' AND ish.site_id = it.site_id)
                      OR
                      (c.config::jsonb ->> 'type' = 'COMPANY' AND ish.site_id = 0)
                  )
                  AND ish.company_id = :companyId
                ORDER BY ish.create_date DESC
                LIMIT 1
            ) lh ON true
            WHERE ih.company_id = :companyId
              AND ih.status = 1
              AND ih.transaction = 'GI'
            """, nativeQuery = true)
    List<Object[]> loadOutboundAverage(@Param("companyId") Long companyId);


    @Query(value = """
            WITH md_items AS (
                SELECT id, name, pricing_method
                FROM jsonb_to_recordset(CAST(:catalog AS jsonb))
                    AS item(id bigint, name varchar, pricing_method varchar)
            )
            SELECT
                it.item_id,
                ih.code AS ma_gd,
                ih.document_no AS so_ct,
                ih.trans_date,
                lot.code,
                lt.site_id,
                lt.warehouse_id,
                lt.location_id,
                it.description,
                ih.create_by,
                CASE
                    WHEN lth."action" = 'GI' THEN
                        CASE
                            WHEN lth.command = 'DECREASE' THEN -lt.quantity
                            WHEN lth.command = 'INCREASE' THEN lt.quantity
                        END
                END AS quantity,
                lh.average_cost,
                CASE
                    WHEN lth."action" = 'GI' THEN
                        CASE
                            WHEN lth.command = 'DECREASE' THEN -(lt.quantity * lh.average_cost)
                            WHEN lth.command = 'INCREASE' THEN  (lt.quantity * lh.average_cost)
                        END
                END AS thanh_tien,
                'Xuất hàng' AS loai_gd,
                ih.canceled,
                ih.ref_code,
                ih.ref_type
            FROM scm_inv_service.inv_header ih
            JOIN scm_inv_service.inv_transaction it ON ih.id = it.inv_header_id AND it.company_id = :companyId
            LEFT JOIN scm_inv_service.lot_transaction lt ON it.id = lt.inv_transaction_id AND lt.company_id = :companyId
            LEFT JOIN scm_inv_service.lot_master lot ON lot.id = lt.lot_id
            JOIN md_items i2 ON i2.id = it.item_id AND i2.pricing_method = 'MOVING_AVERAGE'
            JOIN scm_inv_service.lot_history lth
                        ON lth.inv_header_id = ih.id
                        AND lth.item_id = it.item_id
                        AND lth."action" = 'GI'
                        AND lth.company_id = :companyId
            LEFT JOIN LATERAL (
                SELECT ish.average_cost, ish.create_date
                FROM scm_inv_service.item_site_history ish
                INNER JOIN scm_inv_service.config c ON ish.company_id = c.company_id
                WHERE ish.item_id = it.item_id
                  AND (
                      (c.config::jsonb ->> 'type' = 'SITE' AND ish.site_id = it.site_id)
                      OR
                      (c.config::jsonb ->> 'type' = 'COMPANY' AND ish.site_id = 0)
                  )
                  AND ish.company_id = :companyId
                ORDER BY ish.create_date DESC
                LIMIT 1
            ) lh ON true
            WHERE ih.company_id = :companyId
              AND ih.status = 1
              AND ih.transaction = 'GI'
            """, nativeQuery = true)
    List<Object[]> loadOutboundAverage(@Param("companyId") Long companyId, @Param("catalog") String catalog);

    // 3. Xuất kho khác (không AVERAGE)
    /**
     * @deprecated Query for legacy reports scheduled for removal.
     */
    // Báo cáo V1 tiếp tục dùng query legacy theo phạm vi merge.
    @Deprecated(forRemoval = true)
    @Query(value = """
            SELECT
                i2.code,
                ih.code AS ma_gd,
                ih.document_no AS so_ct,
                ih.trans_date,
                lot.code,
                site.code,
                warehouse.code,
                location.code,
                it.description,
                ih.create_by,
                CASE
                    WHEN ih."transaction" = 'GI' THEN
                        CASE
                            WHEN lth.command = 'DECREASE' THEN -lt.quantity
                            WHEN lth.command = 'INCREASE' THEN lt.quantity
                        END
                END AS quantity,
                lh.unit_cost,
                CASE
                    WHEN ih."transaction" = 'GI' THEN
                    CASE
                        WHEN lth.command = 'DECREASE' THEN -(lt.quantity * lh.unit_cost)
                        WHEN lth.command = 'INCREASE' THEN  (lt.quantity * lh.unit_cost)
                    END
                END AS thanh_tien,
                'Xuất hàng' AS loai_gd,
                ih.canceled,
                ih.ref_code,
                ih.ref_type
            FROM scm_inv_service.inv_header ih
            JOIN scm_inv_service.inv_transaction it ON ih.id = it.inv_header_id AND it.company_id = :companyId
            LEFT JOIN scm_inv_service.lot_transaction lt ON it.id = lt.inv_transaction_id AND lt.company_id = :companyId
            JOIN scm_inv_service.item i2 ON i2.id = it.item_id AND i2.pricing_method <> 'MOVING_AVERAGE' AND i2.company_id = :companyId
            JOIN scm_inv_service.lot_history lth
                ON lth.inv_header_id = ih.id
                AND lth.item_id = it.item_id
                AND lth."action" = 'GI'
                AND lth.company_id = :companyId
            LEFT JOIN LATERAL (
                SELECT lh1.unit_cost, lh1.trans_date
                FROM scm_inv_service.lot_history lh1
                WHERE lh1.lot_id = it.lot_id
                  AND lh1.item_id = it.item_id
                  AND lh1.trans_date <= ih.trans_date
                  AND lh1.company_id = :companyId
                ORDER BY lh1.trans_date DESC
                LIMIT 1
            ) lh ON true
                 LEFT JOIN scm_inv_service.lot_master lot
                     ON lot.id = lt.lot_id
                 LEFT JOIN scm_inv_service.site site
                     ON site.id = lt.site_id
                 LEFT JOIN scm_inv_service.warehouse warehouse
                     ON warehouse.id = lt.warehouse_id
                 LEFT JOIN scm_inv_service.warehouse_location location
                     ON location.id = lt.location_id
            WHERE ih.company_id = :companyId
              AND ih.status = 1
              AND ih.transaction = 'GI'
            """, nativeQuery = true)
    List<Object[]> loadOutboundOther(@Param("companyId") Long companyId);


    @Query(value = """
            WITH md_items AS (
                SELECT id, name, pricing_method
                FROM jsonb_to_recordset(CAST(:catalog AS jsonb))
                    AS item(id bigint, name varchar, pricing_method varchar)
            )
            SELECT
                it.item_id,
                ih.code AS ma_gd,
                ih.document_no AS so_ct,
                ih.trans_date,
                lot.code,
                lt.site_id,
                lt.warehouse_id,
                lt.location_id,
                it.description,
                ih.create_by,
                CASE
                    WHEN ih."transaction" = 'GI' THEN
                        CASE
                            WHEN lth.command = 'DECREASE' THEN -lt.quantity
                            WHEN lth.command = 'INCREASE' THEN lt.quantity
                        END
                END AS quantity,
                lh.unit_cost,
                CASE
                    WHEN ih."transaction" = 'GI' THEN
                    CASE
                        WHEN lth.command = 'DECREASE' THEN -(lt.quantity * lh.unit_cost)
                        WHEN lth.command = 'INCREASE' THEN  (lt.quantity * lh.unit_cost)
                    END
                END AS thanh_tien,
                'Xuất hàng' AS loai_gd,
                ih.canceled,
                ih.ref_code,
                ih.ref_type
            FROM scm_inv_service.inv_header ih
            JOIN scm_inv_service.inv_transaction it ON ih.id = it.inv_header_id AND it.company_id = :companyId
            LEFT JOIN scm_inv_service.lot_transaction lt ON it.id = lt.inv_transaction_id AND lt.company_id = :companyId
            JOIN md_items i2 ON i2.id = it.item_id AND i2.pricing_method <> 'MOVING_AVERAGE'
            JOIN scm_inv_service.lot_history lth
                ON lth.inv_header_id = ih.id
                AND lth.item_id = it.item_id
                AND lth."action" = 'GI'
                AND lth.company_id = :companyId
            LEFT JOIN LATERAL (
                SELECT lh1.unit_cost, lh1.trans_date
                FROM scm_inv_service.lot_history lh1
                WHERE lh1.lot_id = it.lot_id
                  AND lh1.item_id = it.item_id
                  AND lh1.trans_date <= ih.trans_date
                  AND lh1.company_id = :companyId
                ORDER BY lh1.trans_date DESC
                LIMIT 1
            ) lh ON true
                 LEFT JOIN scm_inv_service.lot_master lot
                     ON lot.id = lt.lot_id
            WHERE ih.company_id = :companyId
              AND ih.status = 1
              AND ih.transaction = 'GI'
            """, nativeQuery = true)
    List<Object[]> loadOutboundOther(@Param("companyId") Long companyId, @Param("catalog") String catalog);

    // 4. Điều chỉnh (ADJ-IN, ADJ-OUT) từ inv_transaction
    /**
     * @deprecated Query for legacy reports scheduled for removal.
     */
    // Báo cáo V1 tiếp tục dùng query legacy theo phạm vi merge.
    @Deprecated(forRemoval = true)
    @Query(value = """
            SELECT
                item.code,
                ih.code AS ma_gd,
                ih.document_no AS so_ct,
                ih.trans_date,
                lot.code,
                site.code,
                warehouse.code,
                location.code,
                it.description,
                ih.create_by,
                lt.quantity,
                it.unit_cost,
                it.total_amount AS thanh_tien,
                CASE
                    WHEN ih."transaction" = 'ADJ-IN' THEN 'Điều chỉnh tăng'
                    WHEN ih."transaction" = 'ADJ-OUT' THEN 'Điều chỉnh giảm'
                END AS loai_gd,
                ih.canceled,
                ih.ref_code,
                ih.ref_type
            FROM scm_inv_service.inv_header ih
            JOIN scm_inv_service.inv_transaction it ON ih.id = it.inv_header_id AND it.company_id = :companyId
            LEFT JOIN scm_inv_service.lot_transaction lt ON it.id = lt.inv_transaction_id AND lt.company_id = :companyId
            JOIN scm_inv_service.item item ON item.id = it.item_id
            LEFT JOIN scm_inv_service.lot_master lot ON lot.id = lt.lot_id
            JOIN scm_inv_service.site site ON site.id = lt.site_id
            JOIN scm_inv_service.warehouse warehouse ON warehouse.id = lt.warehouse_id
            LEFT JOIN scm_inv_service.warehouse_location location ON location.id = lt.location_id
            WHERE ih.company_id = :companyId
              AND ih.status = 1
              AND ih."transaction" IN ('ADJ-IN', 'ADJ-OUT')
            """, nativeQuery = true)
    List<Object[]> Adjustment(@Param("companyId") Long companyId);


    @Query(value = """
            WITH md_items AS (
                SELECT id, name, pricing_method
                FROM jsonb_to_recordset(CAST(:catalog AS jsonb))
                    AS item(id bigint, name varchar, pricing_method varchar)
            )
            SELECT
                it.item_id,
                ih.code AS ma_gd,
                ih.document_no AS so_ct,
                ih.trans_date,
                lot.code,
                lt.site_id,
                lt.warehouse_id,
                lt.location_id,
                it.description,
                ih.create_by,
                lt.quantity,
                it.unit_cost,
                it.total_amount AS thanh_tien,
                CASE
                    WHEN ih."transaction" = 'ADJ-IN' THEN 'Điều chỉnh tăng'
                    WHEN ih."transaction" = 'ADJ-OUT' THEN 'Điều chỉnh giảm'
                END AS loai_gd,
                ih.canceled,
                ih.ref_code,
                ih.ref_type
            FROM scm_inv_service.inv_header ih
            JOIN scm_inv_service.inv_transaction it ON ih.id = it.inv_header_id AND it.company_id = :companyId
            LEFT JOIN scm_inv_service.lot_transaction lt ON it.id = lt.inv_transaction_id AND lt.company_id = :companyId
            JOIN md_items item ON item.id = it.item_id
            LEFT JOIN scm_inv_service.lot_master lot ON lot.id = lt.lot_id
            WHERE ih.company_id = :companyId
              AND ih.status = 1
              AND ih."transaction" IN ('ADJ-IN', 'ADJ-OUT')
            """, nativeQuery = true)
    List<Object[]> Adjustment(@Param("companyId") Long companyId, @Param("catalog") String catalog);

    // 5. Điều chỉnh kiểm kê (từ inv_audit)
    /**
     * @deprecated Query for legacy reports scheduled for removal.
     */
    // Báo cáo V1 tiếp tục dùng query legacy theo phạm vi merge.
    @Deprecated(forRemoval = true)
    @Query(value = """
            SELECT
                item.code,
                ih.code AS ma_gd,
                ih.document_no AS so_ct,
                ih.trans_date,
                lot.code,
                site.code,
                warehouse.code,
                location.code,
                ih.description,
                ih.create_by,
                lt.quantity,
                lt.unit_cost,
                (lt.quantity * lt.unit_cost) AS thanh_tien,
                CASE
                    WHEN ih."transaction" = 'ADJ-IN' THEN 'Điều chỉnh tăng'
                    WHEN ih."transaction" = 'ADJ-OUT' THEN 'Điều chỉnh giảm'
                END AS loai_gd,
                ih.canceled,
                ih.ref_code,
                ih.ref_type
            FROM scm_inv_service.inv_header ih
            INNER JOIN scm_inv_service.inv_audit ia ON ih.ref_code = ia.code
            INNER JOIN scm_inv_service.lot_transaction lt ON ih.id = lt.inv_header_id AND lt.company_id = :companyId
            JOIN scm_inv_service.item item ON item.id = lt.item_id
            LEFT JOIN scm_inv_service.lot_master lot ON lot.id = lt.lot_id
            JOIN scm_inv_service.site site ON site.id = lt.site_id
            JOIN scm_inv_service.warehouse warehouse ON warehouse.id = lt.warehouse_id
            LEFT JOIN scm_inv_service.warehouse_location location ON location.id = lt.location_id
            WHERE ih.company_id = :companyId
              AND ih.status = 1
              AND ih."transaction" IN ('ADJ-IN', 'ADJ-OUT')
            """, nativeQuery = true)
    List<Object[]> StockTakeAdjustment(@Param("companyId") Long companyId);


    @Query(value = """
            WITH md_items AS (
                SELECT id, name, pricing_method
                FROM jsonb_to_recordset(CAST(:catalog AS jsonb))
                    AS item(id bigint, name varchar, pricing_method varchar)
            )
            SELECT
                lt.item_id,
                ih.code AS ma_gd,
                ih.document_no AS so_ct,
                ih.trans_date,
                lot.code,
                lt.site_id,
                lt.warehouse_id,
                lt.location_id,
                ih.description,
                ih.create_by,
                lt.quantity,
                lt.unit_cost,
                (lt.quantity * lt.unit_cost) AS thanh_tien,
                CASE
                    WHEN ih."transaction" = 'ADJ-IN' THEN 'Điều chỉnh tăng'
                    WHEN ih."transaction" = 'ADJ-OUT' THEN 'Điều chỉnh giảm'
                END AS loai_gd,
                ih.canceled,
                ih.ref_code,
                ih.ref_type
            FROM scm_inv_service.inv_header ih
            INNER JOIN scm_inv_service.inv_audit ia ON ih.ref_code = ia.code
            INNER JOIN scm_inv_service.lot_transaction lt ON ih.id = lt.inv_header_id AND lt.company_id = :companyId
            JOIN md_items item ON item.id = lt.item_id
            LEFT JOIN scm_inv_service.lot_master lot ON lot.id = lt.lot_id
            WHERE ih.company_id = :companyId
              AND ih.status = 1
              AND ih."transaction" IN ('ADJ-IN', 'ADJ-OUT')
            """, nativeQuery = true)
    List<Object[]> StockTakeAdjustment(@Param("companyId") Long companyId, @Param("catalog") String catalog);

    // 6. Điều chuyển TRANSFER
    /**
     * @deprecated Query for legacy reports scheduled for removal.
     */
    // Báo cáo V1 tiếp tục dùng query legacy theo phạm vi merge.
    @Deprecated(forRemoval = true)
    @Query(value = """
            SELECT
                item.code,
                ih.code AS ma_gd,
                ih.document_no AS so_ct,
                ih.trans_date,
                lot.code,
                site.code,
                warehouse.code,
                location.code,
                ih.description,
                ih.create_by,
                lt.quantity,
                lt.unit_cost,
                (lt.quantity * lt.unit_cost) AS thanh_tien,
                CASE
                    WHEN UPPER(lt.ref_type) = 'SOURCE' THEN 'Điều chuyển từ'
                    WHEN UPPER(lt.ref_type) = 'TARGET' THEN 'Điều chuyển đến'
                END AS loai_gd,
                ih.canceled,
                ih.ref_code,
                ih.ref_type
            FROM scm_inv_service.inv_header ih
            JOIN scm_inv_service.lot_transaction lt
              ON lt.inv_header_id = ih.id AND lt.company_id = ih.company_id AND lt.status <> 0
            JOIN scm_inv_service.item item ON item.id = lt.item_id AND item.company_id = ih.company_id
            LEFT JOIN scm_inv_service.lot_master lot ON lot.id = lt.lot_id AND lot.company_id = ih.company_id
            JOIN scm_inv_service.site site ON site.id = lt.site_id AND site.company_id = ih.company_id
            JOIN scm_inv_service.warehouse warehouse ON warehouse.id = lt.warehouse_id AND warehouse.company_id = ih.company_id
            LEFT JOIN scm_inv_service.warehouse_location location
              ON location.id = lt.location_id AND location.company_id = ih.company_id
            WHERE ih.company_id = :companyId
              AND ih.status = 1
              AND ih."transaction" = 'TRANSFER'
            """, nativeQuery = true)
    List<Object[]> Transfer(@Param("companyId") Long companyId);


    @Query(value = """
            WITH md_items AS (
                SELECT id, name, pricing_method
                FROM jsonb_to_recordset(CAST(:catalog AS jsonb))
                    AS item(id bigint, name varchar, pricing_method varchar)
            )
            SELECT
                lt.item_id,
                ih.code AS ma_gd,
                ih.document_no AS so_ct,
                ih.trans_date,
                lot.code,
                lt.site_id,
                lt.warehouse_id,
                lt.location_id,
                ih.description,
                ih.create_by,
                lt.quantity,
                lt.unit_cost,
                (lt.quantity * lt.unit_cost) AS thanh_tien,
                CASE
                    WHEN UPPER(lt.ref_type) = 'SOURCE' THEN 'Điều chuyển từ'
                    WHEN UPPER(lt.ref_type) = 'TARGET' THEN 'Điều chuyển đến'
                END AS loai_gd,
                ih.canceled,
                ih.ref_code,
                ih.ref_type
            FROM scm_inv_service.inv_header ih
            JOIN scm_inv_service.lot_transaction lt
              ON lt.inv_header_id = ih.id AND lt.company_id = ih.company_id AND lt.status <> 0
            JOIN md_items item ON item.id = lt.item_id
            LEFT JOIN scm_inv_service.lot_master lot ON lot.id = lt.lot_id AND lot.company_id = ih.company_id
            WHERE ih.company_id = :companyId
              AND ih.status = 1
              AND ih."transaction" = 'TRANSFER'
            """, nativeQuery = true)
    List<Object[]> Transfer(@Param("companyId") Long companyId, @Param("catalog") String catalog);

    // 7. Tách lô (SPLIT)
    /**
     * @deprecated Query for legacy reports scheduled for removal.
     */
    // Báo cáo V1 tiếp tục dùng query legacy theo phạm vi merge.
    @Deprecated(forRemoval = true)
    @Query(value = """
            SELECT
                item.code,
                ih.code AS ma_gd,
                ih.document_no AS so_ct,
                lh.trans_date,
                lot.code,
                site.code,
                warehouse.code,
                location.code,
                ih.description,
                ih.create_by,
                lh.quantity,
                lh.unit_cost,
                lh.total_amount AS thanh_tien,
                CASE
                    WHEN lh.command = 'DECREASE' THEN 'Tách lô giảm'
                    WHEN lh.command = 'INCREASE' THEN 'Lô tách mới'
                END AS loai_gd,
                ih.canceled,
                ih.ref_code,
                ih.ref_type
            FROM scm_inv_service.inv_header ih
            INNER JOIN scm_inv_service.lot_master lot ON ih.id = lot.inv_header_id AND lot.company_id = :companyId
            INNER JOIN scm_inv_service.lot_history lh ON lot.id = lh.lot_id AND lot.item_id = lh.item_id AND lh.action = 'SPLIT' AND lh.company_id = :companyId
            JOIN scm_inv_service.item item ON item.id = lh.item_id
            JOIN scm_inv_service.site site ON site.id = lh.site_id
            JOIN scm_inv_service.warehouse warehouse ON warehouse.id = lh.warehouse_id
            LEFT JOIN scm_inv_service.warehouse_location location ON location.id = lh.location_id
            WHERE ih.company_id = :companyId
              AND ih.status = 1
              AND ih.transaction = 'GR'
            """, nativeQuery = true)
    List<Object[]> LotSplit(@Param("companyId") Long companyId);


    @Query(value = """
            WITH md_items AS (
                SELECT id, name, pricing_method
                FROM jsonb_to_recordset(CAST(:catalog AS jsonb))
                    AS item(id bigint, name varchar, pricing_method varchar)
            )
            SELECT
                lh.item_id,
                ih.code AS ma_gd,
                ih.document_no AS so_ct,
                lh.trans_date,
                lot.code,
                lh.site_id,
                lh.warehouse_id,
                lh.location_id,
                ih.description,
                ih.create_by,
                lh.quantity,
                lh.unit_cost,
                lh.total_amount AS thanh_tien,
                CASE
                    WHEN lh.command = 'DECREASE' THEN 'Tách lô giảm'
                    WHEN lh.command = 'INCREASE' THEN 'Lô tách mới'
                END AS loai_gd,
                ih.canceled,
                ih.ref_code,
                ih.ref_type
            FROM scm_inv_service.inv_header ih
            INNER JOIN scm_inv_service.lot_master lot ON ih.id = lot.inv_header_id AND lot.company_id = :companyId
            INNER JOIN scm_inv_service.lot_history lh ON lot.id = lh.lot_id AND lot.item_id = lh.item_id AND lh.action = 'SPLIT' AND lh.company_id = :companyId
            JOIN md_items item ON item.id = lh.item_id
            WHERE ih.company_id = :companyId
              AND ih.status = 1
              AND ih.transaction = 'GR'
            """, nativeQuery = true)
    List<Object[]> LotSplit(@Param("companyId") Long companyId, @Param("catalog") String catalog);

    // 8. Gộp lô (MERGE)
    /**
     * @deprecated Query for legacy reports scheduled for removal.
     */
    // Báo cáo V1 tiếp tục dùng query legacy theo phạm vi merge.
    @Deprecated(forRemoval = true)
    @Query(value = """
            SELECT
                item.code,
                ih.code AS ma_gd,
                ih.document_no AS so_ct,
                lh.trans_date,
                lot.code,
                site.code,
                warehouse.code,
                location.code,
                ih.description,
                ih.create_by,
                lh.quantity,
                lh.unit_cost,
                lh.total_amount AS thanh_tien,
                CASE
                    WHEN lh.command = 'DECREASE' THEN 'Gộp lô giảm'
                    WHEN lh.command = 'INCREASE' THEN 'Gộp lô tăng'
                END AS loai_gd,
                ih.canceled,
                ih.ref_code,
                ih.ref_type
            FROM scm_inv_service.inv_header ih
            INNER JOIN scm_inv_service.lot_master lot ON ih.id = lot.inv_header_id AND lot.company_id = :companyId
            INNER JOIN scm_inv_service.lot_history lh ON lot.id = lh.lot_id AND lot.item_id = lh.item_id AND lh.action = 'MERGE' AND lh.company_id = :companyId
            JOIN scm_inv_service.item item ON item.id = lh.item_id
            JOIN scm_inv_service.site site ON site.id = lh.site_id
            JOIN scm_inv_service.warehouse warehouse ON warehouse.id = lh.warehouse_id
            LEFT JOIN scm_inv_service.warehouse_location location ON location.id = lh.location_id
            WHERE ih.company_id = :companyId
              AND ih.status = 1
            """, nativeQuery = true)
    List<Object[]> TransferMerge(@Param("companyId") Long companyId);


    @Query(value = """
            WITH md_items AS (
                SELECT id, name, pricing_method
                FROM jsonb_to_recordset(CAST(:catalog AS jsonb))
                    AS item(id bigint, name varchar, pricing_method varchar)
            )
            SELECT
                lh.item_id,
                ih.code AS ma_gd,
                ih.document_no AS so_ct,
                lh.trans_date,
                lot.code,
                lh.site_id,
                lh.warehouse_id,
                lh.location_id,
                ih.description,
                ih.create_by,
                lh.quantity,
                lh.unit_cost,
                lh.total_amount AS thanh_tien,
                CASE
                    WHEN lh.command = 'DECREASE' THEN 'Gộp lô giảm'
                    WHEN lh.command = 'INCREASE' THEN 'Gộp lô tăng'
                END AS loai_gd,
                ih.canceled,
                ih.ref_code,
                ih.ref_type
            FROM scm_inv_service.inv_header ih
            INNER JOIN scm_inv_service.lot_master lot ON ih.id = lot.inv_header_id AND lot.company_id = :companyId
            INNER JOIN scm_inv_service.lot_history lh ON lot.id = lh.lot_id AND lot.item_id = lh.item_id AND lh.action = 'MERGE' AND lh.company_id = :companyId
            JOIN md_items item ON item.id = lh.item_id
            WHERE ih.company_id = :companyId
              AND ih.status = 1
            """, nativeQuery = true)
    List<Object[]> TransferMerge(@Param("companyId") Long companyId, @Param("catalog") String catalog);

    // nhập kho
    /**
     * @deprecated Query for legacy reports scheduled for removal.
     */
    @Deprecated(forRemoval = true)
    @Query(value = """
                SELECT
                    item.id,
                    ih.code AS ma_gd,
                    ih.document_no AS so_ct,
                    ih.trans_date,
                    lot.id,
                    site.id,
                    warehouse.id,
                    CASE
                      WHEN lh."action" = 'GR' THEN
                      CASE
                          WHEN lh.command = 'DECREASE' THEN -lh.quantity
                          ELSE lh.quantity
                      END
                  END AS quantity,
                  lh.unit_cost,
                  CASE
                      WHEN lh."action" = 'GR' THEN
                         CASE WHEN lh.command = 'DECREASE' THEN -lh.total_amount
                            ELSE lh.total_amount
                         END
                  END AS thanh_tien,
                    CASE
                        WHEN ih."transaction" = 'GR' THEN 'Nhập hàng'
                    END AS loai_gd,
                    ih.canceled,
                    ih.ref_code,
                    ih.ref_type
                FROM scm_inv_service.inv_header ih
                JOIN scm_inv_service.inv_transaction it
                    ON ih.id = it.inv_header_id
                    AND it.company_id = :companyId
                LEFT JOIN scm_inv_service.lot_master lot
                    ON it.lot_id = lot.id
                    AND lot.company_id = :companyId
                JOIN scm_inv_service.lot_history lh
                    ON lot.id = lh.lot_id
                    AND lot.item_id = lh.item_id
                    AND lh."action" = 'GR'
                   and lh.inv_header_id = ih.id
                    AND lh.company_id = :companyId
                JOIN scm_inv_service.item item ON item.id = it.item_id
                JOIN scm_inv_service.site site ON site.id = it.site_id
                JOIN scm_inv_service.warehouse warehouse ON warehouse.id = it.warehouse_id
                WHERE ih.company_id = :companyId
                  AND ih.status = 1
                  AND ih."transaction" = 'GR'
            """, nativeQuery = true)
    List<Object[]> loadInboundK(@Param("companyId") Long companyId);

    // xuất kho tb
    /**
     * @deprecated Query for legacy reports scheduled for removal.
     */
    @Deprecated(forRemoval = true)
    @Query(value = """
            SELECT
                i2.id AS itemId,
                ih.code AS maGd,
                ih.document_no AS soCt,
                ih.trans_date AS transDate,
                lot.id AS lotId,
                site.id AS siteId,
                warehouse.id AS warehouseId,
                CASE
                    WHEN lth."action" = 'GI' THEN
                      CASE
                          WHEN lth.command = 'DECREASE' THEN -lt.quantity
                          WHEN lth.command = 'INCREASE' THEN lt.quantity
                      END
                    END AS quantity,
                COALESCE(lt.unit_cost, lh.average_cost),
                CASE
                    WHEN lth."action" = 'GI' THEN
                    CASE
                        WHEN lth.command = 'DECREASE' THEN -(lt.quantity * COALESCE(lt.unit_cost, lh.average_cost))
                        WHEN lth.command = 'INCREASE' THEN  (lt.quantity * COALESCE(lt.unit_cost, lh.average_cost))
                    END
                END AS thanhTien,
                'Xuất hàng' AS loaiGd,
                ih.canceled,
                ih.ref_code,
                ih.ref_type
            FROM scm_inv_service.inv_header ih
            JOIN scm_inv_service.inv_transaction it
                ON ih.id = it.inv_header_id
                AND it.company_id = :companyId
            LEFT JOIN scm_inv_service.lot_transaction lt
                ON it.id = lt.inv_transaction_id
                AND lt.company_id = :companyId
            JOIN scm_inv_service.item i2
                ON i2.id = it.item_id
                AND i2.pricing_method = 'MOVING_AVERAGE'
                AND i2.company_id = :companyId
            JOIN scm_inv_service.lot_history lth
                ON lth.inv_header_id = ih.id
                AND lth.item_id = it.item_id
                AND lth."action" = 'GI'
                AND lth.company_id = :companyId
            LEFT JOIN LATERAL (
                SELECT ish.average_cost, ish.create_date
                FROM scm_inv_service.item_site_history ish
                WHERE ish.item_id = it.item_id
                  AND ish.company_id = :companyId
                  AND ish.inv_header_id = ih.id
                  AND ish.site_id = it.site_id
                ORDER BY ish.create_date DESC
                LIMIT 1
            ) lh ON true
            LEFT JOIN scm_inv_service.lot_master lot ON lot.id = lt.lot_id
            JOIN scm_inv_service.site site ON site.id = lt.site_id
            JOIN scm_inv_service.warehouse warehouse ON warehouse.id = lt.warehouse_id
            LEFT JOIN scm_inv_service.warehouse_location location ON location.id = lt.location_id
            WHERE ih.company_id = :companyId
              AND ih.status = 1
              AND ih.transaction = 'GI'
            """, nativeQuery = true)
    List<Object[]> loadOutboundAlertK(
            @Param("companyId") Long companyId);

    // xuất kho khác
    /**
     * @deprecated Query for legacy reports scheduled for removal.
     */
    @Deprecated(forRemoval = true)
    @Query(value = """
            SELECT
                i2.id AS itemId,
                ih.code AS maGd,
                ih.document_no AS soCt,
                ih.trans_date AS transDate,
                lot.id AS lotId,
                site.id AS siteId,
                warehouse.id AS warehouseId,
                CASE
                    WHEN ih."transaction" = 'GI' THEN
                    CASE
                        WHEN lth.command = 'DECREASE' THEN -lt.quantity
                        WHEN lth.command = 'INCREASE' THEN lt.quantity
                    END
                END AS quantity,
                lh.unit_cost,
                CASE
                    WHEN lth."action" = 'GI' THEN
                    CASE
                        WHEN lth.command = 'DECREASE' THEN -(lt.quantity * lh.unit_cost)
                        WHEN lth.command = 'INCREASE' THEN  (lt.quantity * lh.unit_cost)
                    END
                END AS thanhTien,
                'Xuất hàng' AS loaiGd,
                ih.canceled,
                ih.ref_code,
                ih.ref_type
            FROM scm_inv_service.inv_header ih
            JOIN scm_inv_service.inv_transaction it
                ON ih.id = it.inv_header_id
                AND it.company_id = :companyId
            LEFT JOIN scm_inv_service.lot_transaction lt
                ON it.id = lt.inv_transaction_id
                AND lt.company_id = :companyId
            JOIN scm_inv_service.item i2
                ON i2.id = it.item_id
                AND i2.pricing_method <> 'MOVING_AVERAGE'
                AND i2.company_id = :companyId
            JOIN scm_inv_service.lot_history lth
                ON lth.inv_header_id = ih.id
                AND lth.item_id = it.item_id
                AND lth."action" = 'GI'
                AND lth.company_id = :companyId
            LEFT JOIN LATERAL (
                SELECT lh1.unit_cost, lh1.trans_date
                FROM scm_inv_service.lot_history lh1
                WHERE lh1.lot_id = it.lot_id
                  AND lh1.item_id = it.item_id
                  AND lh1.company_id = :companyId
                ORDER BY lh1.trans_date DESC
                LIMIT 1
            ) lh ON true
            LEFT JOIN scm_inv_service.lot_master lot ON lot.id = lt.lot_id
            JOIN scm_inv_service.site site ON site.id = lt.site_id
            JOIN scm_inv_service.warehouse warehouse ON warehouse.id = lt.warehouse_id
            WHERE ih.company_id = :companyId
              AND ih.status = 1
              AND ih.transaction = 'GI'
            """, nativeQuery = true)
    List<Object[]> loadOtherOutboundK(
            @Param("companyId") Long companyId);

    // ================== Các query theo InvHeaderFilter cho báo cáo tồn kho (giữ nguyên dữ liệu trả về theo mã - code) ==================

    // Nhập kho V1 giữ nguồn legacy theo yêu cầu nghiệm thu.
    @Deprecated(forRemoval = true)
    @Query(value = """
                SELECT
                    item.id,
                    ih.code AS ma_gd,
                    ih.document_no AS so_ct,
                    ih.trans_date,
                    lot.id,
                    site.id,
                    warehouse.id,
                    CASE
                      WHEN lh."action" = 'GR' THEN
                      CASE
                          WHEN lh.command = 'DECREASE' THEN -lh.quantity
                          ELSE lh.quantity
                      END
                  END AS quantity,
                  lh.unit_cost,
                  CASE
                      WHEN lh."action" = 'GR' THEN
                         CASE WHEN lh.command = 'DECREASE' THEN -lh.total_amount
                            ELSE lh.total_amount
                         END
                  END AS thanh_tien,
                    CASE
                        WHEN ih."transaction" = 'GR' THEN 'Nhập hàng'
                    END AS loai_gd,
                    ih.canceled,
                    ih.ref_code,
                    ih.ref_type
                FROM scm_inv_service.inv_header ih
                JOIN scm_inv_service.inv_transaction it
                    ON ih.id = it.inv_header_id
                    AND it.company_id = :#{#filter.companyId}
                LEFT JOIN scm_inv_service.lot_master lot
                    ON it.lot_id = lot.id
                    AND lot.company_id = :#{#filter.companyId}
                JOIN scm_inv_service.lot_history lh
                    ON lot.id = lh.lot_id
                    AND lot.item_id = lh.item_id
                    AND lh."action" = 'GR'
                   and lh.inv_header_id = ih.id
                    AND lh.company_id = :#{#filter.companyId}
                JOIN scm_inv_service.item item ON item.id = it.item_id
                JOIN scm_inv_service.site site ON site.id = it.site_id
                JOIN scm_inv_service.warehouse warehouse ON warehouse.id = it.warehouse_id
                WHERE ih.company_id = :#{#filter.companyId}
                  AND ih.status = 1
                  AND ih."transaction" = 'GR'
                  AND (:#{#filter.itemIdList == null || #filter.itemIdList.isEmpty()} = true OR item.id IN (:#{#filter.itemIdList}))
                  AND (:#{#filter.itemNameList == null || #filter.itemNameList.isEmpty()} = true OR item.name IN (:#{#filter.itemNameList}))
                  AND (:#{#filter.siteIdList == null || #filter.siteIdList.isEmpty()} = true OR site.id IN (:#{#filter.siteIdList}))
                  AND (:#{#filter.warehouseIdList == null || #filter.warehouseIdList.isEmpty()} = true OR warehouse.id IN (:#{#filter.warehouseIdList}))
                  AND (:#{#filter.startDate == null} = true OR ih.trans_date >= :#{#filter.startDate})
                  AND (:#{#filter.endDate == null} = true OR ih.trans_date < :#{#filter.endDate})
                """, nativeQuery = true)
    List<Object[]> loadInboundKByFilter(@Param("filter") InvHeaderFilter filter);


    @Query(value = """
            WITH md_items AS (
                SELECT id, name, pricing_method
                FROM jsonb_to_recordset(CAST(:catalog AS jsonb))
                    AS item(id bigint, name varchar, pricing_method varchar)
            )
                SELECT
                    it.item_id,
                    ih.code AS ma_gd,
                    ih.document_no AS so_ct,
                    ih.trans_date,
                    lot.id,
                    it.site_id,
                    it.warehouse_id,
                    CASE
                      WHEN lh."action" = 'GR' THEN
                      CASE
                          WHEN lh.command = 'DECREASE' THEN -lh.quantity
                          ELSE lh.quantity
                      END
                  END AS quantity,
                  lh.unit_cost,
                  CASE
                      WHEN lh."action" = 'GR' THEN
                         CASE WHEN lh.command = 'DECREASE' THEN -lh.total_amount
                            ELSE lh.total_amount
                         END
                  END AS thanh_tien,
                    CASE
                        WHEN ih."transaction" = 'GR' THEN 'Nhập hàng'
                    END AS loai_gd,
                    ih.canceled,
                    ih.ref_code,
                    ih.ref_type
                FROM scm_inv_service.inv_header ih
                JOIN scm_inv_service.inv_transaction it
                    ON ih.id = it.inv_header_id
                    AND it.company_id = :#{#filter.companyId}
                LEFT JOIN scm_inv_service.lot_master lot
                    ON it.lot_id = lot.id
                    AND lot.company_id = :#{#filter.companyId}
                JOIN scm_inv_service.lot_history lh
                    ON lot.id = lh.lot_id
                    AND lot.item_id = lh.item_id
                    AND lh."action" = 'GR'
                   and lh.inv_header_id = ih.id
                    AND lh.company_id = :#{#filter.companyId}
            JOIN md_items item ON item.id = it.item_id
                WHERE ih.company_id = :#{#filter.companyId}
                  AND ih.status = 1
                  AND ih."transaction" = 'GR'
                  AND (:#{#filter.itemIdList == null || #filter.itemIdList.isEmpty()} = true OR it.item_id IN (:#{#filter.itemIdList}))
                  AND (:#{#filter.itemNameList == null || #filter.itemNameList.isEmpty()} = true OR item.name IN (:#{#filter.itemNameList}))
                  AND (:#{#filter.siteIdList == null || #filter.siteIdList.isEmpty()} = true OR it.site_id IN (:#{#filter.siteIdList}))
                  AND (:#{#filter.warehouseIdList == null || #filter.warehouseIdList.isEmpty()} = true OR it.warehouse_id IN (:#{#filter.warehouseIdList}))
                  AND (:#{#filter.startDate == null} = true OR ih.trans_date >= :#{#filter.startDate})
                  AND (:#{#filter.endDate == null} = true OR ih.trans_date < :#{#filter.endDate})
                """, nativeQuery = true)
    List<Object[]> loadInboundKByFilter(@Param("filter") InvHeaderFilter filter, @Param("catalog") String catalog);

    // xuất kho tb (theo filter)
    /** Giai đoạn 2: query cũ đọc danh mục Kho, giữ đối chiếu trước khi xóa.
    @Query(value = """
            SELECT
                i2.id AS itemId,
                ih.code AS maGd,
                ih.document_no AS soCt,
                ih.trans_date AS transDate,
                lot.id AS lotId,
                site.id AS siteId,
                warehouse.id AS warehouseId,
                CASE
                    WHEN lth."action" = 'GI' THEN
                      CASE
                          WHEN lth.command = 'DECREASE' THEN -lt.quantity
                          WHEN lth.command = 'INCREASE' THEN lt.quantity
                      END
                    END AS quantity,
                COALESCE(lt.unit_cost, lh.average_cost),
                CASE
                    WHEN lth."action" = 'GI' THEN
                    CASE
                        WHEN lth.command = 'DECREASE' THEN -(lt.quantity * COALESCE(lt.unit_cost, lh.average_cost))
                        WHEN lth.command = 'INCREASE' THEN  (lt.quantity * COALESCE(lt.unit_cost, lh.average_cost))
                    END
                END AS thanhTien,
                'Xuất hàng' AS loaiGd,
                ih.canceled,
                ih.ref_code,
                ih.ref_type
            FROM scm_inv_service.inv_header ih
            JOIN scm_inv_service.inv_transaction it
                ON ih.id = it.inv_header_id
                AND it.company_id = :#{#filter.companyId}
            LEFT JOIN scm_inv_service.lot_transaction lt
                ON it.id = lt.inv_transaction_id
                AND lt.company_id = :#{#filter.companyId}
            JOIN scm_inv_service.item i2
                ON i2.id = it.item_id
                AND i2.pricing_method = 'MOVING_AVERAGE'
                AND i2.company_id = :#{#filter.companyId}
            JOIN scm_inv_service.lot_history lth
                ON lth.inv_header_id = ih.id
                AND lth.item_id = it.item_id
                AND lth."action" = 'GI'
                AND lth.company_id = :#{#filter.companyId}
            LEFT JOIN LATERAL (
                SELECT ish.average_cost, ish.create_date
                FROM scm_inv_service.item_site_history ish
                WHERE ish.item_id = it.item_id
                  AND ish.company_id = :#{#filter.companyId}
                  AND ish.inv_header_id = ih.id
                  AND ish.site_id = it.site_id
                ORDER BY ish.create_date DESC
                LIMIT 1
            ) lh ON true
            LEFT JOIN scm_inv_service.lot_master lot ON lot.id = lt.lot_id
            LEFT JOIN scm_inv_service.site site ON site.id = lt.site_id
            LEFT JOIN scm_inv_service.warehouse warehouse ON warehouse.id = lt.warehouse_id
            LEFT JOIN scm_inv_service.warehouse_location location ON location.id = lt.location_id
            WHERE ih.company_id = :#{#filter.companyId}
              AND ih.status = 1
              AND ih.transaction = 'GI'
              AND (:#{#filter.itemIdList == null || #filter.itemIdList.isEmpty()} = true OR i2.id IN (:#{#filter.itemIdList}))
              AND (:#{#filter.itemNameList == null || #filter.itemNameList.isEmpty()} = true OR i2.name IN (:#{#filter.itemNameList}))
              AND (:#{#filter.siteIdList == null || #filter.siteIdList.isEmpty()} = true OR EXISTS (SELECT 1 FROM scm_inv_service.site fs WHERE fs.id = it.site_id AND fs.id IN (:#{#filter.siteIdList})))
              AND (:#{#filter.warehouseIdList == null || #filter.warehouseIdList.isEmpty()} = true OR EXISTS (SELECT 1 FROM scm_inv_service.warehouse fw WHERE fw.id = it.warehouse_id AND fw.id IN (:#{#filter.warehouseIdList})))
              AND (:#{#filter.startDate == null} = true OR ih.trans_date >= :#{#filter.startDate})
              AND (:#{#filter.endDate == null} = true OR ih.trans_date < :#{#filter.endDate})
            """, nativeQuery = true)
    List<Object[]> loadOutboundAlertKByFilter(@Param("filter") InvHeaderFilter filter);
    */

    @Query(value = """
            WITH md_items AS (
                SELECT id, name, pricing_method
                FROM jsonb_to_recordset(CAST(:catalog AS jsonb))
                    AS item(id bigint, name varchar, pricing_method varchar)
            )
            SELECT
                it.item_id AS itemId,
                ih.code AS maGd,
                ih.document_no AS soCt,
                ih.trans_date AS transDate,
                lot.id AS lotId,
                lt.site_id AS siteId,
                lt.warehouse_id AS warehouseId,
                CASE
                    WHEN lth."action" = 'GI' THEN
                      CASE
                          WHEN lth.command = 'DECREASE' THEN -lt.quantity
                          WHEN lth.command = 'INCREASE' THEN lt.quantity
                      END
                    END AS quantity,
                COALESCE(lt.unit_cost, lh.average_cost),
                CASE
                    WHEN lth."action" = 'GI' THEN
                    CASE
                        WHEN lth.command = 'DECREASE' THEN -(lt.quantity * COALESCE(lt.unit_cost, lh.average_cost))
                        WHEN lth.command = 'INCREASE' THEN  (lt.quantity * COALESCE(lt.unit_cost, lh.average_cost))
                    END
                END AS thanhTien,
                'Xuất hàng' AS loaiGd,
                ih.canceled,
                ih.ref_code,
                ih.ref_type
            FROM scm_inv_service.inv_header ih
            JOIN scm_inv_service.inv_transaction it
                ON ih.id = it.inv_header_id
                AND it.company_id = :#{#filter.companyId}
            LEFT JOIN scm_inv_service.lot_transaction lt
                ON it.id = lt.inv_transaction_id
                AND lt.company_id = :#{#filter.companyId}
            JOIN md_items i2 ON i2.id = it.item_id
                AND i2.pricing_method = 'MOVING_AVERAGE'
            JOIN scm_inv_service.lot_history lth
                ON lth.inv_header_id = ih.id
                AND lth.item_id = it.item_id
                AND lth."action" = 'GI'
                AND lth.company_id = :#{#filter.companyId}
            LEFT JOIN LATERAL (
                SELECT ish.average_cost, ish.create_date
                FROM scm_inv_service.item_site_history ish
                WHERE ish.item_id = it.item_id
                  AND ish.company_id = :#{#filter.companyId}
                  AND ish.inv_header_id = ih.id
                  AND ish.site_id = it.site_id
                ORDER BY ish.create_date DESC
                LIMIT 1
            ) lh ON true
            LEFT JOIN scm_inv_service.lot_master lot ON lot.id = lt.lot_id
            WHERE ih.company_id = :#{#filter.companyId}
              AND ih.status = 1
              AND ih.transaction = 'GI'
              AND (:#{#filter.itemIdList == null || #filter.itemIdList.isEmpty()} = true OR it.item_id IN (:#{#filter.itemIdList}))
              AND (:#{#filter.itemNameList == null || #filter.itemNameList.isEmpty()} = true OR i2.name IN (:#{#filter.itemNameList}))
              AND (:#{#filter.siteIdList == null || #filter.siteIdList.isEmpty()} = true OR it.site_id IN (:#{#filter.siteIdList}))
              AND (:#{#filter.warehouseIdList == null || #filter.warehouseIdList.isEmpty()} = true OR it.warehouse_id IN (:#{#filter.warehouseIdList}))
              AND (:#{#filter.startDate == null} = true OR ih.trans_date >= :#{#filter.startDate})
              AND (:#{#filter.endDate == null} = true OR ih.trans_date < :#{#filter.endDate})
            """, nativeQuery = true)
    List<Object[]> loadOutboundAlertKByFilter(@Param("filter") InvHeaderFilter filter, @Param("catalog") String catalog);

    // xuất kho khác (theo filter)
    /** Giai đoạn 2: query cũ đọc danh mục Kho, giữ đối chiếu trước khi xóa.
    @Query(value = """
            SELECT
                i2.id AS itemId,
                ih.code AS maGd,
                ih.document_no AS soCt,
                ih.trans_date AS transDate,
                lot.id AS lotId,
                site.id AS siteId,
                warehouse.id AS warehouseId,
                CASE
                WHEN ih."transaction" = 'GI' THEN
                    CASE
                        WHEN lth.command = 'DECREASE' THEN -lt.quantity
                        WHEN lth.command = 'INCREASE' THEN lt.quantity
                    END
                END AS quantity,
                lh.unit_cost,
                CASE
                    WHEN lth."action" = 'GI' THEN
                    CASE
                        WHEN lth.command = 'DECREASE' THEN -(lt.quantity * lh.unit_cost)
                        WHEN lth.command = 'INCREASE' THEN  (lt.quantity * lh.unit_cost)
                    END
                END AS thanhTien,
                'Xuất hàng' AS loaiGd,
                ih.canceled,
                ih.ref_code,
                ih.ref_type
            FROM scm_inv_service.inv_header ih
            JOIN scm_inv_service.inv_transaction it
                ON ih.id = it.inv_header_id
                AND it.company_id = :#{#filter.companyId}
            LEFT JOIN scm_inv_service.lot_transaction lt
                ON it.id = lt.inv_transaction_id
                AND lt.company_id = :#{#filter.companyId}
            JOIN scm_inv_service.item i2
                ON i2.id = it.item_id
                AND i2.pricing_method <> 'MOVING_AVERAGE'
                AND i2.company_id = :#{#filter.companyId}
            JOIN scm_inv_service.lot_history lth
                ON lth.inv_header_id = ih.id
                AND lth.item_id = it.item_id
                AND lth."action" = 'GI'
                AND lth.company_id = :#{#filter.companyId}
            -- FIX: dùng lt.lot_id (lot_transaction) thay vì it.lot_id (inv_transaction).
            -- Với FIFO/AVG, inv_transaction.lot_id luôn NULL vì 1 phiếu xuất có thể trải qua nhiều lô
            -- → LATERAL WHERE lot_id = NULL không trả về gì → unit_cost = NULL → hiển thị 0.
            -- lot_transaction.lot_id luôn có giá trị đúng cho từng lô được xuất.
            LEFT JOIN LATERAL (
                SELECT lh1.unit_cost, lh1.trans_date
                FROM scm_inv_service.lot_history lh1
                WHERE lh1.lot_id = lt.lot_id
                  AND lh1.item_id = it.item_id
                  AND lh1.company_id = :#{#filter.companyId}
                ORDER BY lh1.trans_date DESC
                LIMIT 1
            ) lh ON true
            LEFT JOIN scm_inv_service.lot_master lot ON lot.id = lt.lot_id
            JOIN scm_inv_service.site site ON site.id = lt.site_id
            JOIN scm_inv_service.warehouse warehouse ON warehouse.id = lt.warehouse_id
            WHERE ih.company_id = :#{#filter.companyId}
              AND ih.status = 1
              AND ih.transaction = 'GI'
              AND (:#{#filter.itemIdList == null || #filter.itemIdList.isEmpty()} = true OR i2.id IN (:#{#filter.itemIdList}))
              AND (:#{#filter.itemNameList == null || #filter.itemNameList.isEmpty()} = true OR i2.name IN (:#{#filter.itemNameList}))
              AND (:#{#filter.siteIdList == null || #filter.siteIdList.isEmpty()} = true OR site.id IN (:#{#filter.siteIdList}))
              AND (:#{#filter.warehouseIdList == null || #filter.warehouseIdList.isEmpty()} = true OR warehouse.id IN (:#{#filter.warehouseIdList}))
              AND (:#{#filter.startDate == null} = true OR ih.trans_date >= :#{#filter.startDate})
              AND (:#{#filter.endDate == null} = true OR ih.trans_date < :#{#filter.endDate})
            """, nativeQuery = true)
    List<Object[]> loadOtherOutboundKByFilter(@Param("filter") InvHeaderFilter filter);
    */

    @Query(value = """
            WITH md_items AS (
                SELECT id, name, pricing_method
                FROM jsonb_to_recordset(CAST(:catalog AS jsonb))
                    AS item(id bigint, name varchar, pricing_method varchar)
            )
            SELECT
                it.item_id AS itemId,
                ih.code AS maGd,
                ih.document_no AS soCt,
                ih.trans_date AS transDate,
                lot.id AS lotId,
                lt.site_id AS siteId,
                lt.warehouse_id AS warehouseId,
                CASE
                WHEN ih."transaction" = 'GI' THEN
                    CASE
                        WHEN lth.command = 'DECREASE' THEN -lt.quantity
                        WHEN lth.command = 'INCREASE' THEN lt.quantity
                    END
                END AS quantity,
                lh.unit_cost,
                CASE
                    WHEN lth."action" = 'GI' THEN
                    CASE
                        WHEN lth.command = 'DECREASE' THEN -(lt.quantity * lh.unit_cost)
                        WHEN lth.command = 'INCREASE' THEN  (lt.quantity * lh.unit_cost)
                    END
                END AS thanhTien,
                'Xuất hàng' AS loaiGd,
                ih.canceled,
                ih.ref_code,
                ih.ref_type
            FROM scm_inv_service.inv_header ih
            JOIN scm_inv_service.inv_transaction it
                ON ih.id = it.inv_header_id
                AND it.company_id = :#{#filter.companyId}
            LEFT JOIN scm_inv_service.lot_transaction lt
                ON it.id = lt.inv_transaction_id
                AND lt.company_id = :#{#filter.companyId}
            JOIN md_items i2 ON i2.id = it.item_id
                AND i2.pricing_method <> 'MOVING_AVERAGE'
            JOIN scm_inv_service.lot_history lth
                ON lth.inv_header_id = ih.id
                AND lth.item_id = it.item_id
                AND lth."action" = 'GI'
                AND lth.company_id = :#{#filter.companyId}
            -- FIX: dùng lt.lot_id (lot_transaction) thay vì it.lot_id (inv_transaction).
            -- Với FIFO/AVG, inv_transaction.lot_id luôn NULL vì 1 phiếu xuất có thể trải qua nhiều lô
            -- → LATERAL WHERE lot_id = NULL không trả về gì → unit_cost = NULL → hiển thị 0.
            -- lot_transaction.lot_id luôn có giá trị đúng cho từng lô được xuất.
            LEFT JOIN LATERAL (
                SELECT lh1.unit_cost, lh1.trans_date
                FROM scm_inv_service.lot_history lh1
                WHERE lh1.lot_id = lt.lot_id
                  AND lh1.item_id = it.item_id
                  AND lh1.company_id = :#{#filter.companyId}
                ORDER BY lh1.trans_date DESC
                LIMIT 1
            ) lh ON true
            LEFT JOIN scm_inv_service.lot_master lot ON lot.id = lt.lot_id
            WHERE ih.company_id = :#{#filter.companyId}
              AND ih.status = 1
              AND ih.transaction = 'GI'
              AND (:#{#filter.itemIdList == null || #filter.itemIdList.isEmpty()} = true OR it.item_id IN (:#{#filter.itemIdList}))
              AND (:#{#filter.itemNameList == null || #filter.itemNameList.isEmpty()} = true OR i2.name IN (:#{#filter.itemNameList}))
              AND (:#{#filter.siteIdList == null || #filter.siteIdList.isEmpty()} = true OR lt.site_id IN (:#{#filter.siteIdList}))
              AND (:#{#filter.warehouseIdList == null || #filter.warehouseIdList.isEmpty()} = true OR lt.warehouse_id IN (:#{#filter.warehouseIdList}))
              AND (:#{#filter.startDate == null} = true OR ih.trans_date >= :#{#filter.startDate})
              AND (:#{#filter.endDate == null} = true OR ih.trans_date < :#{#filter.endDate})
            """, nativeQuery = true)
    List<Object[]> loadOtherOutboundKByFilter(@Param("filter") InvHeaderFilter filter, @Param("catalog") String catalog);

    // điều chỉnh (theo filter)
    /** Giai đoạn 2: query cũ đọc danh mục Kho, giữ đối chiếu trước khi xóa.
    @Query(value = """
            SELECT
                item.id AS itemId,
                ih.code             AS transactionCode,
                ih.document_no      AS documentNo,
                ih.trans_date       AS transDate,
                lot.id AS lotId,
                site.id AS siteId,
                warehouse.id AS warehouseId,
                it.credit          AS credit,
                it.debit            AS debit,
                CASE
                    WHEN ih.transaction = 'ADJ-IN' THEN lt.quantity
                    WHEN ih.transaction = 'ADJ-OUT' THEN lt.quantity
                END AS quantity,
                COALESCE(it.unit_cost, 0) AS unitCost,
                CASE
                    WHEN ih.transaction = 'ADJ-IN' THEN it.total_amount
                    WHEN ih.transaction = 'ADJ-OUT' THEN it.total_amount
                END AS totalAmount,
                CASE
                    WHEN ih.transaction = 'ADJ-IN' THEN 'Điều chỉnh tăng'
                    WHEN ih.transaction = 'ADJ-OUT' THEN 'Điều chỉnh giảm'
                END AS transactionType,
                ih.canceled,
                ih.ref_code AS refCode,
                ih.ref_type AS refType
            FROM scm_inv_service.inv_header ih
            JOIN scm_inv_service.inv_transaction it
                ON ih.id = it.inv_header_id
                AND it.company_id = :#{#filter.companyId}
            LEFT JOIN scm_inv_service.lot_transaction lt
                ON it.id = lt.inv_transaction_id
                AND lt.company_id = :#{#filter.companyId}
            JOIN scm_inv_service.item item ON item.id = it.item_id
            LEFT JOIN scm_inv_service.lot_master lot ON lot.id = lt.lot_id
            JOIN scm_inv_service.site site ON site.id = lt.site_id
            JOIN scm_inv_service.warehouse warehouse ON warehouse.id = lt.warehouse_id
            WHERE ih.company_id = :#{#filter.companyId}
              AND ih.status = 1
              AND ih.transaction IN ('ADJ-IN','ADJ-OUT')
              AND (:#{#filter.itemIdList == null || #filter.itemIdList.isEmpty()} = true OR item.id IN (:#{#filter.itemIdList}))
              AND (:#{#filter.itemNameList == null || #filter.itemNameList.isEmpty()} = true OR item.name IN (:#{#filter.itemNameList}))
              AND (:#{#filter.siteIdList == null || #filter.siteIdList.isEmpty()} = true OR site.id IN (:#{#filter.siteIdList}))
              AND (:#{#filter.warehouseIdList == null || #filter.warehouseIdList.isEmpty()} = true OR warehouse.id IN (:#{#filter.warehouseIdList}))
              AND (:#{#filter.startDate == null} = true OR ih.trans_date >= :#{#filter.startDate})
              AND (:#{#filter.endDate == null} = true OR ih.trans_date < :#{#filter.endDate})
            """, nativeQuery = true)
    List<InvHeaderResponse> loadAdjustmentByFilter(@Param("filter") InvHeaderFilter filter);
    */

    @Query(value = """
            WITH md_items AS (
                SELECT id, name, pricing_method
                FROM jsonb_to_recordset(CAST(:catalog AS jsonb))
                    AS item(id bigint, name varchar, pricing_method varchar)
            )
            SELECT
                it.item_id AS itemId,
                ih.code             AS transactionCode,
                ih.document_no      AS documentNo,
                ih.trans_date       AS transDate,
                lot.id AS lotId,
                lt.site_id AS siteId,
                lt.warehouse_id AS warehouseId,
                it.credit          AS credit,
                it.debit            AS debit,
                CASE
                    WHEN ih.transaction = 'ADJ-IN' THEN lt.quantity
                    WHEN ih.transaction = 'ADJ-OUT' THEN lt.quantity
                END AS quantity,
                COALESCE(it.unit_cost, 0) AS unitCost,
                CASE
                    WHEN ih.transaction = 'ADJ-IN' THEN it.total_amount
                    WHEN ih.transaction = 'ADJ-OUT' THEN it.total_amount
                END AS totalAmount,
                CASE
                    WHEN ih.transaction = 'ADJ-IN' THEN 'Điều chỉnh tăng'
                    WHEN ih.transaction = 'ADJ-OUT' THEN 'Điều chỉnh giảm'
                END AS transactionType,
                ih.canceled,
                ih.ref_code AS refCode,
                ih.ref_type AS refType
            FROM scm_inv_service.inv_header ih
            JOIN scm_inv_service.inv_transaction it
                ON ih.id = it.inv_header_id
                AND it.company_id = :#{#filter.companyId}
            LEFT JOIN scm_inv_service.lot_transaction lt
                ON it.id = lt.inv_transaction_id
                AND lt.company_id = :#{#filter.companyId}
            JOIN md_items item ON item.id = it.item_id
            LEFT JOIN scm_inv_service.lot_master lot ON lot.id = lt.lot_id
            WHERE ih.company_id = :#{#filter.companyId}
              AND ih.status = 1
              AND ih.transaction IN ('ADJ-IN','ADJ-OUT')
              AND (:#{#filter.itemIdList == null || #filter.itemIdList.isEmpty()} = true OR it.item_id IN (:#{#filter.itemIdList}))
              AND (:#{#filter.itemNameList == null || #filter.itemNameList.isEmpty()} = true OR item.name IN (:#{#filter.itemNameList}))
              AND (:#{#filter.siteIdList == null || #filter.siteIdList.isEmpty()} = true OR lt.site_id IN (:#{#filter.siteIdList}))
              AND (:#{#filter.warehouseIdList == null || #filter.warehouseIdList.isEmpty()} = true OR lt.warehouse_id IN (:#{#filter.warehouseIdList}))
              AND (:#{#filter.startDate == null} = true OR ih.trans_date >= :#{#filter.startDate})
              AND (:#{#filter.endDate == null} = true OR ih.trans_date < :#{#filter.endDate})
            """, nativeQuery = true)
    List<InvHeaderResponse> loadAdjustmentByFilter(@Param("filter") InvHeaderFilter filter, @Param("catalog") String catalog);

    // điều chỉnh kiểm kê (theo filter)
    /** Giai đoạn 2: query cũ đọc danh mục Kho, giữ đối chiếu trước khi xóa.
    @Query(value = """
            SELECT
                item.id AS itemId,
                ih.code             AS transactionCode,
                ih.document_no      AS documentNo,
                ih.trans_date       AS transDate,
                lot.id AS lotId,
                site.id AS siteId,
                warehouse.id AS warehouseId,
                it.credit          AS credit,
                it.debit            AS debit,
                CASE
                    WHEN ih.transaction = 'ADJ-IN' THEN lt.quantity
                    WHEN ih.transaction = 'ADJ-OUT' THEN -lt.quantity
                END AS quantity,
                COALESCE(lt.unit_cost, 0) AS unitCost,
                CASE
                    WHEN ih.transaction = 'ADJ-IN' THEN (lt.quantity * lt.unit_cost)
                    WHEN ih.transaction = 'ADJ-OUT' THEN -(lt.quantity * lt.unit_cost)
                END AS totalAmount,
                CASE
                    WHEN ih.transaction = 'ADJ-IN' THEN 'Điều chỉnh tăng'
                    WHEN ih.transaction = 'ADJ-OUT' THEN 'Điều chỉnh giảm'
                END AS transactionType,
                ih.canceled,
                ih.ref_code AS refCode,
                ih.ref_type AS refType
            FROM scm_inv_service.inv_header ih
            JOIN scm_inv_service.inv_transaction it
                ON ih.id = it.inv_header_id
                AND it.company_id = :#{#filter.companyId}
            INNER JOIN scm_inv_service.inv_audit ia
                ON ih.ref_code = ia.code
            INNER JOIN scm_inv_service.lot_transaction lt
                ON ih.id = lt.inv_header_id
                AND lt.company_id = :#{#filter.companyId}
            JOIN scm_inv_service.item item ON item.id = lt.item_id
            LEFT JOIN scm_inv_service.lot_master lot ON lot.id = lt.lot_id
            JOIN scm_inv_service.site site ON site.id = lt.site_id
            JOIN scm_inv_service.warehouse warehouse ON warehouse.id = lt.warehouse_id
            WHERE ih.company_id = :#{#filter.companyId}
              AND ih.status = 1
              AND ih.transaction IN ('ADJ-IN', 'ADJ-OUT')
              AND (:#{#filter.itemIdList == null || #filter.itemIdList.isEmpty()} = true OR item.id IN (:#{#filter.itemIdList}))
              AND (:#{#filter.itemNameList == null || #filter.itemNameList.isEmpty()} = true OR item.name IN (:#{#filter.itemNameList}))
              AND (:#{#filter.siteIdList == null || #filter.siteIdList.isEmpty()} = true OR site.id IN (:#{#filter.siteIdList}))
              AND (:#{#filter.warehouseIdList == null || #filter.warehouseIdList.isEmpty()} = true OR warehouse.id IN (:#{#filter.warehouseIdList}))
              AND (:#{#filter.startDate == null} = true OR ih.trans_date >= :#{#filter.startDate})
              AND (:#{#filter.endDate == null} = true OR ih.trans_date < :#{#filter.endDate})
            """, nativeQuery = true)
    List<InvHeaderResponse> loadStockTakeAdjustmentByFilter(@Param("filter") InvHeaderFilter filter);
    */

    @Query(value = """
            WITH md_items AS (
                SELECT id, name, pricing_method
                FROM jsonb_to_recordset(CAST(:catalog AS jsonb))
                    AS item(id bigint, name varchar, pricing_method varchar)
            )
            SELECT
                lt.item_id AS itemId,
                ih.code             AS transactionCode,
                ih.document_no      AS documentNo,
                ih.trans_date       AS transDate,
                lot.id AS lotId,
                lt.site_id AS siteId,
                lt.warehouse_id AS warehouseId,
                it.credit          AS credit,
                it.debit            AS debit,
                CASE
                    WHEN ih.transaction = 'ADJ-IN' THEN lt.quantity
                    WHEN ih.transaction = 'ADJ-OUT' THEN -lt.quantity
                END AS quantity,
                COALESCE(lt.unit_cost, 0) AS unitCost,
                CASE
                    WHEN ih.transaction = 'ADJ-IN' THEN (lt.quantity * lt.unit_cost)
                    WHEN ih.transaction = 'ADJ-OUT' THEN -(lt.quantity * lt.unit_cost)
                END AS totalAmount,
                CASE
                    WHEN ih.transaction = 'ADJ-IN' THEN 'Điều chỉnh tăng'
                    WHEN ih.transaction = 'ADJ-OUT' THEN 'Điều chỉnh giảm'
                END AS transactionType,
                ih.canceled,
                ih.ref_code AS refCode,
                ih.ref_type AS refType
            FROM scm_inv_service.inv_header ih
            JOIN scm_inv_service.inv_transaction it
                ON ih.id = it.inv_header_id
                AND it.company_id = :#{#filter.companyId}
            INNER JOIN scm_inv_service.inv_audit ia
                ON ih.ref_code = ia.code
            INNER JOIN scm_inv_service.lot_transaction lt
                ON ih.id = lt.inv_header_id
                AND lt.company_id = :#{#filter.companyId}
            JOIN md_items item ON item.id = lt.item_id
            LEFT JOIN scm_inv_service.lot_master lot ON lot.id = lt.lot_id
            WHERE ih.company_id = :#{#filter.companyId}
              AND ih.status = 1
              AND ih.transaction IN ('ADJ-IN', 'ADJ-OUT')
              AND (:#{#filter.itemIdList == null || #filter.itemIdList.isEmpty()} = true OR lt.item_id IN (:#{#filter.itemIdList}))
              AND (:#{#filter.itemNameList == null || #filter.itemNameList.isEmpty()} = true OR item.name IN (:#{#filter.itemNameList}))
              AND (:#{#filter.siteIdList == null || #filter.siteIdList.isEmpty()} = true OR lt.site_id IN (:#{#filter.siteIdList}))
              AND (:#{#filter.warehouseIdList == null || #filter.warehouseIdList.isEmpty()} = true OR lt.warehouse_id IN (:#{#filter.warehouseIdList}))
              AND (:#{#filter.startDate == null} = true OR ih.trans_date >= :#{#filter.startDate})
              AND (:#{#filter.endDate == null} = true OR ih.trans_date < :#{#filter.endDate})
            """, nativeQuery = true)
    List<InvHeaderResponse> loadStockTakeAdjustmentByFilter(@Param("filter") InvHeaderFilter filter, @Param("catalog") String catalog);

    // điều chuyển (theo filter)
    /** Giai đoạn 2: query cũ đọc danh mục Kho, giữ đối chiếu trước khi xóa.
    @Query(value = """
            SELECT
                item.id AS itemId,
                ih.code             AS transactionCode,
                ih.document_no      AS documentNo,
                ih.trans_date       AS transDate,
                lot.id AS lotId,
                site.id AS siteId,
                warehouse.id AS warehouseId,
                it.credit          AS credit,
                it.debit            AS debit,
                CASE
                    WHEN UPPER(lt.ref_type) = 'SOURCE' THEN lt.quantity
                    WHEN UPPER(lt.ref_type) = 'TARGET' THEN lt.quantity
                END AS quantity,
                COALESCE(lt.unit_cost, 0) AS unitCost,
                CASE
                    WHEN UPPER(lt.ref_type) = 'SOURCE' THEN (lt.quantity * lt.unit_cost)
                    WHEN UPPER(lt.ref_type) = 'TARGET' THEN (lt.quantity * lt.unit_cost)
                END AS totalAmount,
                CASE
                    WHEN UPPER(lt.ref_type) = 'SOURCE' THEN 'Điều chuyển từ'
                    WHEN UPPER(lt.ref_type) = 'TARGET' THEN 'Điều chuyển đến'
                END AS transactionType,
                ih.canceled,
                ih.ref_code AS refCode,
                ih.ref_type AS refType
            FROM scm_inv_service.inv_header ih
            JOIN scm_inv_service.lot_transaction lt
                ON lt.inv_header_id = ih.id
                AND lt.company_id = ih.company_id
                AND lt.status <> 0
            LEFT JOIN scm_inv_service.inv_transaction it
                ON it.id = lt.inv_transaction_id
                AND it.company_id = lt.company_id
            JOIN scm_inv_service.item item ON item.id = lt.item_id AND item.company_id = ih.company_id
            LEFT JOIN scm_inv_service.lot_master lot ON lot.id = lt.lot_id AND lot.company_id = ih.company_id
            JOIN scm_inv_service.site site ON site.id = lt.site_id AND site.company_id = ih.company_id
            JOIN scm_inv_service.warehouse warehouse ON warehouse.id = lt.warehouse_id AND warehouse.company_id = ih.company_id
            WHERE ih.company_id = :#{#filter.companyId}
              AND ih.status = 1
              AND (it.id IS NULL OR it.status <> 0)
              AND ih.transaction = 'TRANSFER'
              AND (:#{#filter.itemIdList == null || #filter.itemIdList.isEmpty()} = true OR item.id IN (:#{#filter.itemIdList}))
              AND (:#{#filter.itemNameList == null || #filter.itemNameList.isEmpty()} = true OR item.name IN (:#{#filter.itemNameList}))
              AND (:#{#filter.siteIdList == null || #filter.siteIdList.isEmpty()} = true OR site.id IN (:#{#filter.siteIdList}))
              AND (:#{#filter.warehouseIdList == null || #filter.warehouseIdList.isEmpty()} = true OR warehouse.id IN (:#{#filter.warehouseIdList}))
              AND (:#{#filter.startDate == null} = true OR ih.trans_date >= :#{#filter.startDate})
              AND (:#{#filter.endDate == null} = true OR ih.trans_date < :#{#filter.endDate})
            """, nativeQuery = true)
    List<InvHeaderResponse> loadTransferByFilter(@Param("filter") InvHeaderFilter filter);
    */

    @Query(value = """
            WITH md_items AS (
                SELECT id, name, pricing_method
                FROM jsonb_to_recordset(CAST(:catalog AS jsonb))
                    AS item(id bigint, name varchar, pricing_method varchar)
            )
            SELECT
                lt.item_id AS itemId,
                ih.code             AS transactionCode,
                ih.document_no      AS documentNo,
                ih.trans_date       AS transDate,
                lot.id AS lotId,
                lt.site_id AS siteId,
                lt.warehouse_id AS warehouseId,
                it.credit          AS credit,
                it.debit            AS debit,
                CASE
                    WHEN UPPER(lt.ref_type) = 'SOURCE' THEN lt.quantity
                    WHEN UPPER(lt.ref_type) = 'TARGET' THEN lt.quantity
                END AS quantity,
                COALESCE(lt.unit_cost, 0) AS unitCost,
                CASE
                    WHEN UPPER(lt.ref_type) = 'SOURCE' THEN (lt.quantity * lt.unit_cost)
                    WHEN UPPER(lt.ref_type) = 'TARGET' THEN (lt.quantity * lt.unit_cost)
                END AS totalAmount,
                CASE
                    WHEN UPPER(lt.ref_type) = 'SOURCE' THEN 'Điều chuyển từ'
                    WHEN UPPER(lt.ref_type) = 'TARGET' THEN 'Điều chuyển đến'
                END AS transactionType,
                ih.canceled,
                ih.ref_code AS refCode,
                ih.ref_type AS refType
            FROM scm_inv_service.inv_header ih
            JOIN scm_inv_service.lot_transaction lt
                ON lt.inv_header_id = ih.id
                AND lt.company_id = ih.company_id
                AND lt.status <> 0
            LEFT JOIN scm_inv_service.inv_transaction it
                ON it.id = lt.inv_transaction_id
                AND it.company_id = lt.company_id
            JOIN md_items item ON item.id = lt.item_id
            LEFT JOIN scm_inv_service.lot_master lot ON lot.id = lt.lot_id AND lot.company_id = ih.company_id
            WHERE ih.company_id = :#{#filter.companyId}
              AND ih.status = 1
              AND (it.id IS NULL OR it.status <> 0)
              AND ih.transaction = 'TRANSFER'
              AND (:#{#filter.itemIdList == null || #filter.itemIdList.isEmpty()} = true OR lt.item_id IN (:#{#filter.itemIdList}))
              AND (:#{#filter.itemNameList == null || #filter.itemNameList.isEmpty()} = true OR item.name IN (:#{#filter.itemNameList}))
              AND (:#{#filter.siteIdList == null || #filter.siteIdList.isEmpty()} = true OR lt.site_id IN (:#{#filter.siteIdList}))
              AND (:#{#filter.warehouseIdList == null || #filter.warehouseIdList.isEmpty()} = true OR lt.warehouse_id IN (:#{#filter.warehouseIdList}))
              AND (:#{#filter.startDate == null} = true OR ih.trans_date >= :#{#filter.startDate})
              AND (:#{#filter.endDate == null} = true OR ih.trans_date < :#{#filter.endDate})
            """, nativeQuery = true)
    List<InvHeaderResponse> loadTransferByFilter(@Param("filter") InvHeaderFilter filter, @Param("catalog") String catalog);

    // tach lô (theo filter)
    /** Giai đoạn 2: query cũ đọc danh mục Kho, giữ đối chiếu trước khi xóa.
    @Query(value = """
            SELECT
                item.id AS itemId,
                ih.code             AS transactionCode,
                ih.document_no      AS documentNo,
                lh.trans_date       AS transDate,
                lot.id AS lotId,
                site.id AS siteId,
                warehouse.id AS warehouseId,
                it.credit          AS credit,
                it.debit            AS debit,
                CASE
                    WHEN lh.action = 'SPLIT' AND lh.command = 'DECREASE' THEN lh.quantity
                    WHEN lh.action = 'SPLIT' AND lh.command = 'INCREASE' THEN lh.quantity
                END AS quantity,
                COALESCE(lh.unit_cost, 0) AS unitCost,
                CASE
                    WHEN lh.action = 'SPLIT' AND lh.command = 'DECREASE' THEN lh.total_amount
                    WHEN lh.action = 'SPLIT' AND lh.command = 'INCREASE' THEN lh.total_amount
                END AS totalAmount,
                CASE
                    WHEN lh.action = 'SPLIT' AND lh.command = 'DECREASE' THEN 'Tách lô giảm'
                    WHEN lh.action = 'SPLIT' AND lh.command = 'INCREASE' THEN 'Lô tách mới'
                END AS transactionType,
                ih.canceled,
                ih.ref_code AS refCode,
                ih.ref_type AS refType
            FROM scm_inv_service.inv_header ih
            JOIN scm_inv_service.inv_transaction it
                ON ih.id = it.inv_header_id
                AND it.company_id = :#{#filter.companyId}
            INNER JOIN scm_inv_service.lot_master lot
                ON ih.id = lot.inv_header_id
                AND lot.company_id = :#{#filter.companyId}
            INNER JOIN scm_inv_service.lot_history lh
                ON lot.id = lh.lot_id
                AND lot.item_id = lh.item_id
                AND lh.action = 'SPLIT'
                AND lh.company_id = :#{#filter.companyId}
            JOIN scm_inv_service.item item ON item.id = lh.item_id
            JOIN scm_inv_service.site site ON site.id = lh.site_id
            JOIN scm_inv_service.warehouse warehouse ON warehouse.id = lh.warehouse_id
            WHERE ih.company_id = :#{#filter.companyId}
              AND ih.status = 1
              AND ih.transaction = 'GR'
              AND (:#{#filter.itemIdList == null || #filter.itemIdList.isEmpty()} = true OR item.id IN (:#{#filter.itemIdList}))
              AND (:#{#filter.itemNameList == null || #filter.itemNameList.isEmpty()} = true OR item.name IN (:#{#filter.itemNameList}))
              AND (:#{#filter.siteIdList == null || #filter.siteIdList.isEmpty()} = true OR site.id IN (:#{#filter.siteIdList}))
              AND (:#{#filter.warehouseIdList == null || #filter.warehouseIdList.isEmpty()} = true OR warehouse.id IN (:#{#filter.warehouseIdList}))
              AND (:#{#filter.startDate == null} = true OR lh.trans_date >= :#{#filter.startDate})
              AND (:#{#filter.endDate == null} = true OR lh.trans_date < :#{#filter.endDate})
            """, nativeQuery = true)
    List<InvHeaderResponse> loadLotSplitByFilter(@Param("filter") InvHeaderFilter filter);
    */

    @Query(value = """
            WITH md_items AS (
                SELECT id, name, pricing_method
                FROM jsonb_to_recordset(CAST(:catalog AS jsonb))
                    AS item(id bigint, name varchar, pricing_method varchar)
            )
            SELECT
                lh.item_id AS itemId,
                ih.code             AS transactionCode,
                ih.document_no      AS documentNo,
                lh.trans_date       AS transDate,
                lot.id AS lotId,
                lh.site_id AS siteId,
                lh.warehouse_id AS warehouseId,
                it.credit          AS credit,
                it.debit            AS debit,
                CASE
                    WHEN lh.action = 'SPLIT' AND lh.command = 'DECREASE' THEN lh.quantity
                    WHEN lh.action = 'SPLIT' AND lh.command = 'INCREASE' THEN lh.quantity
                END AS quantity,
                COALESCE(lh.unit_cost, 0) AS unitCost,
                CASE
                    WHEN lh.action = 'SPLIT' AND lh.command = 'DECREASE' THEN lh.total_amount
                    WHEN lh.action = 'SPLIT' AND lh.command = 'INCREASE' THEN lh.total_amount
                END AS totalAmount,
                CASE
                    WHEN lh.action = 'SPLIT' AND lh.command = 'DECREASE' THEN 'Tách lô giảm'
                    WHEN lh.action = 'SPLIT' AND lh.command = 'INCREASE' THEN 'Lô tách mới'
                END AS transactionType,
                ih.canceled,
                ih.ref_code AS refCode,
                ih.ref_type AS refType
            FROM scm_inv_service.inv_header ih
            JOIN scm_inv_service.inv_transaction it
                ON ih.id = it.inv_header_id
                AND it.company_id = :#{#filter.companyId}
            INNER JOIN scm_inv_service.lot_master lot
                ON ih.id = lot.inv_header_id
                AND lot.company_id = :#{#filter.companyId}
            INNER JOIN scm_inv_service.lot_history lh
                ON lot.id = lh.lot_id
                AND lot.item_id = lh.item_id
                AND lh.action = 'SPLIT'
                AND lh.company_id = :#{#filter.companyId}
            JOIN md_items item ON item.id = lh.item_id
            WHERE ih.company_id = :#{#filter.companyId}
              AND ih.status = 1
              AND ih.transaction = 'GR'
              AND (:#{#filter.itemIdList == null || #filter.itemIdList.isEmpty()} = true OR lh.item_id IN (:#{#filter.itemIdList}))
              AND (:#{#filter.itemNameList == null || #filter.itemNameList.isEmpty()} = true OR item.name IN (:#{#filter.itemNameList}))
              AND (:#{#filter.siteIdList == null || #filter.siteIdList.isEmpty()} = true OR lh.site_id IN (:#{#filter.siteIdList}))
              AND (:#{#filter.warehouseIdList == null || #filter.warehouseIdList.isEmpty()} = true OR lh.warehouse_id IN (:#{#filter.warehouseIdList}))
              AND (:#{#filter.startDate == null} = true OR lh.trans_date >= :#{#filter.startDate})
              AND (:#{#filter.endDate == null} = true OR lh.trans_date < :#{#filter.endDate})
            """, nativeQuery = true)
    List<InvHeaderResponse> loadLotSplitByFilter(@Param("filter") InvHeaderFilter filter, @Param("catalog") String catalog);

    // dieu_chuyen_gop (theo filter)
    /** Giai đoạn 2: query cũ đọc danh mục Kho, giữ đối chiếu trước khi xóa.
    @Query(value = """
            SELECT
                item.id AS itemId,
                ih.code             AS transactionCode,
                ih.document_no      AS documentNo,
                lh.trans_date       AS transDate,
                lot.id AS lotId,
                site.id AS siteId,
                warehouse.id AS warehouseId,
                it.credit          AS credit,
                it.debit            AS debit,
                CASE
                    WHEN lh.action = 'MERGE' AND lh.command = 'DECREASE' THEN lh.quantity
                    WHEN lh.action = 'MERGE' AND lh.command = 'INCREASE' THEN lh.quantity
                END AS quantity,
                COALESCE(lh.unit_cost, 0) AS unitCost,
                CASE
                    WHEN lh.action = 'MERGE' AND lh.command = 'DECREASE' THEN lh.total_amount
                    WHEN lh.action = 'MERGE' AND lh.command = 'INCREASE' THEN lh.total_amount
                END AS totalAmount,
                CASE
                    WHEN lh.action = 'MERGE' AND lh.command = 'DECREASE' THEN 'Gộp lô giảm'
                    WHEN lh.action = 'MERGE' AND lh.command = 'INCREASE' THEN 'Gộp lô tăng'
                END AS transactionType,
                ih.canceled,
                ih.ref_code AS refCode,
                ih.ref_type AS refType
            FROM scm_inv_service.inv_header ih
            JOIN scm_inv_service.inv_transaction it
                ON ih.id = it.inv_header_id
                AND it.company_id = :#{#filter.companyId}
            INNER JOIN scm_inv_service.lot_master lot
                ON ih.id = lot.inv_header_id
                AND lot.company_id = :#{#filter.companyId}
            INNER JOIN scm_inv_service.lot_history lh
                ON lot.id = lh.lot_id
                AND lot.item_id = lh.item_id
                AND lh.action = 'MERGE'
                AND lh.company_id = :#{#filter.companyId}
            JOIN scm_inv_service.item item ON item.id = lh.item_id
            JOIN scm_inv_service.site site ON site.id = lh.site_id
            JOIN scm_inv_service.warehouse warehouse ON warehouse.id = lh.warehouse_id
            WHERE ih.company_id = :#{#filter.companyId}
              AND ih.status = 1
              AND (:#{#filter.itemIdList == null || #filter.itemIdList.isEmpty()} = true OR item.id IN (:#{#filter.itemIdList}))
              AND (:#{#filter.itemNameList == null || #filter.itemNameList.isEmpty()} = true OR item.name IN (:#{#filter.itemNameList}))
              AND (:#{#filter.siteIdList == null || #filter.siteIdList.isEmpty()} = true OR site.id IN (:#{#filter.siteIdList}))
              AND (:#{#filter.warehouseIdList == null || #filter.warehouseIdList.isEmpty()} = true OR warehouse.id IN (:#{#filter.warehouseIdList}))
              AND (:#{#filter.startDate == null} = true OR lh.trans_date >= :#{#filter.startDate})
              AND (:#{#filter.endDate == null} = true OR lh.trans_date < :#{#filter.endDate})
            """, nativeQuery = true)
    List<InvHeaderResponse> loadTransferMergeByFilter(@Param("filter") InvHeaderFilter filter);
    */

    @Query(value = """
            WITH md_items AS (
                SELECT id, name, pricing_method
                FROM jsonb_to_recordset(CAST(:catalog AS jsonb))
                    AS item(id bigint, name varchar, pricing_method varchar)
            )
            SELECT
                lh.item_id AS itemId,
                ih.code             AS transactionCode,
                ih.document_no      AS documentNo,
                lh.trans_date       AS transDate,
                lot.id AS lotId,
                lh.site_id AS siteId,
                lh.warehouse_id AS warehouseId,
                it.credit          AS credit,
                it.debit            AS debit,
                CASE
                    WHEN lh.action = 'MERGE' AND lh.command = 'DECREASE' THEN lh.quantity
                    WHEN lh.action = 'MERGE' AND lh.command = 'INCREASE' THEN lh.quantity
                END AS quantity,
                COALESCE(lh.unit_cost, 0) AS unitCost,
                CASE
                    WHEN lh.action = 'MERGE' AND lh.command = 'DECREASE' THEN lh.total_amount
                    WHEN lh.action = 'MERGE' AND lh.command = 'INCREASE' THEN lh.total_amount
                END AS totalAmount,
                CASE
                    WHEN lh.action = 'MERGE' AND lh.command = 'DECREASE' THEN 'Gộp lô giảm'
                    WHEN lh.action = 'MERGE' AND lh.command = 'INCREASE' THEN 'Gộp lô tăng'
                END AS transactionType,
                ih.canceled,
                ih.ref_code AS refCode,
                ih.ref_type AS refType
            FROM scm_inv_service.inv_header ih
            JOIN scm_inv_service.inv_transaction it
                ON ih.id = it.inv_header_id
                AND it.company_id = :#{#filter.companyId}
            INNER JOIN scm_inv_service.lot_master lot
                ON ih.id = lot.inv_header_id
                AND lot.company_id = :#{#filter.companyId}
            INNER JOIN scm_inv_service.lot_history lh
                ON lot.id = lh.lot_id
                AND lot.item_id = lh.item_id
                AND lh.action = 'MERGE'
                AND lh.company_id = :#{#filter.companyId}
            JOIN md_items item ON item.id = lh.item_id
            WHERE ih.company_id = :#{#filter.companyId}
              AND ih.status = 1
              AND (:#{#filter.itemIdList == null || #filter.itemIdList.isEmpty()} = true OR lh.item_id IN (:#{#filter.itemIdList}))
              AND (:#{#filter.itemNameList == null || #filter.itemNameList.isEmpty()} = true OR item.name IN (:#{#filter.itemNameList}))
              AND (:#{#filter.siteIdList == null || #filter.siteIdList.isEmpty()} = true OR lh.site_id IN (:#{#filter.siteIdList}))
              AND (:#{#filter.warehouseIdList == null || #filter.warehouseIdList.isEmpty()} = true OR lh.warehouse_id IN (:#{#filter.warehouseIdList}))
              AND (:#{#filter.startDate == null} = true OR lh.trans_date >= :#{#filter.startDate})
              AND (:#{#filter.endDate == null} = true OR lh.trans_date < :#{#filter.endDate})
            """, nativeQuery = true)
    List<InvHeaderResponse> loadTransferMergeByFilter(@Param("filter") InvHeaderFilter filter, @Param("catalog") String catalog);

    @Query("""
        SELECT ih
        FROM InvHeader ih
        WHERE ih.companyId = :cid
          AND ih.id = :id
        """)
    Optional<InvHeader> getByIdMobile(
            @Param("cid") Long cid,
            @Param("id") Long id
    );


    @Query("""
            SELECT ih
            FROM InvHeader ih
            WHERE ih.companyId = :companyId
              AND ih.status = 1
              AND ih.transaction = 'GR'
              AND COALESCE(ih.canceled, FALSE) = FALSE
              AND COALESCE(ih.refType, '') <> 'DOCUMENT-CANCEL'
              AND NOT EXISTS (
                    SELECT 1
                    FROM InvHeader c
                    WHERE c.companyId = ih.companyId
                      AND c.refType = 'DOCUMENT-CANCEL'
                      AND c.refCode = ih.code
              )
              AND (CAST(:fromDate AS timestamp) IS NULL OR ih.documentDate >= :fromDate)
              AND (CAST(:toDate AS timestamp) IS NULL OR ih.documentDate <= :toDate)
              AND (:hasCodes = FALSE OR ih.code IN :codes)
              AND (:hasKeyword = FALSE OR (
                    LOWER(ih.code) LIKE LOWER(CONCAT('%', :keyword, '%'))
                    OR LOWER(COALESCE(ih.documentNo, '')) LIKE LOWER(CONCAT('%', :keyword, '%'))
                    OR LOWER(COALESCE(ih.description, '')) LIKE LOWER(CONCAT('%', :keyword, '%'))
              ))
            ORDER BY ih.documentDate DESC, ih.code DESC
            """)
    List<InvHeader> findApprovedReceiptsForInvoice(
            @Param("companyId") Long companyId,
            @Param("fromDate") Instant fromDate,
            @Param("toDate") Instant toDate,
            @Param("hasCodes") boolean hasCodes,
            @Param("codes") Set<String> codes,
            @Param("hasKeyword") boolean hasKeyword,
            @Param("keyword") String keyword
    );

    @Query("""
            SELECT ih
            FROM InvHeader ih
            WHERE ih.companyId = :companyId
              AND ih.status = 1
              AND ih.transaction = 'GI'
              AND COALESCE(ih.canceled, FALSE) = FALSE
              AND COALESCE(ih.refType, '') <> 'DOCUMENT-CANCEL'
              AND NOT EXISTS (
                    SELECT 1
                    FROM InvHeader c
                    WHERE c.companyId = ih.companyId
                      AND c.refType = 'DOCUMENT-CANCEL'
                      AND c.refCode = ih.code
              )
              AND (CAST(:fromDate AS timestamp) IS NULL OR ih.documentDate >= :fromDate)
              AND (CAST(:toDate AS timestamp) IS NULL OR ih.documentDate <= :toDate)
              AND (:hasCodes = FALSE OR ih.code IN :codes)
              AND (:hasKeyword = FALSE OR (
                    LOWER(ih.code) LIKE LOWER(CONCAT('%', :keyword, '%'))
                    OR LOWER(COALESCE(ih.documentNo, '')) LIKE LOWER(CONCAT('%', :keyword, '%'))
                    OR LOWER(COALESCE(ih.description, '')) LIKE LOWER(CONCAT('%', :keyword, '%'))
              ))
            ORDER BY ih.documentDate DESC, ih.code DESC
            """)
    List<InvHeader> findApprovedIssuesForInvoice(
            @Param("companyId") Long companyId,
            @Param("fromDate") Instant fromDate,
            @Param("toDate") Instant toDate,
            @Param("hasCodes") boolean hasCodes,
            @Param("codes") Set<String> codes,
            @Param("hasKeyword") boolean hasKeyword,
            @Param("keyword") String keyword
    );

    /**
    @Query("""
            SELECT ih
            FROM InvHeader ih
            WHERE ih.companyId = :companyId
              AND ih.status = 1
              AND ih.transaction = 'GI'
              AND COALESCE(ih.canceled, FALSE) = FALSE
              AND COALESCE(ih.refType, '') <> 'DOCUMENT-CANCEL'
              AND NOT EXISTS (
                    SELECT 1
                    FROM InvHeader c
                    WHERE c.companyId = ih.companyId
                      AND c.refType = 'DOCUMENT-CANCEL'
                      AND c.refCode = ih.code
              )
              AND (CAST(:fromDate AS timestamp) IS NULL OR ih.documentDate >= :fromDate)
              AND (CAST(:toDate AS timestamp) IS NULL OR ih.documentDate <= :toDate)
              AND (:hasCodes = FALSE OR ih.code IN :codes)
              AND (:hasKeyword = FALSE OR (
                    LOWER(ih.code) LIKE LOWER(CONCAT('%', :keyword, '%'))
                    OR LOWER(COALESCE(ih.documentNo, '')) LIKE LOWER(CONCAT('%', :keyword, '%'))
                    OR LOWER(COALESCE(ih.description, '')) LIKE LOWER(CONCAT('%', :keyword, '%'))
              ))
            ORDER BY ih.documentDate DESC, ih.code DESC
            """)
    List<InvHeader> findApprovedIssuesForInvoice(
            @Param("companyId") Long companyId,
            @Param("fromDate") Instant fromDate,
            @Param("toDate") Instant toDate,
            @Param("hasCodes") boolean hasCodes,
            @Param("codes") Set<String> codes,
            @Param("hasKeyword") boolean hasKeyword,
            @Param("keyword") String keyword
    );

    @Query("""
        SELECT NEW com.xdp.scm_inv.sdk.dto.PrdProdReceiptLineDTO(
            it.id,
            ih.id,
            ih.code,
            ih.transType,
            ih.status,
            ih.transDate,
            ih.documentDate,
            ih.productionOrderId,
            ih.productionOrderCode,
            it.itemId,
            i.code,
            i.name,
            it.quantity,
            it.unit,
            it.siteId,
            it.warehouseId,
            it.unitCost
        )
        FROM InvHeader ih
        JOIN InvTransaction it
            ON it.invHeaderId = ih.id
        LEFT JOIN Item i
            ON i.id = it.itemId
        WHERE ih.companyId = :companyId
          AND ih.status = 1
          AND ih.transType = 'GR-PROD'
          AND ih.refType = 'MRP-INV-REQ'
          AND ih.transDate >= :fromDate
          AND ih.transDate <= :toDate
          AND (:itemId IS NULL OR it.itemId = :itemId)
        ORDER BY ih.transDate ASC, ih.code ASC
        """)
    List<PrdProdReceiptLineDTO> findPrdProdReceipts(@Param("companyId") Long companyId,
                                                    @Param("fromDate") Instant fromDate,
                                                    @Param("toDate") Instant toDate,
                                                    @Param("itemId") Long itemId);
    */

    @Query("""
        SELECT NEW com.xdp.scm_inv.sdk.dto.PrdProdReceiptLineDTO(
            it.id,
            ih.id,
            ih.code,
            ih.transType,
            ih.status,
            ih.transDate,
            ih.documentDate,
            ih.productionOrderId,
            ih.productionOrderCode,
            it.itemId,
            it.quantity,
            it.unit,
            it.siteId,
            it.warehouseId,
            it.unitCost
        )
        FROM InvHeader ih
        JOIN InvTransaction it
            ON it.invHeaderId = ih.id AND it.companyId = ih.companyId
        WHERE ih.companyId = :companyId
          AND ih.status = 1
          AND ih.transType = 'GR-PROD'
          AND ih.refType = 'MRP-INV-REQ'
          AND ih.transDate >= :fromDate
          AND ih.transDate <= :toDate
          AND (:itemId IS NULL OR it.itemId = :itemId)
        ORDER BY ih.transDate ASC, ih.code ASC
        """)
    List<PrdProdReceiptLineDTO> findPrdProdReceipts(@Param("companyId") Long companyId,
                                                    @Param("fromDate") Instant fromDate,
                                                    @Param("toDate") Instant toDate,
                                                    @Param("itemId") Long itemId);

}
