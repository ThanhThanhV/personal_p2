package com.xdp.inv.repository;

import com.xdp.inv.model.ItemAttribute;
import com.xdp.lib.repo.BaseRepo;

import java.util.List;
import java.util.stream.Stream;

public interface ItemAttributeRepo extends BaseRepo<ItemAttribute, Long> {

    Stream<ItemAttribute> findByCompanyIdAndItemId(Long cid, Long itemId);

    void deleteByCompanyIdAndItemIdAndIdIn(Long cid, Long itemId, List<Long> ids);

}
