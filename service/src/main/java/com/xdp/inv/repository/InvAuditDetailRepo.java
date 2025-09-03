package com.xdp.inv.repository;

import com.xdp.inv.model.InvAuditDetail;
import org.springframework.data.jpa.repository.JpaRepository;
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
    List<InvAuditDetail> findByCompanyIdAndAuditId(Long companyId, Long auditId);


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
