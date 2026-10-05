package com.xdp.inv.repository;

import com.xdp.inv.dto.response.ItemAuditDetail;
import com.xdp.inv.mobile.dto.response.ItemAuditDetailMobileResponse;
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
import java.util.Collection;
import java.util.Set;
import java.util.stream.Stream;
import java.time.Instant;

@Repository
public interface InvAuditDetailRepo extends JpaRepository<InvAuditDetail, Long> {

    // Callback chi doi trang thai, khong insert lai snapshot va khong tang version qua ca JDBC va JPA.
    @Modifying
    @Query("""
            UPDATE InvAuditDetail d
            SET d.status = :status, d.modifiedDate = :modifiedDate,
                d.updateBy = :requester, d.version = COALESCE(d.version, 0) + 1
            WHERE d.companyId = :companyId AND d.auditId = :auditId
            """)
    int updateWorkflowStatus(Long companyId, Long auditId, Integer status, Instant modifiedDate, String requester);

    boolean existsByCompanyIdAndAuditId(Long companyId, Long auditId);

    List<InvAuditDetail> findByCompanyIdAndAuditIdOrderById(Long companyId, Long auditId);

    List<InvAuditDetail> findByCompanyIdAndAuditIdInOrderById(Long companyId, Collection<Long> auditIds);

    /**
     * Tìm tất cả InvAuditDetail theo auditId
     */

    @Query("""
              SELECT detail.id              AS id,
                     detail.auditId         AS auditId,
                     item.minOnHand         AS minOnHand,
                     item.maxOnHand         AS maxOnHand,
                     item.code              AS itemCode,
                     item.name              AS itemName,
                     lot.code               AS lotCode,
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
                INNER JOIN Item item ON detail.itemId = item.id
                LEFT JOIN LotMaster lot ON detail.lotId = lot.id
               WHERE detail.companyId = :companyId
                 AND detail.auditId = :auditId
                 AND (:lotCode = '#' OR lot.code LIKE CONCAT('%', :lotCode, '%'))
                 AND (:itemCode = '#' OR item.code LIKE CONCAT('%', :itemCode, '%'))
                 AND (:state = '#' OR detail.state = :state)
                 AND (-1 = :status OR detail.status = :status)
            ORDER BY item.code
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
                     item.minOnHand         AS minOnHand,
                     item.maxOnHand         AS maxOnHand,
                     lot.code               AS lotCode,
                     item.code              AS itemCode,
                     item.name              AS itemName,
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
                LEFT JOIN LotMaster lot ON detail.lotId = lot.id
               WHERE detail.companyId = :cid
                 AND ia.code = :auditCode
                 AND (:lotCode = '#' OR lot.code LIKE CONCAT('%', :lotCode, '%'))
                 AND (:itemCode = '#' OR item.code LIKE CONCAT('%', :itemCode, '%'))
                 AND (:state = '#' OR detail.state = :state)
                 AND (-1 = :status OR detail.status = :status)
            ORDER BY item.code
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
              SELECT detail.id          AS id,
                     detail.auditId     AS auditId,
                     item.minOnHand AS minOnHand,
                     item.maxOnHand AS maxOnHand,
                     item.code AS itemCode,
                     item.name AS itemName,
                     lot.code AS lotCode,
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
                LEFT JOIN LotMaster lot ON detail.lotId = lot.id
               WHERE detail.companyId = :companyId
                 AND detail.auditId = :auditId
                 AND (:lotCode = '#' OR lot.code LIKE CONCAT('%', :lotCode, '%'))
                 AND (:itemCode = '#' OR item.code LIKE CONCAT('%', :itemCode, '%'))
                 AND (:state = '#' OR detail.state = :state)
                 AND (-1 = :status OR detail.status = :status)
            ORDER BY item.code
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
    int cancelAudit(Long companyId, String state, Set<Long> ids);

    // Chi doc khoa ngoai dang scalar truoc khi lay khoa audit; khong dua entity cu vao persistence context.
    @Query("SELECT DISTINCT detail.auditId FROM InvAuditDetail detail WHERE detail.companyId = :companyId AND detail.id IN :ids")
    List<Long> findAuditIdsByDetailIds(Long companyId, Set<Long> ids);


    Stream<InvAuditDetail> findByCompanyIdAndIdIn(Long companyId, Set<Long> auditId);

    List<InvAuditDetail> findByCompanyIdAndIdInAndStatus(Long companyId, Set<Long> ids, Integer status);

    @Query("select lot from LotMaster lot left join InvAuditDetail audit on lot.id = audit.lotId where " +
            "lot.companyId= :companyId and (audit.auditId is null or audit.auditId = :auditId) and lot.id in :lots and audit.lotId IS NULL ")
    List<LotMaster> getLotIdsAudit(@Param("companyId") Long companyId,
                                   @Param("auditId") Long auditId,
                                   @Param("lots") Set<Long> lots);

    @Query("""
        SELECT
               detail.auditId       AS auditId,
               detail.auditQuantity AS auditQuantity,
               detail.available     AS available,
               detail.discrepancy   AS discrepancy,
               detail.id            AS id,
               item.code            AS itemCode,
               item.name            AS itemName,
               lot.code             AS lotCode,
               detail.state         AS state,
               detail.status        AS status,
               detail.totalAmount   AS totalAmount,
               detail.unit          AS unit,
               detail.unitCost      AS unitCost
          FROM InvAuditDetail detail
          INNER JOIN Item item
                  ON detail.itemId = item.id
          LEFT JOIN LotMaster lot
                 ON detail.lotId = lot.id
         WHERE detail.companyId = :companyId
           AND detail.auditId = :auditId
           AND (
                :lotCode = '#'
                OR lot.code LIKE CONCAT('%', :lotCode, '%')
           )
         ORDER BY item.code
        """)
    Stream<ItemAuditDetailMobileResponse> getByListMobile(
            @Param("companyId") Long companyId,
            @Param("auditId") Long auditId,
            @Param("lotCode") String lotCode
    );

    @Query("""
        SELECT detail.id              AS id,
               detail.status          AS status,
               detail.available       AS available,
               detail.totalAmount     AS totalAmount,
               lot.code               AS lotCode,
               detail.unitCost        AS unitCost,
               detail.unit            AS unit,
               item.name              AS itemName
          FROM InvAuditDetail detail
          INNER JOIN Item item
                  ON detail.itemId = item.id
          LEFT JOIN LotMaster lot
                 ON detail.lotId = lot.id
         WHERE detail.companyId = :companyId
           AND detail.auditId = :auditId
           AND (
                :lotCode = '#'
                OR lot.code LIKE CONCAT('%', :lotCode, '%')
           )
      ORDER BY item.code
        """)
    Page<ItemAuditDetailMobileResponse> getBySearchMobile(
            @Param("companyId") Long companyId,
            @Param("auditId") Long auditId,
            @Param("lotCode") String lotCode,
            Pageable pageable
    );

}
