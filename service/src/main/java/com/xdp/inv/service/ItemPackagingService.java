package com.xdp.inv.service;

import com.xdp.inv.dto.request.ItemPackagingRequest;
import com.xdp.inv.dto.request.PackagingBarcodeRequest;
import com.xdp.inv.dto.search.ItemPackagingSearch;
import com.xdp.inv.model.ItemPackaging;
import com.xdp.inv.repository.ItemPackagingRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.exceptions.EntityNotFoundException;
import com.xdp.lib.utils.Constants;
import com.xdp.lib.utils.SnowflakeId;
import com.xdp.scm_inv.sdk.client.ItemClient;
import com.xdp.scm_inv.sdk.client.ItemPackagingClient;
import com.xdp.scm_inv.sdk.dto.ItemDTO;
import com.xdp.scm_inv.sdk.dto.ItemPackagingDTO;
import com.xdp.scm_inv.sdk.dto.response.PackagingBarcodeResponse;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.UnitConverter;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.math.BigDecimal;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;

/**
 * Nghiệp vụ quy cách đóng gói, nguồn barcode và quy đổi bằng ItemExchange.
 */
@Service
@RequiredArgsConstructor
public class ItemPackagingService {

    private final ItemPackagingRepo repo;
    private final ItemClient itemClient;
    private final ItemPackagingClient itemPackagingClient;

    /**
     * Tạo quy cách; INTERNAL không có barcode sẽ được sinh CODE128 nội bộ.
     */
    @Transactional
    public ItemPackagingDTO create(RequestContext context, ItemPackagingRequest request) {
        normalize(request);
        prepareInternalBarcode(context, request);
        ItemDTO item = loadItem(context, request.getItemCode());
        validate(context, request, item, null);
        ItemPackaging entity = ItemPackaging.create(context, request, item.getId());
        clearOtherDefaults(context, entity, null);
        ItemPackagingDTO saved = repo.save(entity).toDTO(item.getCode());
        putActiveCache(context, saved);
        return saved;
    }

    /**
     * Cập nhật quy cách và duy trì các default duy nhất theo item.
     */
    @Transactional
    public ItemPackagingDTO update(RequestContext context, Long id, ItemPackagingRequest request) {
        ItemPackaging entity = findEntity(context, id);
        evictCache(context, entity);
        normalize(request);
        prepareInternalBarcode(context, request);
        ItemDTO item = loadItem(context, request.getItemCode());
        validate(context, request, item, id);
        entity.update(context, request, item.getId());
        clearOtherDefaults(context, entity, id);
        ItemPackagingDTO saved = repo.save(entity).toDTO(item.getCode());
        putActiveCache(context, saved);
        return saved;
    }

    /**
     * Bật/tắt mềm quy cách.
     */
    @Transactional
    public ItemPackagingDTO changeStatus(RequestContext context, Long id, Integer status) {
        if (!Set.of(Constants.ENTITY_ACTIVE, Constants.ENTITY_INACTIVE).contains(status)) invalid();
        ItemPackaging entity = findEntity(context, id);
        evictCache(context, entity);
        entity.changeStatus(context, status);
        ItemDTO item = itemClient.getMapByIds(context, Set.of(entity.getItemId())).get(entity.getItemId());
        ItemPackagingDTO saved = repo.save(entity).toDTO(item == null ? null : item.getCode());
        putActiveCache(context, saved);
        return saved;
    }

    @Transactional(readOnly = true)
    public ItemPackagingDTO findById(RequestContext context, Long id) {
        return itemPackagingClient.getById(context, id)
                .orElseThrow(() -> new EntityNotFoundException(ItemPackaging.class, id));
    }

    @Transactional(readOnly = true)
    public Page<ItemPackagingDTO> search(RequestContext context, ItemPackagingSearch search, Pageable pageable) {
        ItemPackagingSearch f = search == null ? new ItemPackagingSearch() : search;
        return repo.search(context.getCompanyId(), trim(f.getKeyword()), trim(f.getItemCode()),
                trim(f.getUom()), trim(f.getPackagingType()), f.getStatus(), pageable);
    }

    @Transactional(readOnly = true)
    public List<ItemPackagingDTO> findActiveByItem(RequestContext context, String itemCode) {
        ItemDTO item = loadItem(context, itemCode);
        return repo.findByCompanyIdAndItemIdAndStatusOrderByPackagingTypeAsc(
                context.getCompanyId(), item.getId(), Constants.ENTITY_ACTIVE)
                .stream().map(entity -> entity.toDTO(item.getCode())).toList();
    }

    /**
     * Resolve product barcode và quy đổi số lượng quét về base UOM.
     */
    @Transactional(readOnly = true)
    public PackagingBarcodeResponse resolveBarcode(RequestContext context, PackagingBarcodeRequest request) {
        ItemPackagingDTO packaging =
                itemPackagingClient.getActiveByBarcode(context, trim(request.getBarcode()));
        if (packaging == null) {
            throw new BusinessException(ApplicationConstants.ValidationCode.not_found_data);
        }
        ItemDTO item = loadItem(context, packaging.getItemCode());
        BigDecimal quantity = request.getQuantity() == null ? BigDecimal.ONE : request.getQuantity();
        BigDecimal baseQuantity = UnitConverter.convertAll(item, packaging.getUom(), quantity).get(item.getUnit());
        if (baseQuantity == null || baseQuantity.signum() <= 0) exchangeInvalid();
        return PackagingBarcodeResponse.builder().packaging(packaging).packagingQuantity(quantity)
                .baseUom(item.getUnit()).baseQuantity(baseQuantity).build();
    }

    /**
     * Ghi cache sau khi database đã lưu; bản ghi inactive không được cache theo barcode.
     */
    private void putActiveCache(RequestContext context, ItemPackagingDTO packaging) {
        if (Objects.equals(Constants.ENTITY_ACTIVE, packaging.getStatus())) {
            afterCommit(() -> itemPackagingClient.putCache(context, packaging));
        }
    }

    /**
     * Xóa đồng thời cache ID và các index của dữ liệu cũ trước khi cập nhật.
     */
    private void evictCache(RequestContext context, ItemPackaging packaging) {
        itemPackagingClient.removeCache(context, Set.of(packaging.getId()));
        if (packaging.getBarcode() != null) {
            itemPackagingClient.removeCacheByIndex(context, "barcode", packaging.getBarcode());
        }
    }

    /**
     * Nguồn dữ liệu thô cho SDK cache client khi cache miss theo ID.
     */
    @Transactional(readOnly = true)
    public List<ItemPackagingDTO> getByIds(RequestContext context, Set<Long> ids) {
        if (ids == null || ids.isEmpty()) {
            return List.of();
        }
        List<ItemPackaging> entities = repo.findByCompanyIdAndIdIn(context.getCompanyId(), ids);
        Set<Long> itemIds = entities.stream().map(ItemPackaging::getItemId).collect(java.util.stream.Collectors.toSet());
        var itemMap = itemClient.getMapByIds(context, itemIds);
        return entities.stream().map(entity -> {
            ItemDTO item = itemMap.get(entity.getItemId());
            return entity.toDTO(item == null ? null : item.getCode());
        }).toList();
    }

    /**
     * Nguồn dữ liệu thô cho SDK cache client khi cache miss theo barcode.
     */
    @Transactional(readOnly = true)
    public List<ItemPackagingDTO> findActiveByBarcodes(
            RequestContext context,
            Set<String> barcodes
    ) {
        if (barcodes == null || barcodes.isEmpty()) {
            return List.of();
        }
        List<ItemPackaging> entities = repo.findByCompanyIdAndBarcodeInAndStatus(
                        context.getCompanyId(),
                        barcodes,
                        Constants.ENTITY_ACTIVE
                );
        Set<Long> itemIds = entities.stream().map(ItemPackaging::getItemId).collect(java.util.stream.Collectors.toSet());
        var itemMap = itemClient.getMapByIds(context, itemIds);
        return entities.stream().map(entity -> {
            ItemDTO item = itemMap.get(entity.getItemId());
            return entity.toDTO(item == null ? null : item.getCode());
        }).toList();
    }

    private ItemPackaging findEntity(RequestContext context, Long id) {
        return repo.findByCompanyIdAndId(context.getCompanyId(), id)
                .orElseThrow(() -> new EntityNotFoundException(ItemPackaging.class, id));
    }

    private ItemDTO loadItem(RequestContext context, String itemCode) {
        List<ItemDTO> items = itemClient.getByCode(context, Set.of(itemCode));
        if (items.isEmpty())
            throw new BusinessException(ApplicationConstants.ValidationCode.item_not_found_or_inactive);
        return items.getFirst();
    }

    private void validate(RequestContext context, ItemPackagingRequest r, ItemDTO item, Long currentId) {
        long excludedId = currentId == null ? -1L : currentId;
        if (repo.existsByCompanyIdAndCodeIgnoreCaseAndIdNot(context.getCompanyId(), r.getCode(), excludedId)) {
            throw new BusinessException("Mã quy cách đã tồn tại: " + r.getCode());
        }
        if (r.getBarcode() != null && repo.existsByCompanyIdAndBarcodeAndIdNot(
                context.getCompanyId(), r.getBarcode(), excludedId)) {
            throw new BusinessException("Barcode đã tồn tại: " + r.getBarcode());
        }
        if (!ApplicationConstants.PackagingType.isValid(r.getPackagingType())
                || !ApplicationConstants.PackagingBarcodeSource.isValid(r.getBarcodeSource())
                || !ApplicationConstants.PackagingBarcodeType.isValid(r.getBarcodeType())) invalid();
        if (!ApplicationConstants.PackagingBarcodeSource.INTERNAL.name().equals(r.getBarcodeSource())
                && r.getBarcode() == null) invalid();
        validatePhysical(r);
        validateUom(item, r.getUom());
    }

    private void validateUom(ItemDTO item, String packagingUom) {
        if (item.getUnit() != null && item.getUnit().equalsIgnoreCase(packagingUom)) return;
        if (item.getUnit() == null || !UnitConverter.convertAll(item, packagingUom, BigDecimal.ONE)
                .containsKey(item.getUnit())) exchangeInvalid();
    }

    private void validatePhysical(ItemPackagingRequest r) {
        int dimensions = (r.getLength() == null ? 0 : 1) + (r.getWidth() == null ? 0 : 1)
                + (r.getHeight() == null ? 0 : 1);
        if ((dimensions != 0 && dimensions != 3) || (dimensions == 3 && r.getDimensionUom() == null)) invalid();
        boolean hasWeight = r.getNetWeight() != null || r.getGrossWeight() != null;
        if (hasWeight && r.getWeightUom() == null) invalid();
        if (r.getNetWeight() != null && r.getGrossWeight() != null
                && r.getGrossWeight().compareTo(r.getNetWeight()) < 0) invalid();
        if (r.getDimensionUom() != null
                && !ApplicationConstants.PackagingDimensionUom.isValid(r.getDimensionUom())) invalid();
        if (r.getWeightUom() != null
                && !ApplicationConstants.PackagingWeightUom.isValid(r.getWeightUom())) invalid();
    }

    /**
     * Sinh barcode nội bộ duy nhất, phù hợp để in bằng chuẩn CODE128.
     */
    private void prepareInternalBarcode(RequestContext context, ItemPackagingRequest r) {
        if (ApplicationConstants.PackagingBarcodeSource.INTERNAL.name().equals(r.getBarcodeSource())
                && r.getBarcode() == null) {
            r.setBarcode("INT-" + context.getCompanyId() + "-" + SnowflakeId.getInstance().nextId());
            if (r.getBarcodeType() == null) {
                r.setBarcodeType(ApplicationConstants.PackagingBarcodeType.CODE128.name());
            }
        }
    }

    /**
     * Mỗi item chỉ có một default cho từng công đoạn WMS.
     */
    private void clearOtherDefaults(RequestContext context, ItemPackaging current, Long currentId) {
        boolean any = Boolean.TRUE.equals(current.getDefaultReceiving())
                || Boolean.TRUE.equals(current.getDefaultPicking()) || Boolean.TRUE.equals(current.getDefaultShipping());
        if (!any) return;
        List<ItemPackaging> siblings = repo.findByCompanyIdAndItemId(context.getCompanyId(), current.getItemId());
        for (ItemPackaging sibling : siblings) {
            if (Objects.equals(sibling.getId(), currentId)) continue;
            evictCache(context, sibling);
            if (Boolean.TRUE.equals(current.getDefaultReceiving())) sibling.setDefaultReceiving(false);
            if (Boolean.TRUE.equals(current.getDefaultPicking())) sibling.setDefaultPicking(false);
            if (Boolean.TRUE.equals(current.getDefaultShipping())) sibling.setDefaultShipping(false);
            sibling.setUpdateBy(context.getRequester());
            sibling.setModifiedDate(context.getRequestTime());
        }
        if (!siblings.isEmpty()) repo.saveAll(siblings);
    }

    private void normalize(ItemPackagingRequest r) {
        r.setCode(upper(r.getCode()));
        r.setItemCode(upper(r.getItemCode()));
        r.setUom(upper(r.getUom()));
        r.setPackagingType(upper(r.getPackagingType()));
        r.setBarcodeSource(upper(r.getBarcodeSource()));
        r.setBarcodeType(upper(r.getBarcodeType()));
        r.setDimensionUom(upper(r.getDimensionUom()));
        r.setWeightUom(upper(r.getWeightUom()));
        r.setBarcode(trim(r.getBarcode()));
    }

    private static String upper(String value) {
        return value == null ? null : value.strip().toUpperCase(Locale.ROOT);
    }

    private static String trim(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }

    private static void invalid() {
        throw new BusinessException(ApplicationConstants.ValidationCode.request_invalid);
    }

    private static void exchangeInvalid() {
        throw new BusinessException(ApplicationConstants.ValidationCode.transaction_validate_not_found_quantity_exchange);
    }

    /**
     * Chỉ cập nhật cache sau khi transaction database commit thành công.
     */
    private static void afterCommit(Runnable action) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            action.run();
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                action.run();
            }
        });
    }
}
