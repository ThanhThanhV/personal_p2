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
import com.xdp.lib.utils.SnowflakeId;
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

    @Transactional
    public void processCreate(RequestContext context, Long itemId, Long categoryId) {
        try (Stream<ItemAttribute> itemAttributeStream = itemAttributeRepo.findByCompanyIdAndItemId(context.getCompanyId(), itemId)) {
            if (ObjectUtils.isEmpty(itemAttributeStream.toList())) {
                try (Stream<Attribute> attributeStream = attributeRepo.findByCompanyIdAndCategoryId(context.getCompanyId(), categoryId)) {
                    List<ItemAttribute> listSave = attributeStream.map(a -> ItemAttribute.create(context, itemId, a)).toList();
                    if (ObjectUtils.isNotEmpty(listSave)) {
                        itemAttributeRepo.saveAll(listSave);
                    }
                }
            }
        }
    }

    @Transactional(readOnly = true)
    public List<ItemAttributeResponse> getValues(RequestContext context) {
        try (Stream<ItemAttributeResponse> items = itemAttributeRepo.findByCompanyId(context.getCompanyId())) {
            return items.toList();
        }
    }

    @Transactional(readOnly = true)
    public List<AttributeDTO> getItemAttributes(RequestContext context, Long categoryId, Long itemId) {
        try (Stream<ItemAttribute> items =
                     itemAttributeRepo.findByCompanyIdAndItemId(
                             context.getCompanyId(), itemId)) {

            if (ObjectUtils.isEmpty(items)) {
                return attributeRepo.findByCompanyIdAndCategoryId(
                                context.getCompanyId(), categoryId)
                        .map(this::toDTO)
                        .toList();
            }

            return items.map(this::toDTO).toList();
        }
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
        dto.setId(SnowflakeId.getInstance().nextId());
        dto.setAttributeId(d.getId());
        dto.setCode(d.getCode());
        dto.setName(d.getName());
        dto.setDataType(d.getDataType());
        dto.setValues(d.getValues());
        dto.setStatus(d.getStatus());
        dto.setSuggest(true);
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
