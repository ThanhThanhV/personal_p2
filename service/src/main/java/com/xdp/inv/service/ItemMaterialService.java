package com.xdp.inv.service;

import com.xdp.inv.dto.request.ItemMaterialRequest;
import com.xdp.inv.dto.response.ItemMaterialGroupResponse;
import com.xdp.inv.dto.response.ItemMaterialLineResponse;
import com.xdp.inv.model.Item;
import com.xdp.inv.model.ItemMaterial;
import com.xdp.inv.repository.ItemMaterialRepo;
import com.xdp.inv.repository.ItemRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.exceptions.EntityNotFoundException;
import com.xdp.lib.utils.Constants;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

@Service
@RequiredArgsConstructor
@Slf4j
public class ItemMaterialService {

    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);

    private final ItemMaterialRepo repository;
    private final ItemRepo itemRepo;

    @Transactional(readOnly = true)
    public Page<ItemMaterialGroupResponse> search(RequestContext context, Pageable pageable) {
        Long cid = context.getCompanyId();
        Page<Long> itemIdPage = repository.searchItemIds(cid, Constants.ENTITY_ACTIVE, pageable);

        if (itemIdPage.isEmpty()) {
            return Page.empty(pageable);
        }

        List<Long> itemIds = itemIdPage.getContent();
        List<ItemMaterial> lines = repository.findByCompanyIdAndStatusAndItemIdIn(cid, Constants.ENTITY_ACTIVE, itemIds);

        Set<Long> relatedItemIds = new HashSet<>(itemIds);
        lines.forEach(line -> relatedItemIds.add(line.getMaterialItemId()));
        Map<Long, Item> itemsById = fetchItems(cid, relatedItemIds);

        Map<Long, List<ItemMaterial>> linesByItemId = lines.stream()
                .collect(Collectors.groupingBy(ItemMaterial::getItemId));

        return itemIdPage.map(itemId -> {
            Item parent = itemsById.get(itemId);
            return ItemMaterialGroupResponse.builder()
                    .itemId(itemId)
                    .itemCode(parent == null ? null : parent.getCode())
                    .itemName(parent == null ? null : parent.getName())
                    .itemUnit(parent == null ? null : parent.getUnit())
                    .materials(linesByItemId.getOrDefault(itemId, List.of()).stream()
                            .map(line -> toLineResponse(line, itemsById.get(line.getMaterialItemId())))
                            .collect(Collectors.toList()))
                    .build();
        });
    }

    /**
     * Danh sách nguyên vật liệu hiện tại của 1 hàng hóa - trả về 1 object gồm thông tin hàng hóa
     * và mảng materials (1 hàng hóa có nhiều nguyên vật liệu).
     */
    @Transactional(readOnly = true)
    public ItemMaterialGroupResponse byItem(RequestContext context, Long itemId) {
        Long cid = context.getCompanyId();
        Item parent = itemRepo.findByCompanyIdAndId(cid, itemId)
                .orElseThrow(() -> new EntityNotFoundException(Item.class, itemId));

        List<ItemMaterial> lines = repository.findByCompanyIdAndItemIdAndStatus(cid, itemId, Constants.ENTITY_ACTIVE);
        Set<Long> materialIds = lines.stream().map(ItemMaterial::getMaterialItemId).collect(Collectors.toSet());
        Map<Long, Item> itemsById = fetchItems(cid, materialIds);

        return ItemMaterialGroupResponse.builder()
                .itemId(parent.getId())
                .itemCode(parent.getCode())
                .itemName(parent.getName())
                .itemUnit(parent.getUnit())
                .materials(lines.stream()
                        .map(line -> toLineResponse(line, itemsById.get(line.getMaterialItemId())))
                        .collect(Collectors.toList()))
                .build();
    }

    @Transactional
    public ItemMaterialGroupResponse saveByItem(RequestContext context, Long itemId, List<ItemMaterialRequest> requests) {
        Long cid = context.getCompanyId();

        Item parent = itemRepo.findByCompanyIdAndId(cid, itemId)
                .orElseThrow(() -> new EntityNotFoundException(Item.class, itemId));

        List<ItemMaterialRequest> safeRequests = requests == null ? List.of() : requests;
        Map<Long, ItemMaterialRequest> requestedByMaterialId = new LinkedHashMap<>();
        for (ItemMaterialRequest req : safeRequests) {
            validateLine(itemId, req);
            requestedByMaterialId.put(req.getMaterialItemId(), req);
        }

        Set<Long> requestedMaterialIds = requestedByMaterialId.keySet();
        Map<Long, Item> materialItemsById = fetchItems(cid, requestedMaterialIds);
        for (Long materialId : requestedMaterialIds) {
            Item material = materialItemsById.get(materialId);
            if (material == null || !Objects.equals(material.getStatus(), Constants.ENTITY_ACTIVE)) {
                throw new BusinessException("item_material.validate.material_not_found_or_inactive");
            }
        }

        List<ItemMaterial> existing = repository.findByCompanyIdAndItemIdAndStatus(cid, itemId, Constants.ENTITY_ACTIVE);
        Map<Long, ItemMaterial> existingByMaterialId = existing.stream()
                .collect(Collectors.toMap(ItemMaterial::getMaterialItemId, Function.identity(), (a, b) -> a));

        List<ItemMaterial> toRemove = existing.stream()
                .filter(m -> !requestedMaterialIds.contains(m.getMaterialItemId()))
                .collect(Collectors.toList());
        toRemove.forEach(m -> {
            m.setStatus(Constants.ENTITY_INACTIVE);
            m.setUpdateBy(context.getRequester());
            m.setModifiedDate(context.getRequestTime());
        });

        List<ItemMaterial> toUpdate = new ArrayList<>();
        List<ItemMaterial> toInsert = new ArrayList<>();
        for (Map.Entry<Long, ItemMaterialRequest> entry : requestedByMaterialId.entrySet()) {
            Long materialId = entry.getKey();
            ItemMaterialRequest req = entry.getValue();
            ItemMaterial current = existingByMaterialId.get(materialId);
            if (current == null) {
                toInsert.add(ItemMaterial.builder()
                        .companyId(cid)
                        .itemId(itemId)
                        .materialItemId(materialId)
                        .quantity(req.getQuantity())
                        .ratio(req.getRatio())
                        .createBy(context.getRequester())
                        .updateBy(context.getRequester())
                        .createDate(context.getRequestTime())
                        .modifiedDate(context.getRequestTime())
                        .status(Constants.ENTITY_ACTIVE)
                        .build());
            } else {
                if (isChanged(current.getQuantity(), req.getQuantity())
                        || isChanged(current.getRatio(), req.getRatio())) {
                    current.setQuantity(req.getQuantity());
                    current.setRatio(req.getRatio());
                    current.setUpdateBy(context.getRequester());
                    current.setModifiedDate(context.getRequestTime());
                }
                toUpdate.add(current);
            }
        }

        if (!toRemove.isEmpty()) {
            repository.saveAll(toRemove);
        }
        List<ItemMaterial> savedUpdate = toUpdate.isEmpty() ? List.of() : repository.saveAll(toUpdate);
        List<ItemMaterial> savedInsert = toInsert.isEmpty() ? List.of() : repository.saveAll(toInsert);

        log.info("Saved item-material for itemId={}: +{} inserted, ~{} updated, -{} removed, by user {}",
                itemId, savedInsert.size(), savedUpdate.size(), toRemove.size(), context.getRequester());

        Map<Long, ItemMaterial> savedByMaterialId = new HashMap<>();
        savedUpdate.forEach(m -> savedByMaterialId.put(m.getMaterialItemId(), m));
        savedInsert.forEach(m -> savedByMaterialId.put(m.getMaterialItemId(), m));

        List<ItemMaterialLineResponse> materials = requestedByMaterialId.keySet().stream()
                .map(materialId -> toLineResponse(savedByMaterialId.get(materialId), materialItemsById.get(materialId)))
                .collect(Collectors.toList());

        return ItemMaterialGroupResponse.builder()
                .itemId(parent.getId())
                .itemCode(parent.getCode())
                .itemName(parent.getName())
                .itemUnit(parent.getUnit())
                .materials(materials)
                .build();
    }


    private void validateLine(Long itemId, ItemMaterialRequest req) {
        if (req.getMaterialItemId() == null) {
            throw new BusinessException("item_material.validate.material_item_id_required");
        }
        if (req.getMaterialItemId().equals(itemId)) {
            throw new BusinessException("item_material.validate.self_reference");
        }
        if (req.getQuantity() == null || req.getQuantity().compareTo(BigDecimal.ZERO) <= 0) {
            throw new BusinessException("item_material.validate.quantity_positive");
        }
        if (req.getRatio() != null
                && (req.getRatio().compareTo(BigDecimal.ZERO) < 0 || req.getRatio().compareTo(HUNDRED) > 0)) {
            throw new BusinessException("item_material.validate.ratio_range");
        }
    }

    /**
     * So sánh BigDecimal theo giá trị số học (compareTo), không theo scale (equals) -
     * tránh update thừa khi DB trả về quantity/ratio với scale khác request (VD 10 vs 10.000000000000).
     */
    private static boolean isChanged(BigDecimal oldValue, BigDecimal newValue) {
        if (oldValue == null || newValue == null) {
            return oldValue != newValue;
        }
        return oldValue.compareTo(newValue) != 0;
    }

    private Map<Long, Item> fetchItems(Long cid, Set<Long> ids) {
        if (ids == null || ids.isEmpty()) {
            return Collections.emptyMap();
        }
        try (Stream<Item> stream = itemRepo.findByCompanyIdAndIds(cid, ids)) {
            return stream.collect(Collectors.toMap(Item::getId, Function.identity(), (a, b) -> a));
        }
    }

    private ItemMaterialLineResponse toLineResponse(ItemMaterial line, Item material) {
        return ItemMaterialLineResponse.builder()
                .id(line.getId())
                .itemId(line.getItemId())
                .materialItemId(line.getMaterialItemId())
                .materialItemCode(material == null ? null : material.getCode())
                .materialItemName(material == null ? null : material.getName())
                .materialItemUnit(material == null ? null : material.getUnit())
                .quantity(line.getQuantity())
                .ratio(line.getRatio())
                .companyId(line.getCompanyId())
                .createDate(line.getCreateDate())
                .createBy(line.getCreateBy())
                .modifiedDate(line.getModifiedDate())
                .updateBy(line.getUpdateBy())
                .version(line.getVersion())
                .status(line.getStatus())
                .build();
    }

}
