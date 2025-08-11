package com.xdp.inv.repository;

import com.xdp.lib.repo.BaseRepo;
import com.xdp.inv.model.ItemTransaction;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface ItemTransactionRepo extends BaseRepo<ItemTransaction, Long> {
    Optional<ItemTransaction> findByCompanyIdAndId(Long cid, Long id);

    List<ItemTransaction> findByCompanyIdAndInvHeader(Long cid, Long invHeader);

    List<ItemTransaction> findByCompanyIdAndItemId(Long cid, Long itemId);

    List<ItemTransaction> findByCompanyIdAndState(Long cid, String state);

    @Query("SELECT i FROM ItemTransaction i" +
            "    WHERE i.companyId = :companyId " +
            "       AND (LOWER(CONCAT( " +
            "               COALESCE(i.itemCode, ''), " +
            "               COALESCE(i.state, ''))) " +
            "           LIKE CONCAT('%', LOWER(:keyword), '%') OR :keyword = '#')  AND (-1 = :status OR i.status = :status) " +
            "    ORDER BY i.createDate DESC ")
    Page<ItemTransaction> findByCompanyId(
            @Param("companyId") Long companyId,
            @Param("keyword") String keyword,
            @Param("status") Integer status,
            Pageable pageable
    );

    @Query("SELECT i FROM ItemTransaction i" +
            "    WHERE i.companyId = :companyId " +
            "       AND i.invHeader = :invHeader " +
            "       AND (LOWER(CONCAT( " +
            "               COALESCE(i.itemCode, ''), " +
            "               COALESCE(i.state, ''))) " +
            "           LIKE CONCAT('%', LOWER(:keyword), '%') OR :keyword = '#')  AND (-1 = :status OR i.status = :status) " +
            "    ORDER BY i.createDate DESC ")
    Page<ItemTransaction> findByCompanyIdAndInvHeader(
            @Param("companyId") Long companyId,
            @Param("invHeader") Long invHeader,
            @Param("keyword") String keyword,
            @Param("status") Integer status,
            Pageable pageable
    );

    @Query("SELECT i FROM ItemTransaction i" +
            "    WHERE i.companyId = :companyId " +
            "       AND i.itemId = :itemId " +
            "       AND (LOWER(CONCAT( " +
            "               COALESCE(i.itemCode, ''), " +
            "               COALESCE(i.state, ''))) " +
            "           LIKE CONCAT('%', LOWER(:keyword), '%') OR :keyword = '#')  AND (-1 = :status OR i.status = :status) " +
            "    ORDER BY i.createDate DESC ")
    Page<ItemTransaction> findByCompanyIdAndItemId(
            @Param("companyId") Long companyId,
            @Param("itemId") Long itemId,
            @Param("keyword") String keyword,
            @Param("status") Integer status,
            Pageable pageable
    );
}
