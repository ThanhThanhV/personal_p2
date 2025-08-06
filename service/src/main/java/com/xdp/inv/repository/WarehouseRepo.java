package com.xdp.inv.repository;

import com.xdp.lib.repo.BaseRepo;
import com.xdp.inv.model.Warehouse;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface WarehouseRepo extends BaseRepo<Warehouse, Long> {
    Optional<Warehouse> findByCompanyIdAndCode(Long cid, String code);

    Optional<Warehouse> findByCompanyIdAndId(Long cid, Long id);

    List<Warehouse> findByCompanyIdAndSiteId(Long cid, Long siteId);

    @Query("SELECT w FROM Warehouse w" +
            "    WHERE w.companyId = :companyId " +
            "       AND (LOWER(CONCAT( " +
            "               COALESCE(w.code, ''), " +
            "               COALESCE(w.name, ''))) " +
            "           LIKE CONCAT('%', LOWER(:keyword), '%') OR :keyword = '#')  AND (-1 = :status OR w.status = :status) " +
            "    ORDER BY w.name,w.createDate DESC ")
    Page<Warehouse> findByCompanyId(
            @Param("companyId") Long companyId,
            @Param("keyword") String keyword,
            @Param("status") Integer status,
            Pageable pageable
    );

    @Query("SELECT w FROM Warehouse w" +
            "    WHERE w.companyId = :companyId " +
            "       AND w.siteId = :siteId " +
            "       AND (LOWER(CONCAT( " +
            "               COALESCE(w.code, ''), " +
            "               COALESCE(w.name, ''))) " +
            "           LIKE CONCAT('%', LOWER(:keyword), '%') OR :keyword = '#')  AND (-1 = :status OR w.status = :status) " +
            "    ORDER BY w.name,w.createDate DESC ")
    Page<Warehouse> findByCompanyIdAndSiteId(
            @Param("companyId") Long companyId,
            @Param("siteId") Long siteId,
            @Param("keyword") String keyword,
            @Param("status") Integer status,
            Pageable pageable
    );
    
    // Hierarchy related queries
    List<Warehouse> findByCompanyIdAndParentId(Long companyId, Long parentId);
    
    List<Warehouse> findByCompanyIdAndPathStartingWith(Long companyId, String pathPrefix);
    
    List<Warehouse> findByCompanyIdAndParentIdIsNull(Long companyId);
    
    List<Warehouse> findByCompanyIdAndType(Long companyId, String type);
    
    List<Warehouse> findByCompanyIdAndIsLeafTrue(Long companyId);
    
    @Query("SELECT w FROM Warehouse w " +
           "WHERE w.companyId = :companyId " +
           "AND w.parentId = :parentId " +
           "AND w.type = :type")
    List<Warehouse> findByCompanyIdAndParentIdAndType(
            @Param("companyId") Long companyId,
            @Param("parentId") Long parentId,
            @Param("type") String type
    );
    
    @Query("SELECT COUNT(w) > 0 FROM Warehouse w " +
           "WHERE w.companyId = :companyId " +
           "AND w.parentId = :warehouseId")
    boolean hasChildren(@Param("companyId") Long companyId, @Param("warehouseId") Long warehouseId);
}