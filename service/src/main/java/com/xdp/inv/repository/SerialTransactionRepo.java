package com.xdp.inv.repository;

import com.xdp.inv.dto.response.SerialTransactionResponse;
import com.xdp.inv.dto.response.SerialByHeaderResponse;
import com.xdp.inv.model.SerialTransaction;
import com.xdp.lib.repo.BaseRepo;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Set;

@Repository
public interface SerialTransactionRepo extends BaseRepo<SerialTransaction, Long> {

    List<SerialTransaction> findByCompanyIdAndTransactionIdAndState(Long companyId,
                                                                          Long transactionId,
                                                                          String state);

    List<SerialTransaction> findByCompanyIdAndTransactionIdInAndState(
            Long companyId, Set<Long> transactionIds, String state);

    List<SerialTransaction> findByCompanyIdAndTransactionIdIn(Long companyId, Set<Long> transactionIds);

    List<SerialTransaction> findByCompanyIdAndHeaderIdAndState(Long companyId, Long headerId, String state);

    List<SerialTransaction> findByCompanyIdAndHeaderIdInAndState(
            Long companyId, Set<Long> headerIds, String state);

    List<SerialTransaction> findByCompanyIdAndSerialIdInAndState(
            Long companyId, Set<Long> serialIds, String state);

    boolean existsByCompanyIdAndSerialIdInAndTransformationIdIsNotNull(
            Long companyId, Set<Long> serialIds);

    /** Giai đoạn 2: bản cũ JOIN danh mục, lưu để đối chiếu khi chuyển sang MD.
    @Query("""
        SELECT NEW com.xdp.inv.dto.response.SerialTransactionResponse(
            serial.id,
            serial.serialCode,
            ih.code,
            ih.transaction,
            COALESCE(ih.transDate, transaction.createDate),
            i.id,
            i.code,
            i.name,
            lot.id,
            lot.code,
            site.id,
            site.code,
            site.name,
            w.id,
            w.code,
            w.name,
            transaction.locationId,
            location.code,
            location.name,
            transaction.toSiteId,
            toSite.code,
            toSite.name,
            transaction.toWarehouseId,
            toW.code,
            toW.name,
            transaction.toLocationId,
            toLocation.code,
            toLocation.name,
            transaction.toLotId,
            toLot.code
            , transaction.headerId
            , ih.transType
            , ih.refCode
            , ih.refType
            , transaction.state
            , ih.status
            , transaction.transformationId
            , transaction.transformationType
            , transaction.relationType
            , transaction.relatedSerialId
            , relatedSerial.serialCode
            , relatedSerial.supplierSerialCode
            , transaction.referenceCode
            , transaction.reason
        )
        FROM Serial serial
        JOIN SerialTransaction transaction ON transaction.serialId = serial.id
        LEFT JOIN InvHeader ih ON transaction.headerId = ih.id
            AND ih.companyId = serial.companyId
        LEFT JOIN Serial relatedSerial ON relatedSerial.id = transaction.relatedSerialId
            AND relatedSerial.companyId = serial.companyId
        LEFT JOIN Item i ON i.id = serial.itemId
            AND i.companyId = serial.companyId
        LEFT JOIN Warehouse w ON w.id = transaction.warehouseId
            AND w.companyId = serial.companyId
        LEFT JOIN Site site ON site.id = transaction.siteId
            AND site.companyId = serial.companyId
        LEFT JOIN LotMaster lot ON lot.id = transaction.lotId
            AND lot.companyId = serial.companyId
        LEFT JOIN Warehouse toW ON toW.id = transaction.toWarehouseId
            AND toW.companyId = serial.companyId
        LEFT JOIN Site toSite ON toSite.id = transaction.toSiteId
            AND toSite.companyId = serial.companyId
        LEFT JOIN LotMaster toLot ON toLot.id = transaction.toLotId
            AND toLot.companyId = serial.companyId
        LEFT JOIN WarehouseLocation location ON location.id = transaction.locationId
            AND location.companyId = serial.companyId
        LEFT JOIN WarehouseLocation toLocation ON toLocation.id = transaction.toLocationId
            AND toLocation.companyId = serial.companyId
        WHERE serial.companyId = :companyId
          AND serial.id = :serialId
        ORDER BY transaction.createDate DESC
        """)
    List<SerialTransactionResponse> getTransactionBySerialId(@Param("companyId") Long companyId, @Param("serialId") Long serialId);
     */
    @Query("""
        SELECT NEW com.xdp.inv.dto.response.SerialTransactionResponse(
            serial.id,
            serial.serialCode,
            ih.code,
            ih.transaction,
            COALESCE(ih.transDate, transaction.createDate),
            serial.itemId,
            lot.id,
            lot.code,
            transaction.siteId,
            transaction.warehouseId,
            transaction.locationId,
            transaction.toSiteId,
            transaction.toWarehouseId,
            transaction.toLocationId,
            transaction.toLotId,
            toLot.code,
            transaction.headerId,
            ih.transType,
            ih.refCode,
            ih.refType,
            transaction.state,
            ih.status,
            transaction.transformationId,
            transaction.transformationType,
            transaction.relationType,
            transaction.relatedSerialId,
            relatedSerial.serialCode,
            relatedSerial.supplierSerialCode,
            transaction.referenceCode,
            transaction.reason
        )
        FROM Serial serial
        JOIN SerialTransaction transaction ON transaction.serialId = serial.id
        LEFT JOIN InvHeader ih ON transaction.headerId = ih.id
            AND ih.companyId = serial.companyId
        LEFT JOIN Serial relatedSerial ON relatedSerial.id = transaction.relatedSerialId
            AND relatedSerial.companyId = serial.companyId
        LEFT JOIN LotMaster lot ON lot.id = transaction.lotId
            AND lot.companyId = serial.companyId
        LEFT JOIN LotMaster toLot ON toLot.id = transaction.toLotId
            AND toLot.companyId = serial.companyId
        WHERE serial.companyId = :companyId
          AND serial.id = :serialId
        ORDER BY transaction.createDate DESC
        """)
    List<SerialTransactionResponse> getTransactionBySerialId(@Param("companyId") Long companyId, @Param("serialId") Long serialId);

    /** Doc giao dich ACTIVE cuoi cua ca trang serial bang mot truy van. */
    @Query(value = """
            SELECT DISTINCT ON (st.serial_id)
                   st.serial_id AS serialId,
                   ih.transaction AS transaction
            FROM scm_inv_service.serial_transaction st
            JOIN scm_inv_service.inv_header ih
              ON ih.id = st.header_id
             AND ih.company_id = st.company_id
            WHERE st.company_id = :companyId
              AND st.serial_id IN (:serialIds)
              AND st.state = :activeState
            ORDER BY st.serial_id, st.create_date DESC NULLS LAST, st.id DESC
            """, nativeQuery = true)
    List<LatestActiveSerialTransaction> findLatestActiveBySerialIds(
            @Param("companyId") Long companyId,
            @Param("serialIds") Set<Long> serialIds,
            @Param("activeState") String activeState);

    @Query("""
            SELECT DISTINCT wts.transactionId
            FROM SerialTransaction wts
            WHERE wts.companyId = :companyId
              AND wts.headerId = :headerId
            """)
    List<Long> findByCompanyIdAndHeaderId(@Param("companyId")Long companyId, @Param("headerId")Long headerId);

    @Modifying
    @Transactional
    @Query("""
        DELETE FROM SerialTransaction wts
        WHERE wts.companyId = :companyId
          AND wts.transactionId IN :transactionIds
        """)
    void deleteByCompanyIdAndTransactionIdIn(@Param("companyId") Long companyId,
                                             @Param("transactionIds") Set<Long> transactionIds);

    @Modifying
    @Transactional
    @Query("""
        DELETE FROM SerialTransaction wts
        WHERE wts.companyId = :companyId
          AND wts.headerId = :headerId
          AND wts.state = :state
        """)
    void deleteByCompanyIdAndHeaderIdAndState(@Param("companyId") Long companyId,
                                              @Param("headerId") Long headerId,
                                              @Param("state") String state);

    @Modifying
    @Transactional
    @Query("""
        DELETE FROM SerialTransaction serial
        WHERE serial.companyId = :companyId
          AND serial.id IN :ids
        """)
    void deleteByCompanyIdAndIdIn(
            @Param("companyId") Long companyId,
            @Param("ids") Set<Long> ids);

}
