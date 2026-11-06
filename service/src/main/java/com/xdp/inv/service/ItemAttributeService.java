package com.xdp.inv.service;

import org.springframework.transaction.support.TransactionSynchronizationManager;

import com.xdp.inv.dto.AttributeDTO;
import com.xdp.kafka.dto.EventRequest;
import com.xdp.kafka.service.EventPublish;
import com.xdp.lib.utils.StaticContextAccessor;
import com.xdp.scm_inv.sdk.dto.condition.ConditionConstants;
import com.xdp.inv.dto.request.AttributeRequest;
import com.xdp.inv.dto.request.ItemAttributeRequest;
import com.xdp.inv.dto.response.ItemAttributeResponse;
import com.xdp.inv.model.Attribute;
import com.xdp.inv.model.Item;
import com.xdp.inv.model.ItemAttribute;
import com.xdp.inv.repository.AttributeRepo;
import com.xdp.inv.repository.ItemAttributeRepo;
import com.xdp.inv.repository.ItemRepo;
import com.xdp.inv.utils.AttributeValueValidator;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.EntityNotFoundException;
import com.xdp.lib.utils.SnowflakeId;
import com.xdp.md.sdk.dto.CategoryDetailsDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.ObjectUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

@Service
@RequiredArgsConstructor
@Slf4j
@FieldDefaults(level = AccessLevel.PRIVATE)
@Deprecated(forRemoval = true)
public class ItemAttributeService {

    final ItemAttributeRepo itemAttributeRepo;
    final AttributeRepo attributeRepo;
    final ItemRepo itemRepo;

    final CategoryService categoryService;

    @Transactional
    public void processCreate(
            RequestContext context,
            Long itemId,
            Long categoryId,
            List<ItemAttributeRequest> attributeRequests
    ) {
        Long companyId = context.getCompanyId();

        // Xu ly them khi co Request
        if (ObjectUtils.isNotEmpty(attributeRequests)) {
            Set<String> attributeCodes = attributeRequests.stream()
                    .map(ItemAttributeRequest::getCode)
                    .filter(Objects::nonNull)
                    .collect(Collectors.toSet());

            Map<String, CategoryDetailsDTO> attributeCategoryMap =
                    categoryService.loadMdCategoriesByTypeAndCodes(
                            context,
                            ApplicationConstants.CategoryType.attribute.name(),
                            attributeCodes
                    );

            List<ItemAttribute> toSave = new ArrayList<>();

            for (ItemAttributeRequest req : attributeRequests) {
                CategoryDetailsDTO category = attributeCategoryMap.get(req.getCode());

                // Khong tim thay danh muc thi bo qua
                if (category == null) continue;

                String dataTypeStr = getDataType(category);
                ConditionConstants.DataType dataType = ConditionConstants.DataType.valueOf(dataTypeStr);

                List<Object> values = castValues(req.getValues(), dataType);

                ItemAttribute itemAttr = ItemAttribute.create(
                        context, itemId, req.getCode(), category.getName(), dataType, values
                );
                toSave.add(itemAttr);
            }

            if (ObjectUtils.isNotEmpty(toSave)) {
                itemAttributeRepo.saveAll(toSave);
                ItemService.queueCatalogSync(context, toSave.stream().map(ItemAttribute::getItemId).collect(Collectors.toSet()));
            }

            return;
        }

        // Neu khong co request thi xu ly lay tu dong
        List<ItemAttribute> existing;
        try (Stream<ItemAttribute> stream = itemAttributeRepo.findByCompanyIdAndItemId(companyId, itemId)) {
            existing = stream.toList();
        }

        if (ObjectUtils.isEmpty(existing)) {
            List<Attribute> attributes;
            try (Stream<Attribute> stream = attributeRepo.findByCompanyIdAndCategoryId(companyId, categoryId)) {
                attributes = stream.toList();
            }

            if (ObjectUtils.isNotEmpty(attributes)) {
                List<ItemAttribute> listSave = attributes.stream()
                        .map(a -> ItemAttribute.create(context, itemId, a))
                        .toList();

                itemAttributeRepo.saveAll(listSave);

                ItemService.queueCatalogSync(context, listSave.stream().map(ItemAttribute::getItemId).collect(Collectors.toSet()));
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
        List<ItemAttribute> itemAttributes;
        try (Stream<ItemAttribute> stream = itemAttributeRepo.findByCompanyIdAndItemId(context.getCompanyId(), itemId)) {
            itemAttributes = stream.toList();
        }

        if (ObjectUtils.isEmpty(itemAttributes)) {
            try (Stream<Attribute> stream = attributeRepo.findByCompanyIdAndCategoryId(context.getCompanyId(), categoryId)) {
                return stream.map(this::toDTO).toList();
            }
        }

        return itemAttributes.stream()
                .map(this::toDTO)
                .toList();
    }

    @Transactional
    public void processSave(RequestContext context, Long itemId, AttributeRequest request) {
        request.getAttributes().forEach(a -> AttributeValueValidator.validate(a.getDataType(), a.getValues(), a.getCode()));

        itemRepo.findByCompanyIdAndId(context.getCompanyId(), itemId)
                .orElseThrow(() -> new EntityNotFoundException(Item.class, itemId));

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
            ItemService.queueCatalogSync(context, toSave.stream().map(ItemAttribute::getItemId).collect(Collectors.toSet()));
        }

        if (!request.getDeleteIds().isEmpty())
            itemAttributeRepo.deleteByCompanyIdAndItemIdAndIdIn(context.getCompanyId(), itemId, request.getDeleteIds());

        sendItemAttributeEvent(context, itemId);
    }

    /**
     * Thay toàn bộ thuộc tính của item bằng dữ liệu từ md-service.
     * KHÔNG publish ngược lại md-service — sẽ tạo vòng lặp.
     */
    @Transactional
    public void replaceAllFromMd(RequestContext context, Long itemId, String itemCode, List<AttributeDTO> attributes) {
        Long cid = context.getCompanyId();
        Long resolvedId = resolveItemId(cid, itemId, itemCode);
        if (resolvedId == null) {
            log.warn("Bỏ qua sync thuộc tính từ MD: không tìm thấy item id={} code={}", itemId, itemCode);
            return;
        }

        Map<String, ItemAttribute> existing;
        try (Stream<ItemAttribute> stream = itemAttributeRepo.findByCompanyIdAndItemId(cid, resolvedId)) {
            existing = stream.collect(Collectors.toMap(ItemAttribute::getCode, Function.identity()));
        }

        List<ItemAttribute> toSave = new ArrayList<>();
        Set<String> keptCodes = new HashSet<>();
        for (AttributeDTO dto : attributes) {
            if (dto.getCode() == null) {
                continue;
            }
            keptCodes.add(dto.getCode());
            ItemAttribute entity = existing.get(dto.getCode());
            if (entity == null) {
                toSave.add(ItemAttribute.create(context, resolvedId, dto));
            } else {
                entity.update(context, dto);
                toSave.add(entity);
            }
        }

        List<Long> staleIds = existing.values().stream()
                .filter(row -> !keptCodes.contains(row.getCode()))
                .map(ItemAttribute::getId)
                .toList();
        if (!staleIds.isEmpty()) {
            itemAttributeRepo.deleteByCompanyIdAndItemIdAndIdIn(cid, resolvedId, staleIds);
        }
        if (!toSave.isEmpty()) {
            itemAttributeRepo.saveAll(toSave);
            ItemService.queueCatalogSync(context, toSave.stream().map(ItemAttribute::getItemId).collect(Collectors.toSet()));
        }
    }

    public static Map<String, Object> buildMdSyncPayload(Long companyId, Long itemId, String itemCode,
                                                         List<ItemAttribute> rows) {
        List<Map<String, Object>> attributes = new ArrayList<>();
        for (ItemAttribute row : rows) {
            Map<String, Object> attribute = new LinkedHashMap<>();
            attribute.put("code", row.getCode());
            attribute.put("name", row.getName());
            attribute.put("dataType", row.getDataType() == null ? "STRING" : row.getDataType().name());
            attribute.put("values", row.getValues() == null ? List.of() : row.getValues());
            attribute.put("status", row.getStatus());
            attributes.add(attribute);
        }
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("companyId", companyId);
        data.put("itemId", itemId);
        data.put("itemCode", itemCode);
        data.put("attributes", attributes);
        return data;
    }

    /**
     * Phát nguyên bộ thuộc tính của item sang md-service, ngữ nghĩa replace-all.
     */
    private void sendItemAttributeEvent(RequestContext context, Long itemId) {
        if (TransactionSynchronizationManager.isActualTransactionActive()) {
            ItemService.queueCatalogSync(context, Set.of(itemId));
            return;
        }
        try {
            String itemCode = itemRepo.findByCompanyIdAndId(context.getCompanyId(), itemId)
                    .map(Item::getCode).orElse(null);
            List<ItemAttribute> rows;
            try (Stream<ItemAttribute> stream =
                         itemAttributeRepo.findByCompanyIdAndItemId(context.getCompanyId(), itemId)) {
                rows = stream.toList();
            }

            Map<String, Object> payload = new HashMap<>();
            payload.put("entity", "scm_item_attribute");
            payload.put("action", "update");
            payload.put("uid", context.getRequester());
            payload.putAll(buildMdSyncPayload(context.getCompanyId(), itemId, itemCode, rows));

            EventRequest<Map<String, Object>> eventRequest = new EventRequest<>();
            eventRequest.setPayload(payload);
            eventRequest.setCompanyId(context.getCompanyId());
            eventRequest.setEvent("sync-entity");
            StaticContextAccessor.getBean(EventPublish.class)
                    .publish("md-service", context.getCompanyId(), eventRequest);
        } catch (Exception ex) {
            log.error("Không publish được thuộc tính item {} sang md-service", itemId, ex);
        }
    }

    /** Ưu tiên code: id hai bên chỉ trùng với item sinh từ luồng sync MD → inv. */
    private Long resolveItemId(Long companyId, Long itemId, String itemCode) {
        if (itemCode != null) {
            Optional<Item> byCode = itemRepo.findByCompanyIdAndCode(companyId, itemCode);
            if (byCode.isPresent()) {
                return byCode.get().getId();
            }
        }
        if (itemId == null) {
            return null;
        }
        return itemRepo.findByCompanyIdAndId(companyId, itemId).map(Item::getId).orElse(null);
    }

    private String getDataType(CategoryDetailsDTO category) {
        if (category.getProps() == null) return ApplicationConstants.DataType.STRING.name();
        Object dt = category.getProps().get("dataType");
        return dt == null ? ApplicationConstants.DataType.STRING.name() : dt.toString();
    }

    private List<Object> castValues(List<Object> input, ConditionConstants.DataType dataType) {
        if (ObjectUtils.isEmpty(input)) {
            return Collections.emptyList();
        }

        List<Object> result = new ArrayList<>();

        for (Object val : input) {
            if (ObjectUtils.isEmpty(val)) continue;
            switch (dataType) {
                case NUMBER:
                    try {
                        if (val instanceof Number) {
                            result.add(((Number) val).longValue());
                        } else {
                            result.add(Long.parseLong(val.toString()));
                        }
                    } catch (NumberFormatException e) {
                        // bỏ qua value lỗi (hoặc throw nếu muốn strict)
                    }
                    break;
                case STRING:
                default:
                    result.add(val.toString());
                    break;
            }
        }

        return result;
    }

    private List<Object> parseValues(String value, ConditionConstants.DataType dataType) {
        if (ObjectUtils.isEmpty(value)) return Collections.emptyList();

        String[] parts = value.split(ApplicationConstants.Symbol.SEMICOLON.getValue());

        List<Object> result = new ArrayList<>();

        for (String part : parts) {
            String trimmed = part.trim();

            if (trimmed.isEmpty()) continue;

            switch (dataType) {
                case NUMBER:
                    try {
                        result.add(Long.parseLong(trimmed));
                    } catch (NumberFormatException e) {
                        // bỏ qua value lỗi
                    }
                    break;

                case STRING:
                default:
                    result.add(trimmed);
                    break;
            }
        }

        return result;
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
