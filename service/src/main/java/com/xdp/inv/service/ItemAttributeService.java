package com.xdp.inv.service;

import com.xdp.inv.dto.AttributeDTO;
import com.xdp.inv.dto.request.AttributeRequest;
import com.xdp.inv.dto.response.ItemAttributeResponse;
import com.xdp.inv.model.Attribute;
import com.xdp.inv.model.ItemAttribute;
import com.xdp.inv.repository.AttributeRepo;
import com.xdp.inv.repository.ItemAttributeRepo;
import com.xdp.inv.utils.AttributeValueValidator;
import com.xdp.lib.dto.RequestContext;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.ObjectUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

@Service
@RequiredArgsConstructor
@Slf4j
@FieldDefaults(level = AccessLevel.PRIVATE)
public class ItemAttributeService {

    final ItemAttributeRepo itemAttributeRepo;
    final AttributeRepo attributeRepo;

    final ItemService itemService;

    @Transactional(readOnly = true)
    public List<ItemAttributeResponse> getValuesByCode(RequestContext context, String code) {
        try (Stream<ItemAttributeResponse> items =
                     itemAttributeRepo.findByCompanyIdAndCode(
                             context.getCompanyId(), code)) {

            return items.toList();
        }
    }

    @Transactional(readOnly = true)
    public List<AttributeDTO> getItemAttributes(RequestContext context, Long categoryId, Long itemId) {
        try (Stream<ItemAttribute> items =
                     itemAttributeRepo.findByCompanyIdAndItemId(
                             context.getCompanyId(), itemId)) {

            List<AttributeDTO> result = items.map(this::toDTO).toList();

            if (!result.isEmpty()) {
                return result;
            }
        }

        return attributeRepo.findByCompanyIdAndCategoryId(
                        context.getCompanyId(), categoryId)
                .map(this::toDTO)
                .toList();
    }

    @Transactional
    public void processSave(RequestContext context, Long itemId, AttributeRequest request) {
        request.getAttributes().forEach(a -> AttributeValueValidator.validate(a.getDataType(), a.getValues(), a.getCode()));

        itemService.findById(context, itemId);

        // Map du lieu
        Map<String, ItemAttribute> existingMap = itemAttributeRepo.findByCompanyIdAndItemId(context.getCompanyId(), itemId)
                .collect(Collectors.toMap(ItemAttribute::getCode, Function.identity()));

        for (AttributeDTO dto : request.getAttributes()) {
            ItemAttribute entity = existingMap.get(dto.getCode());

            if (entity != null) {
                entity.update(context, dto);
            } else {
                existingMap.put(dto.getCode(), ItemAttribute.create(context, itemId, dto));
            }
        }

        // Luu du lieu
        List<ItemAttribute> toSave = existingMap.values().stream().toList();
        if (ObjectUtils.isNotEmpty(toSave)) {
            itemAttributeRepo.saveAll(toSave);
        }

        if (!request.getDeleteIds().isEmpty())
            itemAttributeRepo.deleteByCompanyIdAndItemIdAndIdIn(context.getCompanyId(), itemId, request.getDeleteIds());
    }

    private AttributeDTO toDTO(Attribute d) {
        AttributeDTO dto = new AttributeDTO();
        dto.setAttributeId(d.getId());
        dto.setCode(d.getCode());
        dto.setName(d.getName());
        dto.setDataType(d.getDataType());
        dto.setValues(d.getValues());
        dto.setStatus(d.getStatus());
        return dto;
    }

    private AttributeDTO toDTO(ItemAttribute e) {
        AttributeDTO dto = new AttributeDTO();
        dto.setId(e.getId());
        dto.setAttributeId(e.getAttributeId());
        dto.setCode(e.getCode());
        dto.setName(e.getName());
        dto.setDataType(e.getDataType());
        dto.setValues(e.getValues());
        dto.setStatus(e.getStatus());
        return dto;
    }

}
