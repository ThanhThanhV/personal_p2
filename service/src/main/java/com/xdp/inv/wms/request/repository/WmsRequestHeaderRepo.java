package com.xdp.inv.wms.request.repository;

import com.xdp.lib.repo.BaseRepo;
import com.xdp.inv.wms.request.model.WmsRequestHeader;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

@Repository
public interface WmsRequestHeaderRepo extends BaseRepo<WmsRequestHeader, Long> {

    Optional<WmsRequestHeader> findByCompanyIdAndId(Long cid, Long id);

    Optional<WmsRequestHeader> findFirstByCompanyIdAndId(Long cid, Long id);

    Optional<WmsRequestHeader> findByCompanyIdAndCode(Long cid, String code);

    List<WmsRequestHeader> findAllByCompanyIdAndIdIn(Long cid, Collection<Long> ids);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT r FROM WmsRequestHeader r WHERE r.companyId = :cid AND r.id IN :ids ORDER BY r.id")
    List<WmsRequestHeader> findAllByCompanyIdAndIdInForUpdate(
            @Param("cid") Long cid, @Param("ids") Collection<Long> ids);

    @Query("""
            SELECT r
            FROM WmsRequestHeader r
            WHERE r.companyId = :companyId
              AND (:keyword = '#' OR LOWER(r.code) LIKE LOWER(CONCAT('%', :keyword, '%')) OR LOWER(r.supplier) LIKE LOWER(CONCAT('%', :keyword, '%')) OR LOWER(r.description) LIKE LOWER(CONCAT('%', :keyword, '%')))
              AND (:type = '#' OR LOWER(r.type) = LOWER(:type))
              AND (:mode = '#' OR LOWER(r.mode) = LOWER(:mode))
              AND (:status = -1 OR r.status = :status)
            """)
    Page<WmsRequestHeader> search(
            @Param("companyId") Long companyId,
            @Param("keyword") String keyword,
            @Param("type") String type,
            @Param("mode") String mode,
            @Param("status") Integer status,
            Pageable pageable
    );

    @Query("""
            SELECT r
            FROM WmsRequestHeader r
            WHERE r.companyId = :companyId
              AND (:keyword = '#' OR :keyword IS NULL OR :keyword = '' OR LOWER(r.code) LIKE LOWER(CONCAT('%', :keyword, '%')) OR LOWER(r.supplier) LIKE LOWER(CONCAT('%', :keyword, '%')) OR LOWER(r.description) LIKE LOWER(CONCAT('%', :keyword, '%')))
              AND (:type = '#' OR :type IS NULL OR :type = '' OR LOWER(r.type) = LOWER(:type))
              AND (:status = -1 OR :status IS NULL OR r.status = :status)
              AND (r.state IS NULL OR r.state <> :excludedState)
            """)
    Page<WmsRequestHeader> searchReferences(
            @Param("companyId") Long companyId,
            @Param("keyword") String keyword,
            @Param("type") String type,
            @Param("status") Integer status,
            @Param("excludedState") String excludedState,
            Pageable pageable
    );

    @Query("""
            SELECT r
            FROM WmsRequestHeader r
            WHERE r.companyId = :companyId
              AND LOWER(r.type) = LOWER(:type)
              AND r.status = :status
              AND (r.state IS NULL OR r.state = :availableState)
              AND (:mode = '#' OR LOWER(r.mode) = LOWER(:mode))
              AND (
                  :keyword = '#'
                  OR LOWER(r.code) LIKE LOWER(CONCAT('%', :keyword, '%'))
                  OR LOWER(r.supplier) LIKE LOWER(CONCAT('%', :keyword, '%'))
                  OR LOWER(r.description) LIKE LOWER(CONCAT('%', :keyword, '%'))
              )
              AND EXISTS (
                  SELECT l.id
                  FROM WmsRequestLine l
                  WHERE l.companyId = :companyId
                    AND l.headerId = r.id
                    AND COALESCE(l.reqQuantity, 0) > COALESCE(l.executedQuantity, 0)
              )
            """)
    Page<WmsRequestHeader> searchAvailableInbound(
            @Param("companyId") Long companyId,
            @Param("keyword") String keyword,
            @Param("type") String type,
            @Param("mode") String mode,
            @Param("status") Integer status,
            @Param("availableState") String availableState,
            Pageable pageable
    );

}
