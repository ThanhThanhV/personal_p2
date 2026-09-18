package com.xdp.inv.repository;

import com.xdp.inv.model.ItemExchange;
import com.xdp.lib.repo.BaseRepo;
import com.xdp.scm_inv.sdk.dto.ItemExchangeDTO;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;

@Repository
public interface ItemExchangeRepo extends BaseRepo<ItemExchange, Long> {

    List<ItemExchange> findByCompanyId(Long companyId);

    @Query("SELECT e FROM ItemExchange e WHERE e.companyId = :companyId AND e.id = :id")
    Optional<ItemExchange> findByCompanyIdAndId(@Param("companyId") Long companyId,
                                                @Param("id") Long id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT e FROM ItemExchange e WHERE e.companyId = :companyId AND e.id = :id")
    Optional<ItemExchange> findByCompanyIdAndIdForUpdate(@Param("companyId") Long companyId,
                                                         @Param("id") Long id);

    List<ItemExchange> findByCompanyIdAndItemId(Long companyId, Long itemId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT e FROM ItemExchange e WHERE e.companyId = :companyId "
            + "AND e.itemId = :itemId ORDER BY e.id")
    List<ItemExchange> findByCompanyIdAndItemIdForUpdate(@Param("companyId") Long companyId,
                                                         @Param("itemId") Long itemId);

    Stream<ItemExchange> findByCompanyIdAndItemIdIn(Long companyId, Set<Long> itemIds);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT e FROM ItemExchange e WHERE e.companyId = :companyId "
            + "AND e.itemId IN :itemIds ORDER BY e.itemId, e.id")
    List<ItemExchange> findByCompanyIdAndItemIdInForUpdate(@Param("companyId") Long companyId,
                                                           @Param("itemIds") Set<Long> itemIds);

    @Query("SELECT e FROM ItemExchange e WHERE e.companyId = :companyId AND e.itemId = :itemId "
            + "AND UPPER(TRIM(e.fromUnit)) = UPPER(TRIM(:fromUnit)) "
            + "AND UPPER(TRIM(e.toUnit)) = UPPER(TRIM(:toUnit))")
    Optional<ItemExchange> findByUnique(@Param("companyId") Long companyId,
                                        @Param("itemId") Long itemId,
                                        @Param("fromUnit") String fromUnit,
                                        @Param("toUnit") String toUnit);

    @Modifying
    @Query("delete ItemExchange e WHERE e.companyId = :companyId AND e.itemId = :itemId")
    void removeAllByItem(@Param("companyId") Long companyId,
                         @Param("itemId") Long itemId);

    @Query("""
                SELECT MAX(ite.modifiedDate)
                FROM ItemExchange ite
                WHERE ite.companyId = :cid
            """)
    Instant getMaxLastModifiedDate(@Param("cid") Long cid);

    @Query("""
             SELECT NEW com.xdp.scm_inv.sdk.dto.ItemExchangeDTO(
                    ite.id, ite.itemId, it.code, ite.rate, ite.quantityStep, ite.fromUnit, ite.toUnit, ite.lock,
                    ite.companyId, ite.createDate, ite.createBy, ite.modifiedDate,
                    ite.updateBy, ite.version, ite.status
                )
            FROM ItemExchange ite
            INNER JOIN Item it ON it.id = ite.itemId
            WHERE ite.companyId = :companyId
              AND (it.id IN :itemIds)
              AND (ite.status = 1)
            ORDER BY ite.createDate DESC
            """)
    Stream<ItemExchangeDTO> getItemExchangeDTOByIds(
            @Param("companyId") Long companyId,
            @Param("itemIds") Set<Long> itemIds
        );

    @Query("""
             SELECT NEW com.xdp.scm_inv.sdk.dto.ItemExchangeDTO(
                    ite.id, ite.itemId, it.code, ite.rate, ite.quantityStep, ite.fromUnit, ite.toUnit, ite.lock,
                    ite.companyId, ite.createDate, ite.createBy, ite.modifiedDate,
                    ite.updateBy, ite.version, ite.status
                )
            FROM ItemExchange ite
            INNER JOIN Item it ON it.id = ite.itemId
            WHERE ite.companyId = :companyId
              AND (it.code IN :itemCodes)
              AND (ite.status = 1)
            ORDER BY ite.createDate DESC
            """)
    Stream<ItemExchangeDTO> getItemExchangeDTOByCodes(
            @Param("companyId") Long companyId,
            @Param("itemCodes") Set<String> itemCodes
    );

}


