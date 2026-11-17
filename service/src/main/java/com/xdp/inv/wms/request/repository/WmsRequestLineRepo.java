package com.xdp.inv.wms.request.repository;

import com.xdp.inv.wms.request.dto.projection.WmsRequestLineRefProjection;
import com.xdp.inv.wms.request.dto.WmsRequestTransactionDTO;
import com.xdp.inv.wms.request.model.WmsRequestLine;
import com.xdp.lib.repo.BaseRepo;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;
import java.util.stream.Stream;

@Repository
public interface WmsRequestLineRepo extends BaseRepo<WmsRequestLine, Long> {

    /**
     * Giao dịch GR đã duyệt nhập theo các REQ-GR: InvTransaction.refId = dòng yêu cầu
     * (cùng tham chiếu dùng để cộng executedQuantity của dòng yêu cầu).
     */
    @Query("""
            SELECT NEW com.xdp.inv.wms.request.dto.WmsRequestTransactionDTO(
                l.headerId, l.id, h.transaction, h.id, t.id, h.code,
                h.transDate, h.documentDate, h.status, h.canceled,
                t.itemId, t.quantity, t.unit, t.unitCost)
            FROM WmsRequestLine l, InvTransaction t, InvHeader h
            WHERE l.companyId = :cid
              AND l.headerId IN :requestIds
              AND t.companyId = :cid AND t.refId = l.id
              AND h.id = t.invHeaderId AND h.companyId = :cid
              AND h.transaction = :transaction
              AND h.requestSourceType = :requestSourceType
              AND h.status = :approvedStatus
            ORDER BY h.transDate, h.code
            """)
    List<WmsRequestTransactionDTO> findReceiptTransactions(
            @Param("cid") Long cid,
            @Param("requestIds") Collection<Long> requestIds,
            @Param("transaction") String transaction,
            @Param("requestSourceType") String requestSourceType,
            @Param("approvedStatus") Integer approvedStatus);

    @Query("SELECT l FROM WmsRequestLine l WHERE l.companyId = :cid AND l.headerCode = :requestCode")
    List<WmsRequestLine> findByCompanyIdAndRequestCode(@Param("cid") Long cid, @Param("requestCode") String requestCode);

    @Query("SELECT l FROM WmsRequestLine l WHERE l.companyId = :cid AND l.headerCode = :headerCode")
    List<WmsRequestLine> findByCompanyIdAndHeaderCode(@Param("cid") Long cid, @Param("headerCode") String headerCode);

    List<WmsRequestLine> findByCompanyIdAndHeaderId(Long cid, Long headerId);

    /** Giai đoạn 2: projection JOIN danh mục cũ, giữ để đối chiếu.
    @Query("""
            SELECT DISTINCT line.id AS id,
                   line.headerId AS headerId,
                   line.headerCode AS headerCode,
                   line.prdOrdId AS prdOrdId,
                   line.prdOrdCode AS prdOrdCode,
                   line.itemId AS itemId,
                   item.code AS itemCode,
                   item.name AS itemName,
                   line.reqQuantity AS reqQuantity,
                   line.executedQuantity AS executedQuantity,
                   line.cancelledQuantity AS cancelledQuantity,
                   line.unit AS unit,
                   line.unitPrice AS unitPrice,
                   line.amount AS amount,
                   line.siteId AS siteId,
                   site.code AS siteCode,
                   line.warehouseId AS warehouseId,
                   warehouse.code AS warehouseCode,
                   line.locationId AS locationId,
                   location.code AS locationCode,
                   location.name AS locationName,
                   line.lotId AS lotId,
                   lot.code AS lotCode,
                   line.toSiteId AS toSiteId,
                   targetSite.code AS toSiteCode,
                   line.toWarehouseId AS toWarehouseId,
                   targetWarehouse.code AS toWarehouseCode,
                   line.toLocationId AS toLocationId,
                   targetLocation.code AS toLocationCode,
                   targetLocation.name AS toLocationName
            FROM WmsRequestLine line
            LEFT JOIN Item item
                   ON item.id = line.itemId
                  AND item.companyId = :companyId
            LEFT JOIN Site site
                   ON site.id = line.siteId
                  AND site.companyId = :companyId
            LEFT JOIN Warehouse warehouse
                   ON warehouse.id = line.warehouseId
                  AND warehouse.companyId = :companyId
            LEFT JOIN WarehouseLocation location
                   ON location.id = line.locationId
                  AND location.companyId = :companyId
            LEFT JOIN LotMaster lot
                   ON lot.id = line.lotId
                  AND lot.companyId = :companyId
            LEFT JOIN Site targetSite
                   ON targetSite.id = line.toSiteId
                  AND targetSite.companyId = :companyId
            LEFT JOIN Warehouse targetWarehouse
                   ON targetWarehouse.id = line.toWarehouseId
                  AND targetWarehouse.companyId = :companyId
            LEFT JOIN WarehouseLocation targetLocation
                   ON targetLocation.id = line.toLocationId
                  AND targetLocation.companyId = :companyId
            WHERE line.companyId = :companyId
              AND line.headerId IN :requestHeaderIds
            ORDER BY line.id
            """)
    List<WmsRequestLineRefProjection> findReferenceLinesByHeaderIds(
            @Param("companyId") Long companyId,
            @Param("requestHeaderIds") Collection<Long> requestHeaderIds
    );
     */
    @Query("""
            SELECT DISTINCT line.id AS id,
                   line.headerId AS headerId,
                   line.headerCode AS headerCode,
                   line.prdOrdId AS prdOrdId,
                   line.prdOrdCode AS prdOrdCode,
                   line.itemId AS itemId,
                   line.reqQuantity AS reqQuantity,
                   line.executedQuantity AS executedQuantity,
                   line.cancelledQuantity AS cancelledQuantity,
                   line.unit AS unit,
                   line.unitPrice AS unitPrice,
                   line.amount AS amount,
                   line.siteId AS siteId,
                   line.warehouseId AS warehouseId,
                   line.locationId AS locationId,
                   line.lotId AS lotId,
                   lot.code AS lotCode,
                   line.toSiteId AS toSiteId,
                   line.toWarehouseId AS toWarehouseId,
                   line.toLocationId AS toLocationId
            FROM WmsRequestLine line
            LEFT JOIN LotMaster lot
                   ON lot.id = line.lotId
                  AND lot.companyId = :companyId
            WHERE line.companyId = :companyId
              AND line.headerId IN :requestHeaderIds
            ORDER BY line.id
            """)
    List<WmsRequestLineRefProjection> findReferenceLinesByHeaderIds(
            @Param("companyId") Long companyId,
            @Param("requestHeaderIds") Collection<Long> requestHeaderIds
    );

    default List<WmsRequestLineRefProjection> findReferenceLines(Long companyId, Long requestHeaderId) {
        return findReferenceLinesByHeaderIds(companyId, List.of(requestHeaderId));
    }

    Stream<WmsRequestLine> streamAllByCompanyIdAndHeaderId(
            Long cid,
            Long headerId
    );

    List<WmsRequestLine> findAllByCompanyIdAndHeaderIdIn(Long cid, Collection<Long> headerIds);

    Stream<WmsRequestLine> streamAllByCompanyIdAndHeaderIdIn(
            Long cid,
            Collection<Long> headerIds
    );

    List<WmsRequestLine> findAllByCompanyIdAndIdIn(Long cid, Collection<Long> ids);

    Stream<WmsRequestLine> streamAllByCompanyIdAndIdIn(Long cid, Collection<Long> ids);

    @Query("SELECT l FROM WmsRequestLine l WHERE l.companyId = :cid AND l.headerId IN :headerIds ORDER BY l.id")
    Stream<WmsRequestLine> streamAllByCompanyIdAndHeaderIdInOrderById(
            @Param("cid") Long cid, @Param("headerIds") Collection<Long> headerIds);

    @Modifying
    @Query("DELETE FROM WmsRequestLine l WHERE l.companyId = :cid AND l.headerCode = :requestCode")
    void deleteByCompanyIdAndRequestCode(@Param("cid") Long cid, @Param("requestCode") String requestCode);

}
