package com.xdp.inv.service;

import com.xdp.inv.batch.BatchImportService;
import com.xdp.inv.batch.dto.BatchResult;
import com.xdp.inv.dto.RequestContext;
import com.xdp.inv.dto.batch.ItemImportDataRequest;
import com.xdp.inv.dto.request.ItemRequest;
import com.xdp.inv.dto.respons.BaseCategory;
import com.xdp.inv.dto.respons.ItemSuggestResponse;
import com.xdp.inv.generator.CodeGeneratorFactory;
import com.xdp.inv.model.Item;
import com.xdp.inv.repository.ItemRepo;
import com.xdp.inv.utils.ApplicationConstants;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.exceptions.EntityNotFoundException;
import org.apache.commons.lang.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;
import java.util.stream.Stream;


@Service
public class ItemService {
    @Autowired
    private ItemRepo repo;

    @Autowired
    private CodeGeneratorFactory codeGeneratorFactory;

    @Autowired
    private CategoryService categoryService;

    @Autowired
    private BatchImportService importService;

    @Transactional(readOnly = true)
    public void checkExists(RequestContext context, ItemRequest request) {
        repo.findByCompanyIdAndCode(context.getCompanyId(), request.getCode()).ifPresent(item -> {
            throw new BusinessException(ApplicationConstants.ValidationCode.item_code_exists);
        });
    }

    private void valid(RequestContext context, ItemRequest request) {

        if (StringUtils.isEmpty(request.getName())) {
            throw new BusinessException(ApplicationConstants.ValidationCode.item_name_required);
        }
        if (StringUtils.isEmpty(request.getUnit())) {
            throw new BusinessException(ApplicationConstants.ValidationCode.item_unit_required);
        }
    }

    @Transactional
    public Item create(RequestContext context, ItemRequest request) {
        valid(context, request);
        String code = generateItemCodeWithCategories(context, request);
        request.setCode(code);
        checkExists(context, request);
        return repo.save(Item.of(context, request));
    }

    @Transactional
    public String generateItemCodeWithCategories(RequestContext context, ItemRequest request) {
        Set<Long> categories = Set.of(request.getGoodsGroupId(), request.getGoodsOriginId(), request.getGoodsTypeId());
        Map<Long, BaseCategory> categoryMap = categoryService.getCategoriesByIds(context, categories).stream().collect(Collectors.toMap(BaseCategory::getId, item -> item));
        // Tạo params cho code generation
        Map<String, Object> params = new HashMap<>();
        if (categoryMap.containsKey(request.getGoodsTypeId())) {
            params.put("type", categoryMap.get(request.getGoodsTypeId()).getName());
        }
        if (categoryMap.containsKey(request.getGoodsGroupId())) {
            params.put("group", categoryMap.get(request.getGoodsGroupId()).getName());
        }
        return codeGeneratorFactory.getCode(context, ApplicationConstants.CodeGenerateEntity.Item.name(), params);
    }

    @Transactional
    public Item update(RequestContext context, Long id, ItemRequest request) {
        Item item = findById(context, id);
        valid(context, request);
        item.updateFrom(context, request);
        return repo.save(item);
    }

    @Transactional
    public Item disable(RequestContext context, Long id) {
        return changeStatus(context, id, ApplicationConstants.ENTITY_INACTIVE);
    }

    @Transactional
    public Item changeStatus(RequestContext context, Long id, Integer status) {
        Item item = findById(context, id);
        item.changeStatus(context, status);
        return item;
    }

    @Transactional
    public Item enable(RequestContext context, Long id) {
        return changeStatus(context, id, ApplicationConstants.ENTITY_ACTIVE);
    }

    @Transactional(readOnly = true)
    public Item findById(RequestContext context, Long id) {
        return repo.findByCompanyIdAndId(context.getCompanyId(), id)
                .orElseThrow(() -> new EntityNotFoundException(Item.class, id));
    }

    @Transactional(readOnly = true)
    public Stream<ItemSuggestResponse> find(RequestContext context, Set<String> codes) {
        return repo.find(context.getCompanyId(), codes);
    }


    @Transactional(readOnly = true)
    public Page<Item> findSearch(RequestContext context, String keyword, Long goodsTypeId, Long goodsGroupId, Integer status, Pageable pageable) {
        return repo.findSearch(context.getCompanyId(), keyword, goodsTypeId, goodsGroupId, status, pageable);
    }


    @Transactional(readOnly = true)
    public Page<ItemSuggestResponse> getSuggest(RequestContext context, String keyword, Pageable pageable) {
        return repo.getSuggest(context.getCompanyId(), keyword, pageable);
    }

    public BatchResult<?> importData(RequestContext requestContext, List<ItemImportDataRequest> payloads) throws Exception {
        return importService.importFromList(
                requestContext,
                ApplicationConstants.CodeGenerateEntity.Item.name(),
                payloads, new ConcurrentHashMap<>()
        );
    }


}