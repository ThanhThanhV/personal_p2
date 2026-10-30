package com.xdp.inv.repository;

import com.xdp.inv.model.Config;
import com.xdp.lib.repo.BaseRepo;
import org.springframework.stereotype.Repository;

import java.util.Optional;
import java.util.List;

@Repository
public interface ConfigRepo extends BaseRepo<Config, Long> {

    Optional<Config> findTopByCompanyIdAndTypeAndStatusOrderByCreateDateDesc(Long cid, String type, Integer status);

    Optional<Config> findTopByCompanyIdAndStatusAndTypeOrderByCreateDateDesc(Long cid, Integer status, String type);

    List<Config> findByCompanyIdAndTypeInOrderByCreateDateDesc(Long companyId, List<String> type);

    List<Config> findAllByCompanyIdAndTypeAndStatusOrderByCreateDateDesc(
            Long cid,
            String type,
            Integer status
    );

}
