package com.xdp.inv.cache;

import com.xdp.inv.dto.RequestContext;
import com.xdp.inv.repository.ItemRepo;
import com.xdp.scm_inv.sdk.dto.ItemDTO;
import com.xdp.scm_inv.sdk.dto.ItemExchangeDTO;
import lombok.AccessLevel;
import lombok.experimental.FieldDefaults;
import org.apache.commons.lang3.ObjectUtils;
import org.redisson.api.RedissonClient;
import org.springframework.stereotype.Service;

import java.util.*;
import java.util.stream.Collectors;

@Service
@FieldDefaults(level = AccessLevel.PRIVATE)
public class ItemCacheService extends BaseCacheServiceV2<Long, ItemDTO> {

    final ItemRepo itemRepo;
    final ItemExchangeCacheServiceV2 itemExchangeCacheService;

    public ItemCacheService(RedissonClient redissonClient, ItemRepo itemRepo, ItemExchangeCacheServiceV2 itemExchangeCacheService) {
        super(redissonClient);
        this.itemRepo = itemRepo;
        this.itemExchangeCacheService = itemExchangeCacheService;
    }

    @Override
    protected String getCacheName() {
        return "SCM-INV:ITEM_CACHE:";
    }

    @Override
    protected ItemDTO getFromDbById(RequestContext context, Long id) {
        return getFromDbByIds(context, List.of(id)).stream().findFirst().orElse(null);
    }

    @Override
    protected ItemDTO getFromDbByCode(RequestContext context, String code) {
        return getFromDbByCodes(context, List.of(code)).stream().findFirst().orElse(null);
    }

    @Override
    protected List<ItemDTO> getFromDbByIds(RequestContext context, List<Long> ids) {
        if (ObjectUtils.isEmpty(ids)) return Collections.emptyList();

        Map<Long, List<ItemExchangeDTO>> itemExchangeDTOByMap = itemExchangeCacheService
                .getListByIds(context, ids)
                .stream()
                .collect(Collectors.groupingBy(ItemExchangeDTO::getItemId));

        return itemRepo.getItemDTOByIds(context.getCompanyId(), new HashSet<>(ids))
                .peek(dto -> dto.setItemExchangeDTOs(itemExchangeDTOByMap.get(dto.getId())))
                .toList();
    }

    @Override
    protected List<ItemDTO> getFromDbByCodes(RequestContext context, List<String> codes) {
        if (ObjectUtils.isEmpty(codes)) return Collections.emptyList();

        Map<Long, List<ItemExchangeDTO>> itemExchangeDTOByMap = itemExchangeCacheService
                .getListByCodes(context, codes)
                .stream()
                .collect(Collectors.groupingBy(ItemExchangeDTO::getItemId));

        return itemRepo.getItemDTOByCodes(context.getCompanyId(), new HashSet<>(codes))
                .peek(dto -> dto.setItemExchangeDTOs(itemExchangeDTOByMap.get(dto.getId())))
                .toList();
    }

    @Override
    protected Date getMaxLastModifiedInDb(RequestContext context) {
        return itemRepo.getMaxLastModifiedDate(context.getCompanyId());
    }

    @Override
    protected Date getLastModified(ItemDTO dto) {
        return dto.getModifiedDate();
    }

    @Override
    protected Long getId(ItemDTO dto) {
        return dto.getId();
    }

    @Override
    protected String getCode(ItemDTO dto) {
        return dto.getCode();
    }

    // ======================================================
    // ========== Public API để dùng ngoài service ==========
    // ======================================================

    public List<ItemDTO> getByIds(RequestContext context, Set<Long> ids) {
        return getListByIds(context, new ArrayList<>(ids));
    }

    public List<ItemDTO> getByCodes(RequestContext context, Set<String> codes) {
        return getListByCodes(context, new ArrayList<>(codes));
    }

}
