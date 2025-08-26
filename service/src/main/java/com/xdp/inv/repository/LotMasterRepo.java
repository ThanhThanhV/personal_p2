package com.xdp.inv.repository;

import com.xdp.inv.model.LotMaster;
import com.xdp.lib.repo.BaseRepo;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;

@Repository
public interface LotMasterRepo extends BaseRepo<LotMaster, Long> {

    @Modifying
    @Query("delete LotMaster lot where lot.companyId= :companyId and lot.invTransactionId in" +
            " (select tran.id from InvTransaction tran where tran.companyId= :companyId and tran.invHeader = :headerId)")
    public void deleteByHeaderId(@Param("companyId") Long companyId,@Param("headerId") Long headerId);

    @Query("select lot from LotMaster lot where lot.companyId = :companyId and lot.id in :ids")
    Stream<LotMaster> getAllLotBy(@Param("companyId") Long companyId, @Param("ids") Set<Long> ids);


    @Query("select lot from LotMaster lot where lot.companyId = :companyId and lot.id = :id")
    Optional<LotMaster> getById(@Param("companyId") Long companyId, @Param("id") Long id);


    @Modifying
    @Query("update LotMaster  lot set lot.quantity= :quantity, lot.status= :status where lot.companyId= :companyId and lot.id in :ids")
    public void updateQuantity(@Param("companyId")Long companyId,
                               @Param("quantity") Long quantity,
                               @Param("status") Integer status,
                               @Param("ids") Set<Long> ids);

    /**
     * Tìm tất cả lot theo invHeader
     */
    @Query("select lot from LotMaster lot " +
           "inner join InvTransaction tran on tran.id = lot.invTransactionId " +
           "where lot.companyId = :companyId and tran.invHeader = :invHeaderId " +
           "order by lot.createDate desc")
    Page<LotMaster> findAllByInvHeader(@Param("companyId") Long companyId, @Param("invHeaderId") Long invHeaderId, Pageable pageable);

    /**
     * Tìm tất cả lot theo invHeader với status
     */
    @Query("select lot from LotMaster lot " +
           "inner join InvTransaction tran on tran.id = lot.invTransactionId " +
           "where lot.companyId = :companyId and tran.invHeader = :invHeaderId " +
           "and lot.status = :status " +
           "order by lot.createDate desc")
    List<LotMaster> findAllByInvHeaderAndStatus(@Param("companyId") Long companyId, 
                                               @Param("invHeaderId") Long invHeaderId, 
                                               @Param("status") String status);

    /**
     * Đếm số lượng lot theo invHeader
     */
    @Query("select count(lot) from LotMaster lot " +
           "inner join InvTransaction tran on tran.id = lot.invTransactionId " +
           "where lot.companyId = :companyId and tran.invHeader = :invHeaderId")
    Long countByInvHeader(@Param("companyId") Long companyId, @Param("invHeaderId") Long invHeaderId);

}
