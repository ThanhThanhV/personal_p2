package com.xdp.inv.repository;

import com.xdp.inv.model.ItemExchange;
import com.xdp.lib.repo.BaseRepo;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;

@Repository
public interface ItemExchangeRepo extends BaseRepo<ItemExchange, Long> {

    @Query("SELECT e FROM ItemExchange e WHERE e.companyId = :companyId AND e.id = :id")
    Optional<ItemExchange> findByCompanyIdAndId(@Param("companyId") Long companyId,
                                                @Param("id") Long id);

    @Query("SELECT e FROM ItemExchange e WHERE e.companyId = :companyId AND e.itemId = :itemId")
    List<ItemExchange> findActiveByItem(@Param("companyId") Long companyId,
                                        @Param("itemId") Long itemId);

    @Query("SELECT e FROM ItemExchange e WHERE e.companyId = :companyId AND e.itemId IN :itemIds")
    Stream<ItemExchange> findActiveByItems(@Param("companyId") Long companyId,
                                           @Param("itemIds") Set<Long> itemIds);

    @Query("SELECT e FROM ItemExchange e WHERE e.companyId = :companyId AND e.itemId = :itemId AND e.fromUnit = :fromUnit AND e.toUnit = :toUnit")
    Optional<ItemExchange> findByUnique(@Param("companyId") Long companyId,
                                        @Param("itemId") Long itemId,
                                        @Param("fromUnit") String fromUnit,
                                        @Param("toUnit") String toUnit);

    @Modifying
    @Query("delete ItemExchange e WHERE e.companyId = :companyId AND e.itemId = :itemId")
    void removeAllByItem(@Param("companyId") Long companyId,
                         @Param("itemId") Long itemId);

}


