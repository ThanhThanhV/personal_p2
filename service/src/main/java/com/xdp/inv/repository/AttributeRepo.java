package com.xdp.inv.repository;

import com.xdp.inv.model.Attribute;
import com.xdp.lib.repo.BaseRepo;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.stream.Stream;

@Repository
public interface AttributeRepo extends BaseRepo<Attribute, Long> {

    Stream<Attribute> findByCompanyIdAndCategoryId(Long cid, Long categoryId);

    void deleteByCompanyIdAndCategoryIdAndIdIn(Long cid, Long categoryId, List<Long> ids);

}