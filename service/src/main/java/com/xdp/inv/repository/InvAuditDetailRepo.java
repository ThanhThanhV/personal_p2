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

    @Query("select detail.id as id, " +
            "       detail.auditId as auditId, " +
            "       detail.itemId as itemId, " +
            "       item.name as itemName, " +
            "       item.minOnHand as minOnHand, " +
            "       item.maxOnHand as maxOnHand, " +
            "       detail.lotId as lotId, " +
            "       detail.itemCode as itemCode, " +
            "       detail.lotCode as lotCode, " +
            "       detail.auditQuantity as auditQuantity, " +
            "       detail.available as available, " +
            "       detail.discrepancy as discrepancy, " +
            "       detail.reason as reason, " +
            "       detail.state as state, " +
            "       detail.unit as unit, " +
            "       detail.totalAmount as totalAmount, " +
            "       detail.unitCost as unitCost, " +
            "       detail.status AS status " +
            "from InvAuditDetail detail inner join Item item on detail.itemId=item.id" +
            " where detail.companyId= :companyId and detail.auditId= :auditId " +
            " AND (:lotCode='#' or detail.lotCode LIKE CONCAT('%', :lotCode, '%')) " +
            " AND (:itemCode='#' or detail.itemCode LIKE CONCAT('%', :itemCode, '%')) " +
            " AND (:state = '#' or detail.state= :state) AND (-1 = :status OR detail.status = :status) " +
            " order by detail.itemCode")
    Page<ItemAuditDetail> findByCompanyIdAndAuditId(Long companyId, Long auditId,
                                                    String lotCode,
                                                    String itemCode,
                                                    String state,
                                                    Integer status, Pageable pageable);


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
