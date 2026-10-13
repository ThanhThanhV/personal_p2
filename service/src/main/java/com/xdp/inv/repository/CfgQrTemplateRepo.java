package com.xdp.inv.repository;

import com.xdp.inv.model.CfgQrTemplate;
import com.xdp.lib.repo.BaseRepo;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface CfgQrTemplateRepo extends BaseRepo<CfgQrTemplate, Long> {

    Optional<CfgQrTemplate> findFirstByCompanyIdAndBusinessTypeAndIsDefaultTrueAndStatus(
            Long companyId, String businessType, Integer status);

    Optional<CfgQrTemplate> findFirstByCompanyIdAndBusinessTypeAndStatusOrderByModifiedDateDesc(
            Long companyId, String businessType, Integer status);

    List<CfgQrTemplate> findAllByCompanyIdAndStatusOrderByCreateDateDesc(Long companyId, Integer status);

    List<CfgQrTemplate> findAllByCompanyIdOrderByCreateDateDesc(Long companyId);

    @Query("SELECT t FROM CfgQrTemplate t WHERE t.companyId = :companyId " +
            "AND (:status IS NULL OR t.status = :status) " +
            "AND (:businessType IS NULL OR t.businessType = :businessType) " +
            "AND (:keyword IS NULL OR LOWER(t.templateCode) LIKE LOWER(CONCAT('%', :keyword, '%')) OR LOWER(t.templateName) LIKE LOWER(CONCAT('%', :keyword, '%'))) " +
            "ORDER BY t.isDefault DESC, t.modifiedDate DESC")
    Page<CfgQrTemplate> searchTemplates(
            @Param("companyId") Long companyId,
            @Param("status") Integer status,
            @Param("businessType") String businessType,
            @Param("keyword") String keyword,
            Pageable pageable);

    @Modifying
    @Query("UPDATE CfgQrTemplate t SET t.isDefault = false WHERE t.companyId = :companyId AND t.businessType = :businessType AND (:excludeId IS NULL OR t.id <> :excludeId)")
    void unsetOtherDefaults(
            @Param("companyId") Long companyId,
            @Param("businessType") String businessType,
            @Param("excludeId") Long excludeId);

    Optional<CfgQrTemplate> findByCompanyIdAndTemplateCode(Long companyId, String templateCode);

    Optional<CfgQrTemplate> findByCompanyIdAndTemplateCodeAndStatus(Long companyId, String templateCode, Integer status);
}
