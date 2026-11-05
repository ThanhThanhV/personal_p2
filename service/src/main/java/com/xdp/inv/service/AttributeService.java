package com.xdp.inv.service;

import com.xdp.inv.integration.CatalogCoexistenceListener;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import com.xdp.inv.dto.AttributeDTO;
import com.xdp.inv.dto.request.AttributeRequest;
import com.xdp.inv.model.Attribute;
import com.xdp.inv.repository.AttributeRepo;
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
@Deprecated(forRemoval = true)
public class AttributeService {

    final AttributeRepo repo;

    final CategoryService categoryService;

    @Transactional(readOnly = true)
    public List<Attribute> getByCategory(RequestContext context, Long categoryId) {
        try (Stream<Attribute> stream = repo.findByCompanyIdAndCategoryId(context.getCompanyId(), categoryId)) {
            return stream.toList();
        }
    }

    @Transactional
    public void processSave(RequestContext context, Long categoryId, AttributeRequest request) {
        if (TransactionSynchronizationManager.isActualTransactionActive()) {
            CatalogCoexistenceListener.register(context.getCompanyId(), "category", categoryId);
        }
        request.getAttributes().forEach(a -> AttributeValueValidator.validate(a.getDataType(), a.getValues(), a.getCode()));

        categoryService.findById(context, categoryId);

        // Map du lieu
        Map<String, Attribute> existingMap =
                repo.findByCompanyIdAndCategoryId(context.getCompanyId(), categoryId)
                        .collect(Collectors.toMap(Attribute::getCode, Function.identity()));

        for (AttributeDTO dto : request.getAttributes()) {
            Attribute entity = existingMap.get(dto.getCode());
            if (entity != null) {
                entity.update(context, dto);
            } else {
                existingMap.put(dto.getCode(), Attribute.create(context, categoryId, dto));
            }
        }

        // Luu du lieu
        List<Attribute> toSave = existingMap.values().stream().toList();
        if (ObjectUtils.isNotEmpty(toSave)) {
            repo.saveAll(toSave);
        }

        if (!request.getDeleteIds().isEmpty()) {
            repo.deleteByCompanyIdAndCategoryIdAndIdIn(context.getCompanyId(), categoryId, request.getDeleteIds());
        }
    }

}
