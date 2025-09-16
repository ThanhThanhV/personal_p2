package com.xdp.inv.repository;

import com.xdp.inv.dto.LotTransactionDTO;
import com.xdp.inv.model.LotTransaction;
import com.xdp.lib.repo.BaseRepo;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface LotTransactionRepo extends BaseRepo<LotTransaction, Long> {

    @Query("""
                SELECT NEW com.xdp.inv.dto.LotTransactionDTO(
                    lt.id, lt.invHeader, lt.invTransactionId, lt.lotId, lm.code,
                    lt.itemId, it.code, it.name, lt.siteId, lt.warehouseId, lt.refCode, lt.refType, lt.unit,
                    lt.quantity, lt.unitCost, lt.transCode, lt.expiredDate, lt.reason, lt.action,
                    lt.companyId, lt.createDate, lt.createBy, lt.modifiedDate,
                    lt.updateBy, lt.version, lt.status
                )
                FROM LotTransaction lt
                    LEFT JOIN Item it ON it.id = lt.itemId
                    LEFT JOIN LotMaster lm ON lm.id = lt.lotId
                WHERE lt.companyId = :cid
                  AND (
                      (LOWER(it.code) LIKE CONCAT('%', LOWER(:keyword), '%')
                       OR LOWER(it.name) LIKE CONCAT('%', LOWER(:keyword), '%')
                       OR LOWER(lm.code) LIKE CONCAT('%', LOWER(:keyword), '%')
                       OR LOWER(lm.transCode) LIKE CONCAT('%', LOWER(:keyword), '%')
                       OR COALESCE(:keyword, '#') = '#')
                  )
                  AND (lt.invHeader = :invHeaderId)
                  AND (lt.itemId = :itemId OR :itemId = -1L)
                  AND (lt.lotId = :lotId OR :lotId = -1L)
                  AND (lt.status = :status OR :status = -1)
                ORDER BY lt.createDate ASC
            """)
    Page<LotTransactionDTO> search(
            @Param("cid") Long cid,
            @Param("keyword") String keyword,
            @Param("invHeaderId") Long invHeaderId,
            @Param("itemId") Long itemId,
            @Param("lotId") Long lotId,
            @Param("status") Integer status,
            Pageable pageable
    );

    @Query("""
                SELECT NEW com.xdp.inv.dto.LotTransactionDTO(
                    lt.id, lt.invHeader, lt.invTransactionId, lt.lotId, lt.itemId, lt.siteId, lt.warehouseId,
                    lt.refCode, lt.refType, lt.unit, lt.quantity, lt.unitCost, lt.transCode,
                    lt.expiredDate, lt.reason, lt.action,
                    lt.companyId, lt.createDate, lt.createBy, lt.modifiedDate,
                    lt.updateBy, lt.version, lt.status
                )
                FROM LotTransaction lt
                WHERE lt.companyId = :cid
                    AND (lt.invHeader = :invHeader)
                ORDER BY lt.createDate DESC
            """)
    List<LotTransactionDTO> getLotTransactionBy(
            @Param("cid") Long cid,
            @Param("invHeader") Long invHeader
    );

}