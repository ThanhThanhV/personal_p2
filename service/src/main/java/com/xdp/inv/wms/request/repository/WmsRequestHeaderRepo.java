package com.xdp.inv.wms.request.repository;

import com.xdp.lib.repo.BaseRepo;
import com.xdp.inv.wms.request.model.WmsRequestHeader;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public interface WmsRequestHeaderRepo extends BaseRepo<WmsRequestHeader, Long> {

    Optional<WmsRequestHeader> findByCompanyIdAndId(Long cid, Long id);

    Optional<WmsRequestHeader> findFirstByCompanyIdAndId(Long cid, Long id);

    Optional<WmsRequestHeader> findByCompanyIdAndCode(Long cid, String code);

    @Query("""
            SELECT r
            FROM WmsRequestHeader r
            WHERE r.companyId = :companyId
              AND (:keyword IS NULL OR LOWER(r.code) LIKE LOWER(CONCAT('%', :keyword, '%')))
              AND (:type IS NULL OR LOWER(r.type) = LOWER(:type))
              AND (:status IS NULL OR r.status = :status)
            """)
    Page<WmsRequestHeader> search(
            @Param("companyId") Long companyId,
            @Param("keyword") String keyword,
            @Param("type") String type,
            @Param("status") Integer status,
            Pageable pageable
    );

}
