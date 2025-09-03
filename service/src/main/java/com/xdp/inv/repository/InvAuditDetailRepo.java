package com.xdp.inv.repository;

import com.xdp.inv.model.InvAuditDetail;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

@Repository
public interface InvAuditDetailRepo extends JpaRepository<InvAuditDetail, Long> {

    /**
     * Tìm tất cả InvAuditDetail theo auditId
     */

    @Query("select detail from InvAuditDetail detail where detail.companyId= :companyId and detail.auditId= :auditId " +
            " AND (UPPER(CONCAT( COALESCE(detail.itemCode, ''), " +
            "               COALESCE(detail.lotCode, ''))) LIKE CONCAT('%', :keyword, '%') OR :keyword = '#') " +
            " AND (:state = '#' or detail.state= :states) AND (-1 = :status OR detail.status = :status) " +
            " order by detail.itemCode")
    Page<InvAuditDetail> findByCompanyIdAndAuditId(Long companyId, Long auditId, String keyword, String state,Integer status, Pageable pageable);


    @Modifying
    @Query("delete InvAuditDetail detail where detail.companyId= :companyId and detail.state= :state and detail.id in :ids")
    void cancelAudit(Long companyId,String state,  Set<Long> ids);



    Stream<InvAuditDetail> findByCompanyIdAndAuditIdIn(Long companyId, Set<Long> auditId);

    /**
     * Tìm tất cả InvAuditDetail theo itemId
     */
    List<InvAuditDetail> findByCompanyIdAndItemId(Long companyId, Long itemId);

    /**
     * Xóa tất cả InvAuditDetail theo auditId
     */
    void deleteByCompanyIdAndAuditId(Long companyId, Long auditId);

    /**
     * Đếm số lượng InvAuditDetail theo auditId
     */
    Long countByCompanyIdAndAuditId(Long companyId, Long auditId);
}
