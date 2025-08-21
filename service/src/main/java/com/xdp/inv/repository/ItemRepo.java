package com.xdp.inv.repository;

import com.xdp.inv.dto.respons.ItemSuggestResponse;
import com.xdp.inv.model.Item;
import com.xdp.lib.repo.BaseRepo;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;

@Repository
public interface ItemRepo extends BaseRepo<Item, Long> {
    Optional<Item> findByCompanyIdAndCode(Long cid, String code);


    @Query("SELECT i " +
            "  FROM Item i where i.companyId= :companyId and i.id = :id")
    Optional<Item> findByCompanyIdAndId(@Param("companyId") Long cid,
                                     @Param("id") Long id);

    @Query("SELECT i.id as id, i.code as code, i.name as name, i.unit as unit " +
            "  FROM Item i where i.companyId= :companyId and i.code in :codes")
    Stream<ItemSuggestResponse> find(@Param("companyId") Long cid,
                                     @Param("codes") Set<String> codes);

    @Query("SELECT i.id as id, i.code as code, i.name as name, i.unit as unit " +
            "  FROM Item i where i.companyId= :companyId and i.code in :codes")
    Stream<Item> findItemByCodes(@Param("companyId") Long cid,
                                     @Param("codes") Set<String> codes);


    @Query("SELECT i FROM Item i" +
            "    WHERE i.companyId = :companyId " +
            "       AND (LOWER(CONCAT( " +
            "               COALESCE(i.code, ''), " +
            "               COALESCE(i.name, ''))) " +
            "           LIKE CONCAT('%', LOWER(:keyword), '%') OR :keyword = '#')  " +
            "       AND (-1 = :goodsTypeId OR i.goodsTypeId = :goodsTypeId) " +
            "       AND (-1 = :goodsGroupId OR i.goodsGroupId = :goodsGroupId) " +
            "       AND (-1 = :status OR i.status = :status) " +
            "    ORDER BY i.createDate DESC ")
    Page<Item> findSearch(
            @Param("companyId") Long companyId,
            @Param("keyword") String keyword,
            @Param("goodsTypeId") Long goodsTypeId,
            @Param("goodsGroupId") Long goodsGroupId,
            @Param("status") Integer status,
            Pageable pageable
    );

    @Query("SELECT i.id as id, i.code as code, i.name as name, i.unit as unit FROM Item i" +
            "    WHERE i.companyId = :companyId " +
            "       AND (LOWER(CONCAT( " +
            "               COALESCE(i.code, ''), " +
            "               COALESCE(i.name, ''))) " +
            "           LIKE CONCAT('%', LOWER(:keyword), '%') OR :keyword = '#')  AND i.status = 1  " +
            "    ORDER BY i.createDate DESC ")
    Page<ItemSuggestResponse> getSuggest(
            @Param("companyId") Long companyId,
            @Param("keyword") String keyword,
            Pageable pageable
    );

}