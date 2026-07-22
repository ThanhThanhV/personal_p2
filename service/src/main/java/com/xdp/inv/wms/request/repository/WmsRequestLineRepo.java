package com.xdp.inv.wms.request.repository;

import com.xdp.inv.wms.request.model.WmsRequestLine;
import com.xdp.lib.repo.BaseRepo;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Collection;

@Repository
public interface WmsRequestLineRepo extends BaseRepo<WmsRequestLine, Long> {

    @Query("SELECT l FROM WmsRequestLine l WHERE l.companyId = :cid AND l.headerCode = :requestCode")
    List<WmsRequestLine> findByCompanyIdAndRequestCode(@Param("cid") Long cid, @Param("requestCode") String requestCode);

    @Query("SELECT l FROM WmsRequestLine l WHERE l.companyId = :cid AND l.headerCode = :headerCode")
    List<WmsRequestLine> findByCompanyIdAndHeaderCode(@Param("cid") Long cid, @Param("headerCode") String headerCode);

    List<WmsRequestLine> findByCompanyIdAndHeaderId(Long cid, Long headerId);

    List<WmsRequestLine> findAllByCompanyIdAndIdIn(Long cid, Collection<Long> ids);

    @Modifying
    @Query("DELETE FROM WmsRequestLine l WHERE l.companyId = :cid AND l.headerCode = :requestCode")
    void deleteByCompanyIdAndRequestCode(@Param("cid") Long cid, @Param("requestCode") String requestCode);

}
