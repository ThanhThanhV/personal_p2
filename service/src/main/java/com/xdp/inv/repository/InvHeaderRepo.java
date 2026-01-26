package com.xdp.inv.repository;

import com.xdp.inv.dto.response.TaskCountResponse;
import com.xdp.inv.model.InvHeader;
import com.xdp.lib.repo.BaseRepo;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import jakarta.persistence.TemporalType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.Temporal;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.util.Date;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;

@Repository
public interface InvHeaderRepo extends BaseRepo<InvHeader, Long> {

    Optional<InvHeader> findByCompanyIdAndId(Long cid, Long id);

    Optional<InvHeader> findByCompanyIdAndCode(Long cid, String code);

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

    boolean existsAllByCompanyIdAndCode(Long cid, String code);

    Stream<InvHeader> findByCompanyIdAndIdIn(Long cid, Set<Long> ids);

    @Query("""
            SELECT ih FROM InvHeader ih
            WHERE ih.companyId = :cid
                AND (
                    LOWER(CONCAT(
                        COALESCE(ih.code, ''),
                        COALESCE(ih.documentNo, ''),
                        COALESCE(ih.invoiceNo, '')
                    )) LIKE CONCAT('%', LOWER(:keyword), '%')
                    OR :keyword = '#'
                )
                AND ('#' IN :transactions OR ih.transaction IN :transactions)
                AND ('#' IN :tranTypes OR ih.transType IN :tranTypes)
                AND ('#' IN :creators OR ih.createBy IN :creators)
                AND (:checkFromDate = FALSE OR ih.documentDate >= :fromDocumentDate)
                AND (:checkToDate = FALSE OR ih.documentDate <= :toDocumentDate)
                AND (-1 IN :statuses OR ih.status IN :statuses)
                AND (
                  (:statusWork = 0 AND ih.createBy = :uid)
                   OR (:statusWork IN (1, 2)
                    AND EXISTS (
                        SELECT 1
                        FROM WorkflowActivity wa
                        JOIN WorkflowTask wt ON wt.workflowActivityId = wa.id
                        WHERE wa.companyId = :cid
                            AND wa.workflowProcessInstanceId = ih.processInstanceId
                            AND wt.responsibleId = :uid
                            AND (
                                (:statusWork = 1 AND wt.status = 0)
                                OR (:statusWork = 2 AND wt.status IN (1, 3))
                            )
                        )
                    )
                )
            ORDER BY ih.createDate DESC
            """)
    Page<InvHeader> searchWithTask(
            @Param("cid") Long cid,
            @Param("uid") String uid,
            @Param("keyword") String keyword,
            @Param("transactions") Set<String> transactions,
            @Param("tranTypes") Set<String> tranTypes,
            @Param("creators") Set<String> creators,
            @Param("fromDocumentDate") @Temporal(TemporalType.TIMESTAMP) Date fromDocumentDate,
            @Param("toDocumentDate") @Temporal(TemporalType.TIMESTAMP) Date toDocumentDate,
            @Param("checkFromDate") boolean checkFromDate,
            @Param("checkToDate") boolean checkToDate,
            @Param("statuses") Set<Integer> statuses,
            @Param("statusWork") Integer statusWork,
            Pageable pageable
    );

    @Query("""
            SELECT ih FROM InvHeader ih
            WHERE ih.companyId = :cid
                AND (
                    LOWER(CONCAT(
                        COALESCE(ih.code, ''),
                        COALESCE(ih.documentNo, ''),
                        COALESCE(ih.invoiceNo, '')
                    )) LIKE CONCAT('%', LOWER(:keyword), '%')
                    OR :keyword = '#'
                )
                AND ('#' IN :transactions OR ih.transaction IN :transactions)
                AND ('#' IN :tranTypes OR ih.transType IN :tranTypes)
                AND ('#' IN :creators OR ih.createBy IN :creators)
                AND (:checkFromDate = FALSE OR ih.documentDate >= :fromDocumentDate)
                AND (:checkToDate = FALSE OR ih.documentDate <= :toDocumentDate)
                AND (-1 IN :statuses OR ih.status IN :statuses)
                AND (
                       (EXISTS (
                            SELECT 1
                            FROM Involve i
                            JOIN Site s ON s.id = i.entityId
                            WHERE i.companyId = :cid
                            	AND i.entity = 'Site'
                            	AND i.involveId = :uid
                            	AND (i.entityId = ih.siteId OR i.entityId = ih.toSiteId)
                            	AND (
                            		i.role = 'admin'
                            		OR (
                            			i.role = 'member'
                            			AND (
                            				(s.permission = 'READ_ONLY' AND ih.createBy = :uid)
                            				OR (s.permission = 'READ_GROUP')
                            			)
                            		)
                            	)
                            )
                       )
                       OR (ih.createBy = :uid)
                       OR (EXISTS (
                            SELECT 1
                            FROM WorkflowActivity wa
                            JOIN WorkflowTask wt ON wt.workflowActivityId = wa.id
                            WHERE wa.companyId = :cid
                                AND wa.workflowProcessInstanceId = ih.processInstanceId
                                AND wt.responsibleId = :uid)
                       )
                        
                )
            ORDER BY ih.createDate DESC
            """)
    Page<InvHeader> searchAll(
            @Param("cid") Long cid,
            @Param("uid") String uid,
            @Param("keyword") String keyword,
            @Param("transactions") Set<String> transactions,
            @Param("tranTypes") Set<String> tranTypes,
            @Param("creators") Set<String> creators,
            @Param("fromDocumentDate") @Temporal(TemporalType.TIMESTAMP) Date fromDocumentDate,
            @Param("toDocumentDate") @Temporal(TemporalType.TIMESTAMP) Date toDocumentDate,
            @Param("checkFromDate") boolean checkFromDate,
            @Param("checkToDate") boolean checkToDate,
            @Param("statuses") Set<Integer> statuses,
            Pageable pageable
    );

    @Query("""
            SELECT ih FROM InvHeader ih
            WHERE ih.companyId = :cid
                AND (
                    LOWER(CONCAT(
                        COALESCE(ih.code, ''),
                        COALESCE(ih.documentNo, ''),
                        COALESCE(ih.invoiceNo, '')
                    )) LIKE CONCAT('%', LOWER(:keyword), '%')
                    OR :keyword = '#'
                )
                AND ('#' IN :transactions OR ih.transaction IN :transactions)
                AND ('#' IN :tranTypes OR ih.transCode IN :tranTypes)
                AND ('#' IN :creators OR ih.createBy IN :creators)
                AND (:checkFromDate = false OR ih.documentDate >= :fromDocumentDate)
                AND (:checkToDate = false OR ih.documentDate <= :toDocumentDate)
                AND (-1 IN :statuses OR ih.status IN :statuses)
                AND (
                  (:statusWork = 0 AND ih.createBy = :uid)
                   OR (:statusWork IN (1, 2)
                    AND EXISTS (
                        SELECT 1
                        FROM WorkflowActivity wa
                        JOIN WorkflowTask wt ON wt.workflowActivityId = wa.id
                        WHERE wa.companyId = :cid
                            AND wa.workflowProcessInstanceId = ih.processInstanceId
                            AND wt.responsibleId = :uid
                            AND (
                                (:statusWork = 1 AND wt.status = 0)
                                OR (:statusWork = 2 AND wt.status IN (1, 3))
                            )
                        )
                    )
                )
            ORDER BY ih.documentDate DESC
            """)
    List<InvHeader> searchWithTask(
            @Param("cid") Long cid,
            @Param("uid") String uid,
            @Param("keyword") String keyword,
            @Param("transactions") Set<String> transactions,
            @Param("tranTypes") Set<String> tranTypes,
            @Param("creators") Set<String> creators,
            @Param("fromDocumentDate") @Temporal(TemporalType.TIMESTAMP) Date fromDocumentDate,
            @Param("toDocumentDate") @Temporal(TemporalType.TIMESTAMP) Date toDocumentDate,
            @Param("checkFromDate") boolean checkFromDate,
            @Param("checkToDate") boolean checkToDate,
            @Param("statuses") Set<Integer> statuses,
            @Param("statusWork") Integer statusWork
    );

    @Query("""
            SELECT ih FROM InvHeader ih
            WHERE ih.companyId = :cid
                AND (
                    LOWER(CONCAT(
                        COALESCE(ih.code, ''),
                        COALESCE(ih.documentNo, ''),
                        COALESCE(ih.invoiceNo, '')
                    )) LIKE CONCAT('%', LOWER(:keyword), '%')
                    OR :keyword = '#'
                )
                AND ('#' IN :transactions OR ih.transaction IN :transactions)
                AND ('#' IN :tranTypes OR ih.transCode IN :tranTypes)
                AND ('#' IN :creators OR ih.createBy IN :creators)
                AND (:checkFromDate = false OR ih.documentDate >= :fromDocumentDate)
                AND (:checkToDate = false OR ih.documentDate <= :toDocumentDate)
                AND (-1 IN :statuses OR ih.status IN :statuses)
                AND (
                       (EXISTS (
                            SELECT 1
                            FROM Involve i
                            JOIN Site s ON s.id = i.entityId
                            WHERE i.companyId = :cid
                            	AND i.entity = 'Site'
                            	AND i.involveId = :uid
                            	AND (i.entityId = ih.siteId OR i.entityId = ih.toSiteId)
                            	AND (
                            		i.role = 'admin'
                            		OR (
                            			i.role = 'member'
                            			AND (
                            				(s.permission = 'READ_ONLY' AND ih.createBy = :uid)
                            				OR (s.permission = 'READ_GROUP')
                            			)
                            		)
                            	)
                            )
                       )
                       OR (ih.createBy = :uid)
                       OR (EXISTS (
                            SELECT 1
                            FROM WorkflowActivity wa
                            JOIN WorkflowTask wt ON wt.workflowActivityId = wa.id
                            WHERE wa.companyId = :cid
                                AND wa.workflowProcessInstanceId = ih.processInstanceId
                                AND wt.responsibleId = :uid)
                       )
                        
                )
            ORDER BY ih.documentDate DESC
            """)
    List<InvHeader> searchAll(
            @Param("cid") Long cid,
            @Param("uid") String uid,
            @Param("keyword") String keyword,
            @Param("transactions") Set<String> transactions,
            @Param("tranTypes") Set<String> tranTypes,
            @Param("creators") Set<String> creators,
            @Param("fromDocumentDate") @Temporal(TemporalType.TIMESTAMP) Date fromDocumentDate,
            @Param("toDocumentDate") @Temporal(TemporalType.TIMESTAMP) Date toDocumentDate,
            @Param("checkFromDate") boolean checkFromDate,
            @Param("checkToDate") boolean checkToDate,
            @Param("statuses") Set<Integer> statuses
    );

    @Query("""
                SELECT
                    COUNT(ih.id) AS countAll,
                    SUM(
                        CASE WHEN EXISTS (
                            SELECT 1
                            FROM WorkflowActivity wa
                            JOIN WorkflowTask wt ON wt.workflowActivityId = wa.id
                            WHERE wa.companyId = :cid
                                AND wa.workflowProcessInstanceId = ih.processInstanceId
                                AND wt.responsibleId = :uid
                                AND wt.status = 0
                        ) THEN 1 ELSE 0 END
                    ) AS countPending,
                    SUM(
                        CASE WHEN EXISTS (
                            SELECT 1
                            FROM WorkflowActivity wa
                            JOIN WorkflowTask wt ON wt.workflowActivityId = wa.id
                            WHERE wa.companyId = :cid
                                AND wa.workflowProcessInstanceId = ih.processInstanceId
                                AND wt.responsibleId = :uid
                                AND wt.status IN (1, 3)
                        ) THEN 1 ELSE 0 END
                    ) AS countApproved,
                    SUM(
                        CASE WHEN ih.createBy = :uid THEN 1 ELSE 0 END
                    ) AS countRequest

                FROM InvHeader ih
                WHERE ih.companyId = :cid
                AND (
                       (EXISTS (
                            SELECT 1
                            FROM Involve i
                            JOIN Site s ON s.id = i.entityId
                            WHERE i.companyId = :cid
                            	AND i.entity = 'Site'
                            	AND i.involveId = :uid
                            	AND (i.entityId = ih.siteId OR i.entityId = ih.toSiteId)
                            	AND (
                            		i.role = 'admin'
                            		OR (
                            			i.role = 'member'
                            			AND (
                            				(s.permission = 'READ_ONLY' AND ih.createBy = :uid)
                            				OR (s.permission = 'READ_GROUP')
                            			)
                            		)
                            	)
                            )
                       )
                       OR (ih.createBy = :uid)
                       OR (EXISTS (
                            SELECT 1
                            FROM WorkflowActivity wa
                            JOIN WorkflowTask wt ON wt.workflowActivityId = wa.id
                            WHERE wa.companyId = :cid
                                AND wa.workflowProcessInstanceId = ih.processInstanceId
                                AND wt.responsibleId = :uid)
                       )
                        
                )
                AND ih.transaction IN (:transactions)
            """)
    TaskCountResponse countTaskSummary(
            @Param("cid") Long cid,
            @Param("uid") String uid,
            @Param("transactions") Set<String> transactions
    );

    @Query("""
            SELECT NEW com.xdp.scm_inv.sdk.dto.InvHeaderDTO(
                ih.id, ih.code, ih.type, ih.siteId, ih.toSiteId, ih.transCode, ih.transType, ih.transDate,
                ih.transaction, ih.period, ih.currency, ih.exchangeRate, ih.exchangeEffectDate,
                ih.invoiceNo, ih.documentNo, ih.documentDate, ih.totalAmount, ih.expiredDate, ih.description,
                ih.processInstanceId, ih.state,
                ih.companyId, ih.createDate, ih.createBy, ih.modifiedDate,
                ih.updateBy, ih.version, ih.status
            )
            FROM InvHeader ih
            WHERE ih.companyId = :cid
                AND ih.id = :id
            """)
    Optional<InvHeaderDTO> getById(Long cid, Long id);

    @Query("""
            SELECT NEW com.xdp.scm_inv.sdk.dto.InvHeaderDTO(
                ih.id, ih.code, ih.type, ih.siteId, ih.toSiteId, ih.transCode, ih.transType, ih.transDate,
                ih.transaction, ih.period, ih.currency, ih.exchangeRate, ih.exchangeEffectDate,
                ih.invoiceNo, ih.documentNo, ih.documentDate, ih.totalAmount, ih.expiredDate, ih.description,
                ih.processInstanceId, ih.state,
                ih.companyId, ih.createDate, ih.createBy, ih.modifiedDate,
                ih.updateBy, ih.version, ih.status
            )
            FROM InvHeader ih
            WHERE ih.companyId = :cid
                AND ih.id IN :ids
            """)
    Stream<InvHeaderDTO> getByIds(Long cid, Set<Long> ids);

    @Query("SELECT i FROM InvHeader i WHERE i.companyId = :cid AND i.code IN :codes")
    Stream<InvHeader> getByCodes(@Param("cid") Long cid, @Param("codes") Set<String> codes);

    @Query("SELECT i FROM InvHeader i WHERE i.companyId = :cid   AND i.id IN :ids")
    Stream<InvHeader> findByIds(@Param("cid") Long cid, @Param("ids") Set<Long> ids);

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

}
