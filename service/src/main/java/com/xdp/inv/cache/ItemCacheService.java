package com.xdp.inv.cache;

import com.xdp.inv.dto.RequestContext;
import com.xdp.inv.repository.ItemRepo;
import com.xdp.scm_inv.sdk.dto.ItemDTO;
import com.xdp.scm_inv.sdk.dto.ItemExchangeDTO;
import lombok.AccessLevel;
import lombok.experimental.FieldDefaults;
import org.apache.commons.collections.CollectionUtils;
import org.apache.commons.lang3.ObjectUtils;
import org.redisson.api.RMapCache;
import org.redisson.api.RedissonClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;
import java.util.function.Function;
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

    @Transactional(readOnly = true)
    public List<ItemDTO> getListByIds(RequestContext context, Set<Long> ids) {
        String mapName = getMapName(context);
        RMapCache<String, CacheEntry<List<ItemDTO>>> cache = redissonClient.getMapCache(mapName);

        List<ItemDTO> result = new ArrayList<>();
        List<Long> missingIds = new ArrayList<>();

        // Neu khong truyen ids → lay toan bo du lieu (key ALL_ITEMS)
        if (ObjectUtils.isEmpty(ids) || (ids.contains(-1L) && ids.size() == 1)) {
            String keyAll = buildKey("ALL_ITEMS", 0);
            CacheEntry<List<ItemDTO>> entry = cache.get(keyAll);
            if (entry != null && !isOutdated(context, entry)) {
                return enrichWithItemExchange(context, entry.getData()); // Gắn ItemExchange
            }

            // Lay danh sach trong DB
            List<ItemDTO> dbData = itemRepo.getAllItemDTO(context.getCompanyId());
            cache.put(keyAll, new CacheEntry<>(dbData, new Date()));

            // Dong thoi put tung id rieng le vao cache
            dbData.stream()
                    .collect(Collectors.groupingBy(ItemDTO::getId))
                    .forEach((itemId, list) -> {
                        cache.put(buildKey("ITEM_ID", itemId),
                                new CacheEntry<>(list, new Date()));
                    });

            return enrichWithItemExchange(context, dbData); // Gắn ItemExchange
        }

        // Neu co truyen ids → check tung key ITEM_ID
        for (Long id : ids) {
            String keyId = buildKey("ITEM_ID", id);
            CacheEntry<List<ItemDTO>> entry = cache.get(keyId);
            if (entry != null && !isOutdated(context, entry)) {
                result.addAll(entry.getData());
            } else if (mightExist(context, keyId)) {
                missingIds.add(id);
            } else {
                missingIds.add(id);
            }
        }

        // Neu co ids bi thieu hoac het han → query DB cho cho ID do
        if (!missingIds.isEmpty()) {
            List<ItemDTO> dbData =
                    itemRepo.getItemDTOByIds(context.getCompanyId(), new HashSet<>(missingIds)).toList();

            // Gop lai theo id va cache lai tung phan
            Map<Long, List<ItemDTO>> grouped = dbData.stream()
                    .collect(Collectors.groupingBy(ItemDTO::getId));

            grouped.forEach((itemId, list) -> {
                cache.put(buildKey("ITEM_ID", itemId),
                        new CacheEntry<>(list, new Date()));
            });

            result.addAll(dbData);
        }

        // Map ItemDTO voi ItemExchangeDTO
        return enrichWithItemExchange(context, result);
    }

    private List<ItemDTO> enrichWithItemExchange(RequestContext context, List<ItemDTO> items) {
        if (CollectionUtils.isEmpty(items)) {
            return items;
        }

        Set<Long> itemIds = items.stream()
                .map(ItemDTO::getId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());

        if (itemIds.isEmpty()) return items;

        // Lay toan bo ItemExchangeDTO cho cac ids
        Map<Long, List<ItemExchangeDTO>> itemExchangeDTOByMap = itemExchangeCacheService
                .getListByItemIds(context, itemIds)
                .stream()
                .collect(Collectors.groupingBy(ItemExchangeDTO::getItemId));

        // Gan vao tung item
        for (ItemDTO item : items) {
            List<ItemExchangeDTO> exchanges = itemExchangeDTOByMap.get(item.getId());
            item.setItemExchangeDTOs(exchanges != null ? exchanges : Collections.emptyList());
        }

        return items;
    }

    @Transactional(readOnly = true)
    public Map<Long, ItemDTO> getMapDTOByIds(RequestContext context, Set<Long> ids) {
        List<ItemDTO> list = getListByIds(context, ids);
        return list.stream()
                .filter(Objects::nonNull)
                .collect(Collectors.toMap(ItemDTO::getId, Function.identity(), (a, b) -> a));
    }

    public void invalidateCache(RequestContext context, Long itemId) {
        String mapName = getMapName(context);
        RMapCache<String, CacheEntry<ItemDTO>> cache = redissonClient.getMapCache(mapName);

        // Xóa cache theo item
        String key = buildKey("ITEM_ID", itemId);
        cache.remove(key);

        String idKey = buildKey("ID", itemId);
        cache.remove(idKey);

        // Xóa cache tổng (all_items)
        cache.remove("ALL_ITEMS");
    }

}
