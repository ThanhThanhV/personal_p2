package com.xdp.inv.repository;

import com.xdp.inv.dto.response.ItemAuditDetail;
import com.xdp.inv.model.InvAuditDetail;
import com.xdp.inv.model.LotMaster;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

@Repository
public interface InvAuditDetailRepo extends JpaRepository<InvAuditDetail, Long> {

    /**
     * Tìm tất cả InvAuditDetail theo auditId
     */

    @Query("""
              SELECT detail.id AS id,
                     detail.auditId AS auditId,
                     detail.itemId AS itemId,
                     item.name AS itemName,
                     item.minOnHand AS minOnHand,
                     item.maxOnHand AS maxOnHand,
                     detail.lotId AS lotId,
                     detail.itemCode AS itemCode,
                     detail.lotCode AS lotCode,
                     detail.auditQuantity AS auditQuantity,
                     detail.available AS available,
                     detail.discrepancy AS discrepancy,
                     detail.reason AS reason,
                     detail.state AS state,
                     detail.unit AS unit,
                     detail.totalAmount AS totalAmount,
                     detail.unitCost AS unitCost,
                     detail.status AS status
                FROM InvAuditDetail detail
                INNER JOIN Item item ON detail.itemId = item.id
               WHERE detail.companyId = :companyId
                 AND detail.auditId = :auditId
                 AND (:lotCode = '#' OR detail.lotCode LIKE CONCAT('%', :lotCode, '%'))
                 AND (:itemCode = '#' OR detail.itemCode LIKE CONCAT('%', :itemCode, '%'))
                 AND (:state = '#' OR detail.state = :state)
                 AND (-1 = :status OR detail.status = :status)
            ORDER BY detail.itemCode
            """)
    Page<ItemAuditDetail> getBySearch(
            @Param("companyId") Long companyId,
            @Param("auditId") Long auditId,
            @Param("lotCode") String lotCode,
            @Param("itemCode") String itemCode,
            @Param("state") String state,
            @Param("status") Integer status,
            Pageable pageable
    );

    @Query("""
              SELECT detail.id              AS id,
                     ia.code                AS auditCode,
                     detail.auditId         AS auditId,
                     detail.itemId          AS itemId,
                     item.name              AS itemName,
                     item.minOnHand         AS minOnHand,
                     item.maxOnHand         AS maxOnHand,
                     detail.lotId           AS lotId,
                     detail.itemCode        AS itemCode,
                     detail.lotCode         AS lotCode,
                     detail.auditQuantity   AS auditQuantity,
                     detail.available       AS available,
                     detail.discrepancy     AS discrepancy,
                     detail.reason          AS reason,
                     detail.state           AS state,
                     detail.unit            AS unit,
                     detail.totalAmount     AS totalAmount,
                     detail.unitCost        AS unitCost,
                     detail.status          AS status
                FROM InvAuditDetail detail
                INNER JOIN InvAudit ia ON ia.id = detail.auditId
                INNER JOIN Item item ON detail.itemId = item.id
               WHERE detail.companyId = :cid
                 AND ia.code = :auditCode
                 AND (:lotCode = '#' OR detail.lotCode LIKE CONCAT('%', :lotCode, '%'))
                 AND (:itemCode = '#' OR detail.itemCode LIKE CONCAT('%', :itemCode, '%'))
                 AND (:state = '#' OR detail.state = :state)
                 AND (-1 = :status OR detail.status = :status)
            ORDER BY detail.itemCode
            """)
    Page<ItemAuditDetail> search(
            @Param("cid") Long cid,
            @Param("auditCode") String auditCode,
            @Param("lotCode") String lotCode,
            @Param("itemCode") String itemCode,
            @Param("state") String state,
            @Param("status") Integer status,
            Pageable pageable
    );

    @Query("""
              SELECT detail.id AS id,
                     detail.auditId AS auditId,
                     detail.itemId AS itemId,
                     item.name AS itemName,
                     item.minOnHand AS minOnHand,
                     item.maxOnHand AS maxOnHand,
                     detail.lotId AS lotId,
                     detail.itemCode AS itemCode,
                     detail.lotCode AS lotCode,
                     detail.auditQuantity AS auditQuantity,
                     detail.available AS available,
                     detail.discrepancy AS discrepancy,
                     detail.reason AS reason,
                     detail.state AS state,
                     detail.unit AS unit,
                     detail.totalAmount AS totalAmount,
                     detail.unitCost AS unitCost,
                     detail.status AS status
                FROM InvAuditDetail detail
                INNER JOIN Item item ON detail.itemId = item.id
               WHERE detail.companyId = :companyId
                 AND detail.auditId = :auditId
                 AND (:lotCode = '#' OR detail.lotCode LIKE CONCAT('%', :lotCode, '%'))
                 AND (:itemCode = '#' OR detail.itemCode LIKE CONCAT('%', :itemCode, '%'))
                 AND (:state = '#' OR detail.state = :state)
                 AND (-1 = :status OR detail.status = :status)
            ORDER BY detail.itemCode
            """)
    Stream<ItemAuditDetail> getByList(
            @Param("companyId") Long companyId,
            @Param("auditId") Long auditId,
            @Param("lotCode") String lotCode,
            @Param("itemCode") String itemCode,
            @Param("state") String state,
            @Param("status") Integer status
    );

    @Modifying
    @Query("delete InvAuditDetail detail where detail.companyId= :companyId and detail.state= :state and detail.id in :ids")
    void cancelAudit(Long companyId, String state, Set<Long> ids);


    Stream<InvAuditDetail> findByCompanyIdAndIdIn(Long companyId, Set<Long> auditId);

    List<InvAuditDetail> findByCompanyIdAndIdInAndStatus(Long companyId, Set<Long> ids, Integer status);

    @Query("select lot from LotMaster lot left join InvAuditDetail audit on lot.id = audit.lotId  where  " +
            "lot.companyId= :companyId and  (audit.auditId is null or audit.auditId = :auditId) and lot.id in :lots and audit.lotId IS NULL ")
    List<LotMaster> getLotIdsAudit(@Param("companyId") Long companyId,
                                   @Param("auditId") Long auditId,
                                   @Param("lots") Set<Long> lots);

}
