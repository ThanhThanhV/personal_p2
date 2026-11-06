package com.xdp.inv.repository;

import com.xdp.inv.model.WmsTransactionRefConfig;
import com.xdp.lib.repo.BaseRepo;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface WmsTransactionRefConfigRepo extends BaseRepo<WmsTransactionRefConfig, Long> {

    List<WmsTransactionRefConfig> findAllByCompanyIdAndWmsConfigIdAndCategoryTypeAndStatus(
            Long companyId,
            Long wmsConfigId,
            String categoryType,
            Integer status
    );

    List<WmsTransactionRefConfig> findAllByCompanyIdAndWmsConfigIdAndCategoryType(
            Long companyId,
            Long wmsConfigId,
            String categoryType
    );

    Optional<WmsTransactionRefConfig> findByCompanyIdAndWmsConfigIdAndCategoryTypeAndTransCodeAndStatus(
            Long companyId,
            Long wmsConfigId,
            String categoryType,
            String transCode,
            Integer status
    );

    Optional<WmsTransactionRefConfig> findFirstByCompanyIdAndCategoryTypeAndTransCodeAndStatusOrderByIdDesc(
            Long companyId,
            String categoryType,
            String transCode,
            Integer status
    );

    void deleteAllByCompanyIdAndWmsConfigIdAndCategoryType(
            Long companyId,
            Long wmsConfigId,
            String categoryType
    );
}

