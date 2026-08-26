package com.xdp.inv.repository;

import com.xdp.inv.model.ItemMaterial;
import com.xdp.lib.repo.BaseRepo;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;

/**
 * Quản lý định mức nguyên vật liệu (1 hàng hóa có nhiều nguyên vật liệu).
 * Cách tổ chức tương tự ItemMaterialMappingRepo bên crm-md-service-v3.
 */
@Repository
public interface ItemMaterialRepo extends BaseRepo<ItemMaterial, Long> {

    /**
     * Danh sách nguyên vật liệu (đang active) của 1 hàng hóa.
     */
    List<ItemMaterial> findByCompanyIdAndItemIdAndStatus(Long companyId, Long itemId, Integer status);

    /**
     * Danh sách nguyên vật liệu (đang active) của nhiều hàng hóa - dùng cho màn hình search grouped.
     */
    List<ItemMaterial> findByCompanyIdAndStatusAndItemIdIn(Long companyId, Integer status, Collection<Long> itemIds);

    /**
     * Danh sách itemId (distinct, phân trang) đang có ít nhất 1 nguyên vật liệu active.
     */
    @Query("SELECT DISTINCT m.itemId FROM ItemMaterial m " +
            "WHERE m.companyId = :cid AND m.status = :status " +
            "ORDER BY m.itemId ASC")
    Page<Long> searchItemIds(@Param("cid") Long cid, @Param("status") Integer status, Pageable pageable);

}
