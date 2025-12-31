package com.xdp.inv.repository;

import com.xdp.inv.dto.BaseResponse;
import com.xdp.inv.model.Site;
import com.xdp.lib.repo.BaseRepo;
import com.xdp.scm_inv.sdk.dto.SiteDTO;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;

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


    @Query("""
            SELECT s.id as id, s.companyId as companyId , s.code as code, s.name as name,s.status as status FROM Site s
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
                  AND (
                        EXISTS (
                            SELECT 1 FROM Involve i 
                            WHERE i.companyId = :companyId
                              AND i.entity = 'Site'
                              AND i.entityId = s.id
                              AND i.involveId = :uid
                        )
                      )
                ORDER BY s.name DESC 
            """
    )
    Page<BaseResponse> search(
            @Param("companyId") Long companyId,
            @Param("uid") String uid,
            @Param("keyword") String keyword,
            @Param("status") Integer status,
            Pageable pageable
    );

    @Query("""
            SELECT NEW com.xdp.scm_inv.sdk.dto.SiteDTO(
                s.id, s.code, s.name, s.address, s.config, s.description,
                s.companyId, s.createDate, s.createBy, s.modifiedDate,
                s.updateBy, s.version, s.status
            )
            FROM Site s
            WHERE s.companyId = :cid
              AND s.id IN (:ids)
            ORDER BY s.status DESC, s.createDate DESC
            """
    )
    Stream<SiteDTO> getByIds(@Param("cid") Long cid, @Param("ids") Set<Long> ids);

    @Query("""
            SELECT NEW com.xdp.scm_inv.sdk.dto.SiteDTO(
                s.id, s.code, s.name, s.address, s.config, s.description,
                s.companyId, s.createDate, s.createBy, s.modifiedDate,
                s.updateBy, s.version, s.status
            )
            FROM Site s
            WHERE s.companyId = :cid
              AND s.code IN (:codes)
            ORDER BY s.status DESC, s.createDate DESC
            """
    )
    Stream<SiteDTO> getByCodes(@Param("cid") Long cid, @Param("codes") Set<String> codes);

}