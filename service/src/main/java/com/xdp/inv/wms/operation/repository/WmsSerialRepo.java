package com.xdp.inv.wms.operation.repository;

import com.xdp.inv.wms.operation.dto.WmsSerialDetailResponse;
import com.xdp.inv.wms.operation.dto.projection.WmsTaskProjection;
import com.xdp.inv.wms.operation.model.WmsSerial;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.repo.BaseRepo;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface WmsSerialRepo extends BaseRepo<WmsSerial, Long> {

    @Query("""
        SELECT NEW com.xdp.inv.wms.operation.dto.WmsSerialDetailResponse(
            serial.id,
            serial.serialCode,
            i.id,
            i.code,
            lot.id,
            lot.code,
            site.id,
            site.code,
            w.id,
            w.code,
            transaction.locationId
        )
        FROM WmsSerial serial
        JOIN WmsInvTransactionSerial transaction ON transaction.serialId = serial.id
        LEFT JOIN Item i ON i.id = serial.itemId
        LEFT JOIN Warehouse w ON w.id = transaction.warehouseId
        LEFT JOIN Site site ON site.id = transaction.siteId
        LEFT JOIN LotMaster lot ON lot.id = transaction.lotId
        WHERE serial.companyId = :companyId
          AND (-1 IN :transactionIds OR transaction.transactionId IN :transactionIds)
          AND (
                :keyword = '#'
                OR LOWER(serial.serialCode) LIKE LOWER(CONCAT('%', :keyword, '%'))
                OR LOWER(i.code) LIKE LOWER(CONCAT('%', :keyword, '%'))
                OR LOWER(lot.code) LIKE LOWER(CONCAT('%', :keyword, '%'))
                OR LOWER(site.code) LIKE LOWER(CONCAT('%', :keyword, '%'))
                OR LOWER(w.code) LIKE LOWER(CONCAT('%', :keyword, '%'))
          )
        ORDER BY serial.createDate DESC
        """)
    Page<WmsSerialDetailResponse> search(@Param("companyId") Long companyId,
                                         @Param("keyword") String keyword,
                                         @Param("transactionIds") List<Long> transactionIds,
                                         Pageable pageable);

    Optional<WmsSerial> findByCompanyIdAndSerialCode(Long companyId, String serialCode);

}