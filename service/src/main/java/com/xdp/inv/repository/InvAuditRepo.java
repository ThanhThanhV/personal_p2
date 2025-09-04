package com.xdp.inv.repository;

import com.xdp.inv.dto.response.InvAuditResponse;
import com.xdp.inv.model.InvAudit;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Date;
import java.util.Optional;

@Repository
public interface InvAuditRepo extends JpaRepository<InvAudit, Long> {

    /**
     * Tìm kiếm InvStatistic theo companyId và các điều kiện lọc
     */
    @Query("SELECT " +
            "   stat.id as id, stat.code as code, stat.name as name, " +
            "   stat.period as period, stat.fromDate as fromDate, " +
            "   stat.toDate as toDate, stat.description as description, " +
            "   stat.status as status, stat.createBy as createBy, " +
            "   stat.createDate as createDate, stat.updateBy as updateBy, " +
            "   stat.modifiedDate as modifiedDate " +
            "FROM InvAudit stat " +
            "WHERE stat.companyId = :companyId " +
            " AND ('#' = :code OR stat.code LIKE CONCAT('%', :code, '%'))" +
            " AND ('#' = :period OR stat.period LIKE CONCAT('%', :period, '%'))" +
            " AND (cast(:fromDate as timestamp) is null OR stat.fromDate >= :fromDate)" +
            " AND (cast(:toDate as timestamp) is null OR stat.toDate <= :toDate)" +
            " AND (-1 = :siteId OR stat.siteId = :siteId)" +
            " AND (-1 = :warehouseId OR stat.warehouseId = :warehouseId)" +
            " AND (-1 = :status OR stat.status = :status)" +
            "ORDER BY stat.createDate DESC")
    Page<InvAuditResponse> search(@Param("companyId") Long companyId,
                                  @Param("code") String code,
                                  @Param("siteId") Long siteId,
                                  @Param("warehouseId") Long warehouseId,
                                  @Param("period") String period,
                                  @Param("fromDate") Date fromDate,
                                  @Param("toDate") Date toDate,
                                  @Param("status") Integer status,
                                  Pageable pageable);

    /**
     * Kiểm tra code đã tồn tại chưa
     */
    boolean existsByCodeAndCompanyId(String code, Long companyId);

    /**
     * Tìm InvStatistic theo ID và trả về projection
     */
    @Query("SELECT s FROM InvAudit s " +
            "WHERE s.id = :id AND s.companyId = :companyId")
    Optional<InvAudit> findByIdAndCompanyId(@Param("id") Long id, @Param("companyId") Long companyId);

}
