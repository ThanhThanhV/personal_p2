package com.xdp.inv.repository;

import com.xdp.inv.model.pos.DoHeaderLog;
import com.xdp.lib.repo.BaseRepo;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Date;
import java.util.List;
import java.util.Optional;

public interface DoHeaderLogRepo extends BaseRepo<DoHeaderLog, Long> {

    Optional<DoHeaderLog> findByRequestId(String requestId);

    List<DoHeaderLog> findByCompanyIdAndProcessingStatus(
            Long companyId,
            String status
    );

    @Query("SELECT l FROM DoHeaderLog l WHERE l.companyId = :companyId " +
            "AND l.createDate BETWEEN :fromDate AND :toDate ORDER BY l.createDate DESC")
    List<DoHeaderLog> findByCompanyIdAndDateRange(
            @Param("companyId") Long companyId,
            @Param("fromDate") Date fromDate,
            @Param("toDate") Date toDate
    );

    @Query("select d from DoHeaderLog d left join DoHeader dh on d.doHeaderId = dh.id where " +
            "d.companyId = :cid and " +
            "(:#{#processingStatus == null} = true OR d.processingStatus = :processingStatus) and " +
            "(:#{#state == null} = true OR dh.state = :state) and " +
            "(:#{#search == null} = true OR d.billId like concat('%', :search, '%')) " +
            "order by d.createDate desc")
    Page<DoHeaderLog> filter(@Param("processingStatus") String processingStatus,
                             @Param("state") String state,
                             @Param("search") String search,
                             @Param("cid") Long cid,
                             Pageable pageable);
}
