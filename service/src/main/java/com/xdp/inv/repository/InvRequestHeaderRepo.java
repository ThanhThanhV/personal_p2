package com.xdp.inv.repository;

import com.xdp.inv.model.InvRequestHeader;
import com.xdp.lib.repo.BaseRepo;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public interface InvRequestHeaderRepo extends BaseRepo<InvRequestHeader, Long> {
    Optional<InvRequestHeader> findByCompanyIdAndId(Long cid, Long id);
    Optional<InvRequestHeader> findByCompanyIdAndCode(Long cid, String code);

    @Query("""
            SELECT r
            FROM InvRequestHeader r
            WHERE r.companyId = :companyId
              AND (:type IS NULL OR r.type = :type)
              AND (:status IS NULL OR r.status = :status)
              AND (
                    LOWER(r.code) LIKE CONCAT('%', LOWER(:keyword), '%')
                    OR LOWER(r.refCode) LIKE CONCAT('%', LOWER(:keyword), '%')
                    OR :keyword = '#'
              )
            ORDER BY r.createDate DESC
            """)
    Page<InvRequestHeader> search(
            @Param("companyId") Long companyId,
            @Param("keyword") String keyword,
            @Param("type") String type,
            @Param("status") Integer status,
            Pageable pageable
    );
}

