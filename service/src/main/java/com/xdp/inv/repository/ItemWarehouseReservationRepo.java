package com.xdp.inv.repository;

import com.xdp.inv.dto.response.ReservationSumResponse;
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

    Stream<ItemWarehouseReservation> findByCompanyIdAndHeaderIdAndState(Long cid, Long sourceHeaderId, String state);

    @Query("""
                SELECT r
                FROM ItemWarehouseReservation r
                WHERE r.companyId = :cid
                  AND (-1 IN :headerIds OR r.headerId IN :headerIds)
                  AND r.transactionId IN :transactionIds
                  AND r.type = :type
                  AND r.status NOT IN :ignoreStates
            """)
    Stream<ItemWarehouseReservation> findReservations(
            @Param("cid") Long cid,
            @Param("headerIds") Set<Long> headerIds,
            @Param("transactionIds") Set<Long> transactionIds,
            @Param("type") String type,
            @Param("ignoreStates") Set<String> ignoreStates
    );

    Stream<ItemWarehouseReservation> findByCompanyIdAndIdIn(Long cid, Set<Long> ids);

    @Query("""
            SELECT r.refId as refId,
                   SUM(r.reservedQuantity) AS reservedQuantity
            FROM ItemWarehouseReservation r
            WHERE r.companyId = :cid
            AND r.transactionId IN :refTransactionIds
            AND r.type = :type
            AND r.state <> :cancelled
            GROUP BY r.refId
            """)
    Stream<ReservationSumResponse> sumReservedByRef(
            Long cid,
            Set<Long> refTransactionIds,
            String type,
            String cancelled
    );

    @Query("""
            SELECT NEW com.xdp.scm_inv.sdk.dto.ItemWarehouseReservationDTO(
                iwhr.id, iwhr.refId, iwhr.itemWarehouseId, iwhr.siteId,
                iwhr.warehouseId, iwhr.locationId, iwhr.locationType,
                iwhr.itemId, iwhr.type, iwhr.headerId, iwhr.transactionId,
                iwhr.reservedQuantity, iwhr.executedQuantity, iwhr.remainingQuantity, iwhr.state,
                iwhr.companyId, iwhr.createDate, iwhr.createBy, iwhr.modifiedDate,
                iwhr.updateBy, iwhr.version, iwhr.status
            )
            FROM ItemWarehouseReservation iwhr
            WHERE iwhr.companyId = :cid
              AND (iwhr.transactionId IN :transactionIds)
              AND ('#' = :type OR iwhr.type = :type)
              AND ('#' IN :ignoreStates OR iwhr.state NOT IN :ignoreStates)
              AND (iwhr.status = 1)
            """)
    Stream<ItemWarehouseReservationDTO> getItemWarehouseReservationDTOsBy(
            @Param("cid") Long cid,
            @Param("transactionIds") Set<Long> transactionIds,
            @Param("type") String type,
            @Param("ignoreStates") Set<String> ignoreStates
    );

    @Query("""
            SELECT NEW com.xdp.scm_inv.sdk.dto.ItemWarehouseReservationDTO(
                iwhr.id, iwhr.refId, iwhr.itemWarehouseId, iwhr.siteId,
                iwhr.warehouseId, iwhr.locationId, iwhr.locationType,
                iwhr.itemId, iwhr.type, iwhr.headerId, iwhr.transactionId,
                iwhr.reservedQuantity, iwhr.executedQuantity, iwhr.remainingQuantity, iwhr.state,
                iwhr.companyId, iwhr.createDate, iwhr.createBy, iwhr.modifiedDate,
                iwhr.updateBy, iwhr.version, iwhr.status
            )
            FROM ItemWarehouseReservation iwhr
            WHERE iwhr.companyId = :cid
              AND (iwhr.id IN :ids)
              AND ('#' = :type OR iwhr.type = :type)
              AND ('#' IN :ignoreStates OR iwhr.state NOT IN :ignoreStates)
              AND (iwhr.status = 1)
            """)
    Stream<ItemWarehouseReservationDTO> getItemWarehouseReservationDTOsByIDs(
            @Param("cid") Long cid,
            @Param("ids") Set<Long> ids,
            @Param("type") String type,
            @Param("ignoreStates") Set<String> ignoreStates
    );

    @Query("""
            SELECT NEW com.xdp.scm_inv.sdk.dto.ItemWarehouseReservationDTO(
                iwhr.id, iwhr.refId, iwhr.itemWarehouseId, iwhr.siteId,
                iwhr.warehouseId, iwhr.locationId, iwhr.locationType,
                iwhr.itemId, iwhr.type, iwhr.headerId, iwhr.transactionId,
                iwhr.reservedQuantity, iwhr.executedQuantity, iwhr.remainingQuantity, iwhr.state,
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
            @Param("cid") Long cid,
            @Param("siteIds") Set<Long> siteIds,
            @Param("warehouseIds") Set<Long> warehouseIds,
            @Param("itemIds") Set<Long> itemIds,
            @Param("states") Set<String> states
    );

}