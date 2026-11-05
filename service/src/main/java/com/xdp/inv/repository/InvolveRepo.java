package com.xdp.inv.repository;

import com.xdp.inv.model.Involve;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;

/**
 * @deprecated Query quyền danh mục chuyển sang MD. Web/Mobile InvAudit không còn đọc hoặc ghi người tham gia;
 * không xóa bảng involve hoặc các dòng entity=InvAudit khi gỡ repository danh mục này.
 */
@Deprecated(forRemoval = true)
public interface InvolveRepo extends JpaRepository<Involve, Long> {

    Set<Involve> findByEntityAndEntityId(String entity, Long entityId);

    @Deprecated(forRemoval = true)
    Stream<Involve> findByEntityIdIn(List<Long> ids);

    @Deprecated(forRemoval = true)
    Optional<Set<Involve>> findByEntityIdAndRoleIn(Long entityId, Set<String> role);

    @Query("""
                SELECT i
                FROM Involve i
                WHERE i.companyId = :cid
                  AND i.entityId IN :siteIds
                  AND i.involveId = :uid
                  AND i.role IN ('admin', 'member')
            """)
    @Deprecated(forRemoval = true)
    List<Involve> findSiteRolesByUid(
            @Param("siteIds") Set<Long> siteIds,
            @Param("uid") String uid,
            @Param("cid") Long cid
    );

    @Query("""
                SELECT i.entityId
                FROM Involve i
                WHERE i.companyId = :companyId
                  AND i.entity = 'Site'
                  AND i.involveId = :uid
                  AND i.role IN ('admin', 'member')
            """)
    @Deprecated(forRemoval = true)
    Set<Long> findAllowedSiteIdsByUid(
            @Param("companyId") Long companyId,
            @Param("uid") String uid
    );

    @Query("""
                SELECT i.involveId
                FROM Involve i
                WHERE i.entity = 'Site'
                  AND i.entityId IN :siteIds
                  AND i.role = 'member'
            """)
    @Deprecated(forRemoval = true)
    Set<String> findMemberUidsBySiteIds(@Param("siteIds") Set<Long> siteIds);

    @Query("""
                SELECT s.code
                FROM Involve i
                JOIN Site s ON s.id = i.entityId
                WHERE i.companyId = :companyId
                  AND i.entity = 'Site'
                  AND i.involveId = :involveId
                  AND s.companyId = :companyId
                  AND (
                      i.role = 'admin'
                      OR (i.role = 'member' AND s.permission IN ('READ_ONLY', 'READ_GROUP'))
                  )
            """)
    @Deprecated(forRemoval = true)
    Set<String> findAllowedSiteCodes(
            @Param("companyId") Long companyId,
            @Param("involveId") String involveId
    );

}
