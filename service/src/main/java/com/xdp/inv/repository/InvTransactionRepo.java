package com.xdp.inv.repository;

import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.inv.dto.response.ItemTransactionResponse;
import com.xdp.inv.model.InvTransaction;
import com.xdp.lib.repo.BaseRepo;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;

@Repository
public interface InvTransactionRepo extends BaseRepo<InvTransaction, Long> {

    Optional<InvTransaction> findByCompanyIdAndId(Long cid, Long id);

    List<InvTransaction> findByCompanyIdAndItemId(Long cid, Long itemId);

    List<InvTransaction> findByCompanyIdAndState(Long cid, String state);

    @Query("SELECT i FROM InvTransaction i" +
            "    WHERE i.companyId = :companyId " +
            "       AND (i.itemCode LIKE CONCAT('%', :keyword, '%') OR :keyword = '#') " +
            "       AND (-1 = :status OR i.status = :status) " +
            "    ORDER BY i.createDate DESC ")
    Page<InvTransaction> findByCompanyId(
            @Param("companyId") Long companyId,
            @Param("keyword") String keyword,
            @Param("status") Integer status,
            Pageable pageable
    );


    @Query("SELECT i FROM InvTransaction i WHERE i.companyId = :companyId and i.code in :codes")
    Stream<InvTransaction> getByCodes(@Param("companyId") Long companyId, @Param("codes") Set<String> codes);

    @Query("SELECT trans.id as id, trans.itemId as itemId,trans.invHeader as invHeader, i.name as itemName, i.code as itemCode, trans.fromSite as fromSite ," +
            " trans.fromWarehouse as fromWarehouse, trans.toSite as toSite, trans.toWarehouse as toWarehouse, " +
            " trans.quantity as quantity, trans.totalAmount as totalAmount, trans.unitCost as unitCost, trans.unit as unit " +
            " FROM InvTransaction trans inner join Item i on i.id=trans.itemId  " +
            "    WHERE i.companyId = :companyId and trans.invHeader = :headerId" +
            "    ORDER BY trans.createDate DESC ")
    List<ItemTransactionResponse> getByHeader(
            @Param("companyId") Long companyId,
            @Param("headerId") Long headerId);


    @Query("SELECT trans.id as id, trans.itemId as itemId,trans.invHeader as invHeader, i.name as itemName, i.code as itemCode, trans.fromSite as fromSite ," +
            " trans.fromWarehouse as fromWarehouse, trans.toSite as toSite, trans.toWarehouse as toWarehouse, " +
            " trans.quantity as quantity, trans.totalAmount as totalAmount, trans.unitCost as unitCost, trans.unit as unit " +
            " FROM InvTransaction trans inner join Item i on i.id=trans.itemId  " +
            "    WHERE i.companyId = :companyId and trans.invHeader in :headerIds" +
            "    ORDER BY trans.createDate DESC ")
    Stream<ItemTransactionResponse> getByHeaders(
            @Param("companyId") Long companyId,
            @Param("headerIds") Set<Long> headerIds);


    @Query("SELECT trans.id as id, trans.itemId as itemId,trans.invHeader as invHeader, i.name as itemName, i.code as itemCode, trans.fromSite as fromSite ," +
            " trans.fromWarehouse as fromWarehouse, trans.toSite as toSite, trans.toWarehouse as toWarehouse, " +
            " trans.quantity as quantity, trans.totalAmount as totalAmount, trans.unitCost as unitCost, trans.unit as unit," +
            " trans.createBy as createBy,trans.createDate as createDate,trans.modifiedDate as modifiedDate, trans.updateBy as updateBy " +
            " FROM InvTransaction trans inner join Item i on i.id=trans.itemId  " +
            "    WHERE trans.companyId = :companyId " +
            "       AND trans.invHeader = :invHeader " +
            "       AND (trans.itemCode  LIKE CONCAT('%', :keyword, '%') OR :keyword = '#') " +
            "       AND (-1 = :status OR i.status = :status) " +
            "    ORDER BY trans.createDate DESC ")
    Page<ItemTransactionResponse> findByCompanyIdAndInvHeader(
            @Param("companyId") Long companyId,
            @Param("invHeader") Long invHeader,
            @Param("keyword") String keyword,
            @Param("status") Integer status,
            Pageable pageable
    );

    @Query("SELECT i FROM InvTransaction i" +
            "    WHERE i.companyId = :companyId " +
            "       AND i.itemId = :itemId " +
            "       AND (i.itemCode  LIKE CONCAT('%', :keyword, '%') OR :keyword = '#') " +
            "       AND (-1 = :status OR i.status = :status) " +
            "    ORDER BY i.createDate DESC ")
    Page<InvTransaction> findByCompanyIdAndItemId(
            @Param("companyId") Long companyId,
            @Param("itemId") Long itemId,
            @Param("keyword") String keyword,
            @Param("status") Integer status,
            Pageable pageable
    );

    @Query("""
            SELECT NEW com.xdp.scm_inv.sdk.dto.InvTransactionDTO(
                trans.id, trans.code, header.type, trans.invHeader, trans.itemId, trans.itemCode,
                it.unit AS unitBase, it.shelfLife AS shelfLife,
                it.pricingMethod, header.transaction, header.transCode, header.transDate,
                trans.fromSite, trans.fromWarehouse, trans.toSite, trans.toWarehouse, trans.lotId,
                trans.quantity, trans.unit, it.standardCost, trans.unitCost, trans.totalAmount,
                trans.state, header.status AS headerStatus,
                trans.companyId, trans.createDate, trans.createBy, trans.modifiedDate,
                trans.updateBy, trans.version, trans.status
            )
            FROM InvTransaction trans
                INNER JOIN Item it ON it.id = trans.itemId
                INNER JOIN InvHeader header ON header.id = trans.invHeader
            WHERE trans.companyId = :cid
              AND it.status = 1
              AND (
                    trans.invHeader = :invHeader
                    OR trans.status = 1
                  )
              AND trans.fromWarehouse IN :warehouseIds
              AND trans.fromSite IN :siteIds
              AND trans.itemId IN :itemIds
            ORDER BY trans.createDate DESC
            """)
    List<InvTransactionDTO> getInvTransactionDTOsBy(
            @Param("cid") Long cid,
            @Param("invHeader") Long invHeader,
            @Param("warehouseIds") Set<Long> warehouseIds,
            @Param("siteIds") Set<Long> siteIds,
            @Param("itemIds") Set<Long> itemIds
    );

    @Query("""
            SELECT NEW com.xdp.scm_inv.sdk.dto.InvTransactionDTO(
                trans.id, trans.code, header.type, trans.invHeader, trans.itemId, trans.itemCode,
                it.unit AS unitBase, it.shelfLife AS shelfLife,
                it.pricingMethod, header.transaction, header.transCode, header.transDate,
                trans.fromSite, trans.fromWarehouse, trans.toSite, trans.toWarehouse, trans.lotId,
                trans.quantity, trans.unit, it.standardCost, trans.unitCost, trans.totalAmount,
                trans.state, header.status AS headerStatus,
                trans.companyId, trans.createDate, trans.createBy, trans.modifiedDate,
                trans.updateBy, trans.version, trans.status
            )
            FROM InvTransaction trans
                INNER JOIN Item it ON it.id = trans.itemId
                INNER JOIN InvHeader header ON header.id = trans.invHeader
            WHERE trans.companyId = :cid
              AND it.status = 1
              AND trans.invHeader = :invHeader
            ORDER BY trans.createDate DESC
            """)
    Stream<InvTransactionDTO> getInvTransactionDTOsBy(
            @Param("cid") Long cid,
            @Param("invHeader") Long invHeader
    );

    @Query("""
            SELECT NEW com.xdp.scm_inv.sdk.dto.InvTransactionDTO(
                trans.id, trans.code, header.type, trans.invHeader, trans.itemId, trans.itemCode,
                it.unit AS unitBase, it.shelfLife AS shelfLife,
                it.pricingMethod, header.transaction, header.transCode, header.transDate,
                trans.fromSite, trans.fromWarehouse, trans.toSite, trans.toWarehouse, trans.lotId,
                trans.quantity, trans.unit, it.standardCost, trans.unitCost, trans.totalAmount,
                trans.state, header.status AS headerStatus,
                trans.companyId, trans.createDate, trans.createBy, trans.modifiedDate,
                trans.updateBy, trans.version, trans.status
            )
            FROM InvTransaction trans
                JOIN InvHeader header ON header.id = trans.invHeader
                INNER JOIN Item it ON it.id = trans.itemId
            WHERE trans.companyId = :cid
              AND it.status = 1
              AND (trans.id IN :ids)
            ORDER BY trans.createDate DESC
            """)
    Stream<InvTransactionDTO> getInvTransactionDTOsBy(
            @Param("cid") Long cid,
            @Param("ids") Set<Long> ids
    );

    void deleteByCompanyIdAndIdIn(Long cid, Set<Long> ids);

}
