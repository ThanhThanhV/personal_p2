package com.xdp.inv.repository;

import com.xdp.inv.model.Attribute;
import com.xdp.lib.repo.BaseRepo;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;
import java.util.stream.Stream;

@Repository
// Danh mục do MD sở hữu; giữ query legacy cho đến khi hoàn tất chuyển luồng và báo cáo.
@Deprecated(forRemoval = true)
public interface AttributeRepo extends BaseRepo<Attribute, Long> {

    Stream<Attribute> findByCompanyIdAndCategoryId(Long cid, Long categoryId);

    @Query("SELECT a FROM Attribute a WHERE a.companyId = :cid AND a.id IN :ids")
    List<Attribute> findByCompanyIdAndIdIn(@Param("cid") Long cid, @Param("ids") Collection<Long> ids);

    void deleteByCompanyIdAndCategoryIdAndIdIn(Long cid, Long categoryId, List<Long> ids);

    @Query("SELECT a FROM Attribute a WHERE a.companyId = :cid AND a.categoryId IN :categoryIds")
    List<Attribute> findByCompanyIdAndCategoryIdIn(@Param("cid") Long cid, @Param("categoryIds") Collection<Long> categoryIds);

}
