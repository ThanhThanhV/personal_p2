package com.xdp.inv.repository;

import com.xdp.inv.dto.response.AccountResponse;
import com.xdp.inv.model.InvAccounting;
import com.xdp.lib.repo.BaseRepo;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;

@Repository
public interface InvAccountingRepo extends BaseRepo<InvAccounting, Long> {

    Optional<InvAccounting> findByCompanyIdAndId(Long companyId, Long id);

    List<InvAccounting> findByCompanyIdAndIdInAndStatus(Long companyId, List<Long> ids, Integer status);

    List<InvAccounting> findByCompanyIdAndInvTransactionId(Long companyId, Long invTransactionId);

    @Query("SELECT acc FROM InvAccounting acc WHERE acc.companyId= :companyId AND acc.invTransactionId = :invTransactionId")
    Stream<InvAccounting> findByHash(@Param("companyId") Long companyId,
                                     @Param("invTransactionId") Long invTransactionId);

    @Query("""
            SELECT acc FROM InvAccounting acc
            WHERE acc.companyId = :cid
              AND (acc.invTransactionId IN :invTransactionIds)
              AND acc.status = 1
            """)
    Stream<InvAccounting> getInvAccounting(
            @Param("cid") Long cid,
            @Param("invTransactionIds") Set<Long> invTransactionIds
    );

    /** Giai đoạn 2: projection cũ đọc Item Kho, giữ để đối chiếu.
    @Query("""
                SELECT
                    acc.id                AS id,
                    acc.invTransactionId  AS invTransactionId,
                    acc.accounting        AS accounting,
                    acc.type              AS type,
                    acc.amount            AS amount,
                    item.id               AS itemId,
                    item.code             AS itemCode,
                    trans.sobId           AS sobId,
                    item.name             AS itemName
                FROM InvAccounting acc
                    JOIN InvTransaction trans
                        ON acc.invTransactionId = trans.id
                       AND trans.companyId = acc.companyId
                    JOIN Item item
                        ON item.id = trans.itemId
                       AND item.companyId = acc.companyId
                WHERE acc.companyId = :cid
                  AND trans.invHeaderId = :invHeaderId
                  AND acc.status = 1
                GROUP BY
                    acc.id, acc.invTransactionId, acc.accounting, acc.type,
                    acc.amount, item.id, item.code, trans.sobId, item.name
            """)
    Stream<AccountResponse> getInvAccountByHeader(
            @Param("cid") Long cid,
            @Param("invHeaderId") Long invHeaderId
    );
     */
    @Query("""
                SELECT NEW com.xdp.inv.dto.response.AccountResponse(
                    acc.id,
                    acc.invTransactionId,
                    acc.accounting,
                    acc.type,
                    acc.amount,
                    trans.itemId,
                    trans.sobId
                )
                FROM InvAccounting acc
                    JOIN InvTransaction trans
                        ON acc.invTransactionId = trans.id
                       AND trans.companyId = acc.companyId
                WHERE acc.companyId = :cid
                  AND trans.invHeaderId = :invHeaderId
                  AND acc.status = 1
                """)
    Stream<AccountResponse> getInvAccountByHeader(
            @Param("cid") Long cid,
            @Param("invHeaderId") Long invHeaderId
    );

    /** Giai đoạn 2: projection cũ đọc Item Kho, giữ để đối chiếu.
    @Query("""
                SELECT
                    acc.id                AS id,
                    acc.invTransactionId  AS invTransactionId,
                    acc.accounting        AS accounting,
                    acc.type              AS type,
                    acc.amount            AS amount,
                    acc.segmentId         AS segmentId,
                    item.id               AS itemId,
                    item.code             AS itemCode,
                    trans.sobId           AS sobId,
                    item.name             AS itemName
                FROM InvAccounting acc
                    JOIN InvTransaction trans
                        ON acc.invTransactionId = trans.id
                       AND trans.companyId = acc.companyId
                    JOIN Item item
                        ON item.id = trans.itemId
                       AND item.companyId = acc.companyId
                WHERE acc.companyId = :cid
                  AND (acc.invTransactionId IN :transactionIds)
                  AND acc.status = 1
            """)
    Stream<AccountResponse> getInvAccountByTransactionIds(
            @Param("cid") Long cid,
            @Param("transactionIds") Set<Long> transactionIds
    );
     */
    @Query("""
                SELECT NEW com.xdp.inv.dto.response.AccountResponse(
                    acc.id,
                    acc.invTransactionId,
                    acc.accounting,
                    acc.type,
                    acc.amount,
                    trans.itemId,
                    trans.sobId,
                    acc.segmentId
                )
                FROM InvAccounting acc
                    JOIN InvTransaction trans
                        ON acc.invTransactionId = trans.id
                       AND trans.companyId = acc.companyId
                WHERE acc.companyId = :cid
                  AND (acc.invTransactionId IN :transactionIds)
                  AND acc.status = 1
                """)
    Stream<AccountResponse> getInvAccountByTransactionIds(
            @Param("cid") Long cid,
            @Param("transactionIds") Set<Long> transactionIds
    );

    /** Giai đoạn 2: projection cũ đọc Item Kho, giữ để đối chiếu.
    @Query("""
                SELECT
                    acc.id                AS id,
                    acc.lotTransactionId  AS lotTransactionId,
                    acc.accounting        AS accounting,
                    acc.type              AS type,
                    acc.amount            AS amount,
                    acc.segmentId         AS segmentId,
                    item.id               AS itemId,
                    item.code             AS itemCode,
                    item.name             AS itemName
                FROM InvAccounting acc
                    JOIN LotTransaction lotTrans
                        ON acc.lotTransactionId = lotTrans.id
                    JOIN Item item
                        ON item.id = lotTrans.itemId
                WHERE acc.companyId = :cid
                  AND (acc.lotTransactionId IN :lotTransactionIds)
                  AND acc.status = 1
            """)
    Stream<AccountResponse> getInvAccountByLotTransactionIds(
            @Param("cid") Long cid,
            @Param("lotTransactionIds") Set<Long> lotTransactionIds
    );
     */
    @Query("""
                SELECT NEW com.xdp.inv.dto.response.AccountResponse(
                    acc.id,
                    acc.lotTransactionId,
                    acc.accounting,
                    acc.type,
                    acc.amount,
                    lotTrans.itemId,
                    acc.segmentId
                )
                FROM InvAccounting acc
                    JOIN LotTransaction lotTrans
                        ON acc.lotTransactionId = lotTrans.id AND lotTrans.companyId = acc.companyId
                WHERE acc.companyId = :cid
                  AND (acc.lotTransactionId IN :lotTransactionIds)
                  AND acc.status = 1
                """)
    Stream<AccountResponse> getInvAccountByLotTransactionIds(
            @Param("cid") Long cid,
            @Param("lotTransactionIds") Set<Long> lotTransactionIds
    );

    /** Giai đoạn 2: projection cũ đọc Item Kho, giữ để đối chiếu.
    @Query("""
                SELECT
                    acc.id                AS id,
                    acc.invTransactionId  AS invTransactionId,
                    acc.accounting        AS accounting,
                    acc.type              AS type,
                    acc.refType           AS refType,
                    acc.amount            AS amount,
                    item.id               AS itemId,
                    item.code             AS itemCode,
                    trans.sobId           AS sobId,
                    item.name             AS itemName
                FROM InvAccounting acc
                    JOIN InvTransaction trans
                        ON acc.invTransactionId = trans.id
                       AND trans.companyId = acc.companyId
                    JOIN Item item
                        ON item.id = trans.itemId
                       AND item.companyId = acc.companyId
                WHERE acc.companyId = :cid
                  AND trans.invHeaderId = :invHeaderId
                  AND ('#' = :refType OR acc.refType = :refType)
                  AND acc.status = 1
                GROUP BY
                    acc.id, acc.invTransactionId, acc.accounting, acc.type, acc.refType,
                    acc.amount, item.id, item.code, trans.sobId, item.name
            """)
    Stream<AccountResponse> getInvAccountBy(
            @Param("cid") Long cid,
            @Param("invHeaderId") Long invHeaderId,
            @Param("refType") String refType
    );
     */
    @Query("""
                SELECT NEW com.xdp.inv.dto.response.AccountResponse(
                    acc.id,
                    acc.invTransactionId,
                    acc.accounting,
                    acc.type,
                    acc.refType,
                    acc.amount,
                    trans.itemId,
                    trans.sobId
                )
                FROM InvAccounting acc
                    JOIN InvTransaction trans
                        ON acc.invTransactionId = trans.id
                       AND trans.companyId = acc.companyId
                WHERE acc.companyId = :cid
                  AND trans.invHeaderId = :invHeaderId
                  AND ('#' = :refType OR acc.refType = :refType)
                  AND acc.status = 1
                """)
    Stream<AccountResponse> getInvAccountBy(
            @Param("cid") Long cid,
            @Param("invHeaderId") Long invHeaderId,
            @Param("refType") String refType
    );


    void deleteByCompanyIdAndInvTransactionIdIn(Long cid, Set<Long> invTransactionIds);

    @Query("""
                SELECT acc
                FROM InvAccounting acc
                    JOIN InvTransaction trans
                        ON acc.invTransactionId = trans.id
                       AND trans.companyId = acc.companyId
                WHERE acc.companyId = :cid
                  AND trans.invHeaderId IN :invHeaderIds
                  AND acc.status = 1
                """)
    List<InvAccounting> getInvAccountByHeaders(
            @Param("cid") Long cid,
            @Param("invHeaderIds") Set<Long> invHeaderIds
    );

}
