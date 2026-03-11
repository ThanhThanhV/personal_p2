package com.xdp.inv.repository;

import com.xdp.inv.model.ItemWarehouseReservation;
import com.xdp.lib.repo.BaseRepo;
import com.xdp.scm_inv.sdk.dto.ItemWarehouseReservationDTO;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Set;
import java.util.stream.Stream;

@Repository
public interface ItemWarehouseReservationRepo extends BaseRepo<ItemWarehouseReservation, Long> {

    @Query("""
            SELECT NEW com.xdp.scm_inv.sdk.dto.ItemWarehouseReservationDTO(
                iwhr.id, iwhr.itemWarehouseId, iwhr.siteId, iwhr.warehouseId, iwhr.locationId, iwhr.locationType,
                iwhr.itemId, iwhr.sourceType, iwhr.sourceHeaderId, iwhr.sourceTransId, iwhr.quantity, iwhr.state,
                iwhr.companyId, iwhr.createDate, iwhr.createBy, iwhr.modifiedDate,
                iwhr.updateBy, iwhr.version, iwhr.status
            )
            FROM ItemWarehouseReservation iwhr
            WHERE iwhr.companyId = :cid
              AND (iwhr.siteId IN :siteIds)
              AND (iwhr.warehouseId IN :warehouseIds)
              AND (iwhr.itemId IN :itemIds)
              AND ('#' IN :states OR iwhr.state IN :states)
              AND (iwhr.status = 1)
            """)
    Stream<ItemWarehouseReservationDTO> getItemWarehouseReservationDTOsBy(
            @Param("companyId") Long cid,
            @Param("siteIds") Set<Long> siteIds,
            @Param("warehouseIds") Set<Long> warehouseIds,
            @Param("itemIds") Set<Long> itemIds,
            @Param("states") Set<String> states
    );

}