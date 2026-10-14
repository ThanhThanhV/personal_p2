package com.xdp.inv.wms.request.repository;

import com.xdp.inv.wms.request.dto.WmsRequestTransactionDTO;
import com.xdp.inv.wms.request.model.WmsRequestFulfillment;
import com.xdp.lib.repo.BaseRepo;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;

@Repository
public interface WmsRequestFulfillmentRepo extends BaseRepo<WmsRequestFulfillment, Long> {

    Optional<WmsRequestFulfillment> findByCompanyIdAndId(
            Long companyId,
            Long id
    );

    Stream<WmsRequestFulfillment> streamAllByCompanyIdAndInvHeaderId(
            Long companyId, Long invHeaderId);

    /**
     * Giao dịch GI đã ghi sổ của các REQ-GI: liên kết fulfillment ở trạng thái ISSUED (cùng điều kiện
     * dùng để tính executedQuantity của dòng yêu cầu), số lượng = phần đã xuất của liên kết.
     */
    @Query("""
            SELECT new com.xdp.inv.wms.request.dto.WmsRequestTransactionDTO(
                f.requestHeaderId, f.requestLineId, h.transaction, h.id, t.id, h.code,
                h.transDate, h.documentDate, h.status, h.canceled,
                t.itemId, f.issuedQuantity, t.unit, t.unitCost)
            FROM WmsRequestFulfillment f, InvHeader h, InvTransaction t
            WHERE f.companyId = :cid
              AND f.requestHeaderId IN :requestIds
              AND f.documentType = :documentType
              AND f.state = :state
              AND h.id = f.invHeaderId AND h.companyId = :cid
              AND t.id = f.invTransactionId AND t.companyId = :cid
            ORDER BY h.transDate, h.code
            """)
    List<WmsRequestTransactionDTO> findIssuedTransactions(
            @Param("cid") Long cid,
            @Param("requestIds") Collection<Long> requestIds,
            @Param("documentType") String documentType,
            @Param("state") String state);

    Stream<WmsRequestFulfillment> streamAllByCompanyIdAndRequestLineIdIn(
            Long companyId, Collection<Long> requestLineIds);

    Stream<WmsRequestFulfillment> streamAllByCompanyIdAndTaskLineIdIn(
            Long companyId, Collection<Long> taskLineIds);

    Stream<WmsRequestFulfillment> streamAllByCompanyIdAndInvTransactionIdIn(
            Long companyId, Collection<Long> invTransactionIds);

    Stream<WmsRequestFulfillment> streamAllByCompanyIdAndLotTransactionIdIn(
            Long companyId, Collection<Long> lotTransactionIds);

    boolean existsByCompanyIdAndRequestHeaderIdAndStateIn(
            Long companyId, Long requestHeaderId, Set<String> states);
}
