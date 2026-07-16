package com.xdp.inv.repository;

import com.xdp.inv.model.pos.DoDetails;
import com.xdp.lib.repo.BaseRepo;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface DoDetailsRepo extends BaseRepo<DoDetails, Long> {

    List<DoDetails> findByCompanyIdAndDoIdInAndItemId(Long companyId, Collection<Long> doIds, Long itemId);

    List<DoDetails> findByCompanyIdAndDoId(Long companyId, Long doId);
    List<DoDetails> findByCompanyIdAndDoIdIn(Long companyId, Collection<Long> doIds);

    @org.springframework.data.jpa.repository.Query("select distinct d.doId from DoDetails d where d.companyId = :cid and d.itemCode in :itemCodes")
    List<Long> findDoIdsByCompanyIdAndItemCodeIn(@org.springframework.data.repository.query.Param("cid") Long cid, @org.springframework.data.repository.query.Param("itemCodes") Collection<String> itemCodes);

    @org.springframework.data.jpa.repository.Query(
            "select distinct d.doId from DoDetails d where d.companyId = :cid" +
            " and (:#{#itemCodes == null || #itemCodes.isEmpty()} = true or d.itemCode in :itemCodes)" +
            " and (:#{#invOrgIds == null || #invOrgIds.isEmpty()} = true or d.invOrganizationId in :invOrgIds)")
    List<Long> findDoIdsByDetailFilters(
            @org.springframework.data.repository.query.Param("cid") Long cid,
            @org.springframework.data.repository.query.Param("itemCodes") Collection<String> itemCodes,
            @org.springframework.data.repository.query.Param("invOrgIds") Collection<Long> invOrgIds
    );

    Optional<DoDetails> findByCompanyIdAndId(Long cid, Long id);
    List<DoDetails> findByCompanyIdAndStatusAndDoIdOrderByCreateDateAsc(Long cid, Integer status, Long doId);
    List<DoDetails> findByCompanyIdAndStatusAndDoIdIn(Long cid, Integer status, List<Long> doIds);
    List<DoDetails> findByCompanyIdAndStatus(Long cid, Integer status);

}
