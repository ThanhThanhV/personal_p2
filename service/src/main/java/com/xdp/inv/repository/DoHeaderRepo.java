package com.xdp.inv.repository;

import com.xdp.inv.model.pos.DoHeader;
import com.xdp.lib.repo.BaseRepo;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.Date;
import java.util.List;
import java.util.Optional;
import java.util.Set;

public interface DoHeaderRepo extends BaseRepo<DoHeader, Long> {

    List<DoHeader> findByIdIn(Set<Long> ids);

    @Query("SELECT e FROM DoHeader e WHERE e.createDate > :createDate AND e.paymentStatus = :paymentStatus")
    List<DoHeader> getByPaymentStatus(@Param("createDate") Date createDate, @Param("paymentStatus") String paymentStatus);

    @Query("SELECT e FROM DoHeader e WHERE e.companyId = :companyId AND e.deliDate >= :startDate AND e.deliDate <= :endDate")
    List<DoHeader> findByCompanyIdAndDeliDateRange(@Param("companyId") Long companyId,
                                                   @Param("startDate") Date startDate,
                                                   @Param("endDate") Date endDate);

    Optional<DoHeader> findByCompanyIdAndId(Long cid, Long id);

    Optional<DoHeader> findByCompanyIdAndStatusAndProcessInstanceId(Long cid, Integer status, Long processInstanceId);

    List<DoHeader> findByCompanyIdAndStatus(long cid, Integer status);

    Optional<DoHeader> findByCompanyIdAndDoCode(Long cid, String soCode);

    Optional<DoHeader> findByCompanyIdAndBillId(Long companyId, String billId);


    List<DoHeader> findByCompanyIdAndDoCodeIn(Long cid, List<String> soCode);


    @Query("select s from DoHeader s where s.companyId = :companyId and s.status = 1" +
            " and (:#{#search == null || #search.isEmpty()} = true or lower(concat(coalesce(s.doCode,''), coalesce(s.doName,''))) like lower(concat('%', :search,'%')))" +
            " and (:#{#fromDate == null} = true or s.deliDate >= :fromDate)" +
            " and (:#{#toDate == null} = true or s.deliDate <= :toDate)" +
            " and (:#{#doIds == null || #doIds.isEmpty()} = true or s.id in :doIds)" +
            " order by s.createDate desc")
    Page<DoHeader> search(
            @Param("companyId") Long cid,
            @Param("search") String search,
            @Param("fromDate") Date fromDate,
            @Param("toDate") Date toDate,
            @Param("doIds") Collection<Long> doIds,
            Pageable pageable
    );

    @Query("select s from DoHeader s where s.companyId = :companyId and s.status = 1" +
            " and (:#{#search == null || #search.isEmpty()} = true or lower(concat(coalesce(s.doCode,''), coalesce(s.doName,''))) like lower(concat('%', :search,'%')))" +
            " and (:#{#fromDate == null} = true or s.deliDate >= :fromDate)" +
            " and (:#{#toDate == null} = true or s.deliDate <= :toDate)" +
            " and (:#{#doIds == null || #doIds.isEmpty()} = true or s.id in :doIds)" +
            " order by s.createDate desc")
    List<DoHeader> searchAll(
            @Param("companyId") Long cid,
            @Param("search") String search,
            @Param("fromDate") Date fromDate,
            @Param("toDate") Date toDate,
            @Param("doIds") Collection<Long> doIds
    );

    List<DoHeader> findAllByCompanyIdAndStatusAndDoStage(Long cid, Integer status, Integer soStage);

    List<DoHeader> findAllByCompanyIdAndStatusAndState(Long cid, Integer status, String state);

    List<DoHeader> findByCompanyIdAndIdIn(Long cid, List<Long> id);

    List<DoHeader> findAllByCompanyIdAndStatusAndDoStageAndIsReturn(Long cid, Integer status, Integer soStage, Boolean isReturn);

    List<DoHeader> findAllByCompanyIdAndStatus(Long cid, Integer status);

    @Query(value = """
            SELECT afd.document_type_id, afd.transaction_type_id, afd.sob_id
            FROM erp_md_service.auto_field af
            JOIN erp_md_service.auto_field_detail afd ON af.id = afd.auto_field_id
            WHERE af.module_id = 8 
              AND af.func_type = 21 
              AND afd.fiscal_year_id = :fiscalYearId
              AND afd.company_id = :cid
            """, nativeQuery = true)
    List<Object[]> getDocumentTypeId(@Param("cid") Long cid, @Param("fiscalYearId") Long fiscalYearId);

    @Query(value = """
            SELECT pm.ar_account_id, dp.payment_amt
            FROM erp_md_service.payment_method pm
            JOIN erp_inv_service.do_payment dp ON pm.payment_code = dp.payment_method
            WHERE dp.do_id = :doId
              AND pm.company_id = :cid
            """, nativeQuery = true)
    List<Object[]> getAccountIdByPayment(@Param("doId") Long doId, @Param("cid") Long cid);


}
