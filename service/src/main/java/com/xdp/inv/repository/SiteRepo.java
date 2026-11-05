package com.xdp.inv.repository;

import com.xdp.inv.dto.BaseResponse;
import com.xdp.inv.model.Site;
import com.xdp.lib.repo.BaseRepo;
import com.xdp.md.sdk.dto.SiteDTO;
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
// Danh mục do MD sở hữu; giữ query legacy cho đến khi hoàn tất chuyển luồng và báo cáo.
@Deprecated(forRemoval = true)
public interface SiteRepo extends BaseRepo<Site, Long> {

    Optional<Site> findByCompanyIdAndCode(Long cid, String code);

    Stream<Site> findByCompanyIdAndCodeIn(Long cid, Set<String> codes);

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
            SELECT  s.id        AS id,
                    s.companyId AS companyId,
                    s.code      AS code,
                    s.name      AS name,
                    s.status    AS status,
                    s.config    AS config
            FROM Site s
            WHERE s.companyId = :cid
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
                    (:isPermission = FALSE
                    OR EXISTS (
                        SELECT 1
                        FROM Involve i
                        WHERE i.companyId = :cid
                            AND i.entity = 'Site'
                            AND i.entityId = s.id
                            AND i.involveId = :uid
                            AND (
                                i.role = 'admin'
                                OR (
                                    i.role = 'member'
                                    AND (
                                        (s.permission = 'READ_ONLY' AND i.involveId = :uid)
                                        OR (s.permission = 'READ_GROUP')
                                    )
                                )
                            )
                        )
                    )
                )
            ORDER BY s.name DESC
            """
    )
    Page<BaseResponse> search(
            @Param("cid") Long cid,
            @Param("uid") String uid,
            @Param("keyword") String keyword,
            @Param("status") Integer status,
            @Param("isPermission") boolean isPermission,
            Pageable pageable
    );

    @Query("""
            SELECT NEW com.xdp.md.sdk.dto.SiteDTO(
                s.id, s.code, s.name, s.address, s.config, s.description, s.permission,
                s.lotRequired, s.isLocation,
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
            SELECT NEW com.xdp.md.sdk.dto.SiteDTO(
                s.id, s.code, s.name, s.address, s.config, s.description, s.permission,
                s.lotRequired, s.isLocation,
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

    @Query(value = """
            SELECT DISTINCT NEW com.xdp.md.sdk.dto.SiteDTO(
                s.id, s.code, s.name, s.address, s.config, s.description, s.permission,
                s.lotRequired, s.isLocation,
                s.companyId, s.createDate, s.createBy, s.modifiedDate,
                s.updateBy, s.version, s.status
            )
            FROM Site s
            WHERE s.companyId = :companyId
              AND (-1 = :status OR s.status = :status)
              AND (
                  ('#' IN :codes AND -1L IN :ids)
                  OR (s.code IN :codes)
                  OR (s.id IN :ids)
              )
            ORDER BY s.createDate DESC
            """)
    List<SiteDTO> searchByCodesOrIds(
            @Param("companyId") Long companyId,
            @Param("codes") Set<String> codes,
            @Param("ids") Set<Long> ids,
            @Param("status") Integer status
    );

    List<Site> findAllByIdInAndCompanyId(Set<Long> ids, Long companyId);

    List<Site> findAllByCompanyIdAndIdIn(Long companyId, Set<Long> ids);

    Stream<Site> streamAllByCompanyIdAndIdIn(Long companyId, Set<Long> ids);

    List<Site> findByCompanyId(Long companyId);
}
