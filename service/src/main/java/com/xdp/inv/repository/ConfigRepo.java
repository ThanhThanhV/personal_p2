package com.xdp.inv.repository;

import com.xdp.inv.model.Config;
import com.xdp.lib.repo.BaseRepo;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface ConfigRepo extends BaseRepo<Config, Long> {

    /** Không lọc status/type: một company chỉ có một cấp tồn giá xuyên suốt vòng đời dữ liệu. */
    @Query(value = """
            SELECT EXISTS (SELECT 1 FROM {h-schema}item_site
              WHERE company_id = :companyId AND (site_id IS NULL OR site_id < 0
                OR (:company AND site_id <> 0) OR (NOT :company AND site_id = 0)))
            """, nativeQuery = true)
    boolean hasIncompatibleItemSiteScope(@Param("companyId") Long companyId, @Param("company") boolean company);

    Optional<Config> findTopByCompanyIdAndTypeAndStatusOrderByCreateDateDesc(Long cid, String type, Integer status);

    Optional<Config> findTopByCompanyIdAndStatusAndTypeOrderByCreateDateDesc(Long cid, Integer status, String type);

    List<Config> findByCompanyIdAndTypeInOrderByCreateDateDesc(Long companyId, List<String> type);

    List<Config> findAllByCompanyIdAndTypeAndStatusOrderByCreateDateDesc(
            Long cid,
            String type,
            Integer status
    );

}
