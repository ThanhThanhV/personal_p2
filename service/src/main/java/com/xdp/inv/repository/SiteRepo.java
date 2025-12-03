package com.xdp.inv.repository;

import com.xdp.inv.model.Site;
import com.xdp.lib.repo.BaseRepo;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public interface SiteRepo extends BaseRepo<Site, Long> {

    Optional<Site> findByCompanyIdAndCode(Long cid, String code);

    Optional<Site> findByCompanyIdAndId(Long cid, Long id);

    @Query("""
            SELECT s FROM Site s
                WHERE s.companyId = :companyId
                  AND (
                        LOWER(CONCAT(
                            COALESCE(s.code, ''),
                            COALESCE(s.name, ''),
                            COALESCE(s.address, '')
                        )) LIKE CONCAT('%', LOWER(:keyword), '%')
                        OR :keyword = '#'
                      )
                  AND (-1 = :status OR s.status = :status)
                ORDER BY s.status DESC, s.createDate DESC
            """
    )
    Page<Site> search(
            @Param("companyId") Long companyId,
            @Param("keyword") String keyword,
            @Param("status") Integer status,
            Pageable pageable
    );

}