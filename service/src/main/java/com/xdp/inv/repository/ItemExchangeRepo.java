package com.xdp.inv.repository;

import com.xdp.inv.dto.projection.ItemLockIdentity;
import com.xdp.inv.model.ItemExchange;
import com.xdp.lib.repo.BaseRepo;
import com.xdp.md.sdk.dto.ItemExchangeDTO;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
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
// Danh mục do MD sở hữu; giữ query legacy cho đến khi hoàn tất chuyển luồng và báo cáo.
@Deprecated(forRemoval = true)
public interface ItemExchangeRepo extends BaseRepo<ItemExchange, Long> {

    // Doc ID/code theo batch de tao cung Redis namespace voi cac writer Item.
    @Query(value = """
            SELECT id AS id, code AS code
            FROM {h-schema}item
            WHERE company_id = :companyId
            AND id IN (:itemIds)
            ORDER BY id
            """, nativeQuery = true)
    List<ItemLockIdentity> findItemLockIdentities(@Param("companyId") Long companyId,
                                               @Param("itemIds") Set<Long> itemIds);

    // Chi doc scalar truoc Redis, tranh nap entity cu vao persistence context khi dang cho khoa.
    @Query("""
            SELECT e.itemId
            FROM ItemExchange e
            WHERE e.companyId = :companyId
            AND e.id = :id
            """)
    Optional<Long> findItemIdByCompanyIdAndId(@Param("companyId") Long companyId, @Param("id") Long id);

    List<ItemExchange> findByCompanyId(Long companyId);

    @Query("""
            SELECT e
            FROM ItemExchange e
            WHERE e.companyId = :companyId
            AND e.id = :id
            """)
    Optional<ItemExchange> findByCompanyIdAndId(@Param("companyId") Long companyId,
                                                @Param("id") Long id);

    List<ItemExchange> findByCompanyIdAndItemId(Long companyId, Long itemId);

    // UI quan tri can ca rule da tat; cac API batch hien huu van chi lay active.
    @Query("""
            SELECT e
            FROM ItemExchange e
            WHERE e.companyId = :companyId
            AND e.itemId = :itemId
            AND (:status IS NULL OR e.status = :status)
            """)
    Page<ItemExchange> findConfigurationPage(
            @Param("companyId") Long companyId, @Param("itemId") Long itemId,
            @Param("status") Integer status, Pageable pageable);

    Stream<ItemExchange> findByCompanyIdAndItemIdIn(Long companyId, Set<Long> itemIds);

    @Query("""
            SELECT e
            FROM ItemExchange e
            WHERE e.companyId = :companyId
            AND e.itemId IN :itemIds
            ORDER BY e.itemId, e.id
            """)
    List<ItemExchange> findConfigurationBatch(@Param("companyId") Long companyId,
                                              @Param("itemIds") Set<Long> itemIds);

    @Query("""
            SELECT e
            FROM ItemExchange e
            WHERE e.companyId = :companyId
            AND e.itemId = :itemId
            AND UPPER(TRIM(e.fromUnit)) = UPPER(TRIM(:fromUnit))
            AND UPPER(TRIM(e.toUnit)) = UPPER(TRIM(:toUnit))
            """)
    Optional<ItemExchange> findByUnique(@Param("companyId") Long companyId,
                                        @Param("itemId") Long itemId,
                                        @Param("fromUnit") String fromUnit,
                                        @Param("toUnit") String toUnit);

    @Modifying
    @Query("""
            delete ItemExchange e
            WHERE e.companyId = :companyId
            AND e.itemId = :itemId
            """)
    void removeAllByItem(@Param("companyId") Long companyId,
                         @Param("itemId") Long itemId);

    // Xoa cac dong bi bo khoi snapshot theo batch; giu pham vi company va Item da khoa.
    @Modifying(flushAutomatically = true)
    @Query("""
            DELETE ItemExchange e
            WHERE e.companyId = :companyId
              AND e.itemId IN :itemIds
              AND e.id IN :ids
            """)
    void removeConfigurationByIds(@Param("companyId") Long companyId,
                                  @Param("itemIds") Set<Long> itemIds,
                                  @Param("ids") Set<Long> ids);

    @Query("""
                SELECT MAX(ite.modifiedDate)
                FROM ItemExchange ite
                WHERE ite.companyId = :cid
            """)
    Instant getMaxLastModifiedDate(@Param("cid") Long cid);

    @Query("""
             SELECT NEW com.xdp.md.sdk.dto.ItemExchangeDTO(
                    ite.id, ite.itemId, it.code, ite.rate, ite.wholeQuantityOnly, ite.fromUnit, ite.toUnit, ite.lock,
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
             SELECT NEW com.xdp.md.sdk.dto.ItemExchangeDTO(
                    ite.id, ite.itemId, it.code, ite.rate, ite.wholeQuantityOnly, ite.fromUnit, ite.toUnit, ite.lock,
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


