package com.xdp.inv.service;

import com.xdp.inv.dto.request.*;
import com.xdp.inv.dto.response.*;
import com.xdp.inv.handler.import_data.dto.ImportErrors;
import com.xdp.inv.model.ItemPackaging;
import com.xdp.inv.repository.ItemPackagingRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.utils.SnowflakeId;
import com.xdp.scm_inv.sdk.client.ItemClient;
import com.xdp.scm_inv.sdk.client.ItemPackagingClient;
import com.xdp.scm_inv.sdk.dto.ItemDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ValidationCode;
import com.xdp.scm_inv.sdk.utils.UnitConverter;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.math.BigDecimal;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Import master data Packaging theo batch, hỗ trợ dry-run và lỗi chi tiết từng dòng.
 */
@Service
@RequiredArgsConstructor
public class ItemPackagingImportService {

    private final ItemPackagingRepo repo;
    private final ItemClient itemClient;
    private final ItemPackagingClient itemPackagingClient;

    /**
     * Kiểm tra toàn bộ batch trước khi ghi. Atomic=true sẽ không ghi bất kỳ dòng nào nếu có lỗi.
     * Atomic=false cho phép ghi các dòng hợp lệ và trả lại các dòng bị bỏ qua.
     */
    @Transactional
    public ItemPackagingImportResult importData(RequestContext context, ItemPackagingImportRequest request) {
        ApplicationConstants.PackagingImportMode mode =
                ApplicationConstants.PackagingImportMode.fromValue(request.getMode());
        List<ItemPackagingRequest> rows = Optional.ofNullable(request.getRows()).orElseGet(List::of);
        rows.forEach(this::normalize);
        rows.forEach(row -> prepareInternalBarcode(context, row));

        Set<String> codes = values(rows, ItemPackagingRequest::getCode);
        Set<String> barcodes = values(rows, ItemPackagingRequest::getBarcode);
        Set<String> itemCodes = values(rows, ItemPackagingRequest::getItemCode);
        Map<String, ItemPackaging> existingByCode = repo.findByCompanyIdAndCodeIn(context.getCompanyId(), codes)
                .stream().collect(Collectors.toMap(ItemPackaging::getCode, Function.identity()));
        Map<String, ItemPackaging> existingByBarcode = repo.findByCompanyIdAndBarcodeIn(context.getCompanyId(), barcodes)
                .stream().collect(Collectors.toMap(ItemPackaging::getBarcode, Function.identity()));
        Map<String, ItemDTO> itemMap = itemClient.getMapByCodes(context, itemCodes);
        Set<Long> itemIds = itemMap.values().stream().map(ItemDTO::getId).collect(Collectors.toSet());
        List<ItemPackaging> allItemPackagings =
                repo.findByCompanyIdAndItemIdIn(context.getCompanyId(), itemIds);

        Map<String, Long> codeCounts = count(rows, ItemPackagingRequest::getCode);
        Map<String, Long> barcodeCounts = count(rows, ItemPackagingRequest::getBarcode);
        Map<Long, Long> idCounts = rows.stream().map(ItemPackagingRequest::getId)
                .filter(Objects::nonNull)
                .collect(Collectors.groupingBy(Function.identity(), Collectors.counting()));
        Map<String, Long> receivingDefaults = countDefault(rows, ItemPackagingRequest::getDefaultReceiving);
        Map<String, Long> pickingDefaults = countDefault(rows, ItemPackagingRequest::getDefaultPicking);
        Map<String, Long> shippingDefaults = countDefault(rows, ItemPackagingRequest::getDefaultShipping);

        List<ItemPackagingImportRowResult> results = new ArrayList<>(rows.size());
        List<ItemPackaging> toSave = new ArrayList<>();
        int creates = 0;
        int updates = 0;

        for (int index = 0; index < rows.size(); index++) {
            ItemPackagingRequest row = rows.get(index);
            ItemPackaging existing = existingByCode.get(row.getCode());
            String action = existing == null ? "CREATE" : "UPDATE";
            ItemPackagingImportRowResult result = ItemPackagingImportRowResult.builder()
                    .id(row.getId()).rowNumber(index + 1).code(row.getCode()).action(action).build();
            if (row.getId() == null) result.addError("id", ValidationCode.item_packaging_import_id_required);
            else if (idCounts.getOrDefault(row.getId(), 0L) > 1) {
                result.addError("id", ValidationCode.item_packaging_import_id_duplicate);
            }
            validateRow(row, existing, mode, itemMap, existingByBarcode, codeCounts, barcodeCounts,
                    receivingDefaults, pickingDefaults, shippingDefaults, result);
            results.add(result);
            if (!result.isValid()) continue;

            ItemPackaging entity;
            ItemDTO item = itemMap.get(row.getItemCode());
            if (existing == null) {
                entity = ItemPackaging.create(context, row, item.getId());
                creates++;
            } else {
                entity = existing;
                entity.update(context, row, item.getId());
                updates++;
            }
            clearDefaults(entity, allItemPackagings, context);
            toSave.add(entity);
        }

        int errorCount = (int) results.stream().filter(result -> !result.isValid()).count();
        boolean canPersist = !request.isDryRun() && (!request.isAtomic() || errorCount == 0);
        if (canPersist && !toSave.isEmpty()) {
            Set<ItemPackaging> completeSave = new LinkedHashSet<>(allItemPackagings);
            completeSave.addAll(toSave);
            repo.saveAll(completeSave);
            clearCacheAfterCommit(context);
        }
        ImportErrors errors = new ImportErrors();
        results.stream()
                .filter(result -> !result.isValid())
                .forEach(result -> errors.addRowMessages(result.getId(), result.getErrors()));
        return ItemPackagingImportResult.builder().totalCount(rows.size())
                .validCount(rows.size() - errorCount).errorCount(errorCount)
                .createdCount(canPersist ? creates : 0).updatedCount(canPersist ? updates : 0)
                .dryRun(request.isDryRun()).atomic(request.isAtomic()).persisted(canPersist)
                .rows(results).errors(errors).build();
    }

    private void validateRow(ItemPackagingRequest row, ItemPackaging existing,
                             ApplicationConstants.PackagingImportMode mode, Map<String, ItemDTO> itemMap,
                             Map<String, ItemPackaging> existingByBarcode, Map<String, Long> codeCounts,
                             Map<String, Long> barcodeCounts, Map<String, Long> receivingDefaults,
                             Map<String, Long> pickingDefaults, Map<String, Long> shippingDefaults,
                             ItemPackagingImportRowResult result) {
        required(row, result);
        if (count(codeCounts, row.getCode()) > 1)
            result.addError("code", ValidationCode.item_packaging_import_code_duplicate);
        if (row.getBarcode() != null && count(barcodeCounts, row.getBarcode()) > 1) {
            result.addError("barcode", ValidationCode.item_packaging_import_barcode_duplicate);
        }
        if (mode == ApplicationConstants.PackagingImportMode.CREATE_ONLY && existing != null) {
            result.addError("code", ValidationCode.item_packaging_import_create_only_exists);
        }
        if (mode == ApplicationConstants.PackagingImportMode.UPDATE_ONLY && existing == null) {
            result.addError("code", ValidationCode.item_packaging_import_update_only_not_found);
        }
        ItemPackaging barcodeOwner = existingByBarcode.get(row.getBarcode());
        if (barcodeOwner != null && (existing == null || !Objects.equals(barcodeOwner.getId(), existing.getId()))) {
            result.addError("barcode", ValidationCode.item_packaging_barcode_exists, barcodeOwner.getCode());
        }
        ItemDTO item = itemMap.get(row.getItemCode());
        if (item == null) result.addError("itemCode", ValidationCode.item_packaging_item_not_found);
        else validateUom(item, row, result);
        validateTypes(row, result);
        validatePhysical(row, result);
        if (count(receivingDefaults, row.getItemCode()) > 1)
            result.addError("defaultReceiving", ValidationCode.item_packaging_default_receiving_duplicate);
        if (count(pickingDefaults, row.getItemCode()) > 1)
            result.addError("defaultPicking", ValidationCode.item_packaging_default_picking_duplicate);
        if (count(shippingDefaults, row.getItemCode()) > 1)
            result.addError("defaultShipping", ValidationCode.item_packaging_default_shipping_duplicate);
    }

    private void required(ItemPackagingRequest row, ItemPackagingImportRowResult result) {
        if (row.getCode() == null) result.addError("code", ValidationCode.not_blank_code);
        if (row.getItemCode() == null) result.addError("itemCode", ValidationCode.item_packaging_item_code_required);
        if (row.getUom() == null) result.addError("uom", ValidationCode.item_packaging_uom_required);
        if (row.getPackagingType() == null) result.addError("packagingType", ValidationCode.item_packaging_type_required);
        if (row.getBarcodeSource() == null)
            result.addError("barcodeSource", ValidationCode.item_packaging_barcode_source_required);
        if (row.getBarcodeType() == null)
            result.addError("barcodeType", ValidationCode.item_packaging_barcode_type_required);
    }

    private void validateTypes(ItemPackagingRequest row, ItemPackagingImportRowResult result) {
        if (!ApplicationConstants.PackagingType.isValid(row.getPackagingType()))
            result.addError("packagingType", ValidationCode.item_packaging_type_invalid);
        if (!ApplicationConstants.PackagingBarcodeSource.isValid(row.getBarcodeSource()))
            result.addError("barcodeSource", ValidationCode.item_packaging_barcode_source_invalid);
        if (!ApplicationConstants.PackagingBarcodeType.isValid(row.getBarcodeType()))
            result.addError("barcodeType", ValidationCode.item_packaging_barcode_type_invalid);
        if (!ApplicationConstants.PackagingBarcodeSource.INTERNAL.name().equals(row.getBarcodeSource())
                && row.getBarcode() == null)
            result.addError("barcode", ValidationCode.item_packaging_external_barcode_required);
    }

    private void validateUom(ItemDTO item, ItemPackagingRequest row, ItemPackagingImportRowResult result) {
        if (item.getUnit() != null && item.getUnit().equalsIgnoreCase(row.getUom())) return;
        if (item.getUnit() == null || !UnitConverter.convertAll(item, row.getUom(), BigDecimal.ONE)
                .containsKey(item.getUnit()))
            result.addError("uom", ValidationCode.item_packaging_uom_exchange_not_found);
    }

    private void validatePhysical(ItemPackagingRequest row, ItemPackagingImportRowResult result) {
        int dimensions = (row.getLength() == null ? 0 : 1) + (row.getWidth() == null ? 0 : 1)
                + (row.getHeight() == null ? 0 : 1);
        if (dimensions != 0 && dimensions != 3)
            result.addError("dimension", ValidationCode.item_packaging_dimension_incomplete);
        if ((row.getLength() != null && row.getLength().signum() <= 0)
                || (row.getWidth() != null && row.getWidth().signum() <= 0)
                || (row.getHeight() != null && row.getHeight().signum() <= 0)) {
            result.addError("dimension", ValidationCode.item_packaging_dimension_positive);
        }
        if (dimensions == 3 && !ApplicationConstants.PackagingDimensionUom.isValid(row.getDimensionUom())) {
            result.addError("dimensionUom", ValidationCode.item_packaging_dimension_uom_invalid);
        }
        boolean hasWeight = row.getNetWeight() != null || row.getGrossWeight() != null;
        if (hasWeight && !ApplicationConstants.PackagingWeightUom.isValid(row.getWeightUom())) {
            result.addError("weightUom", ValidationCode.item_packaging_weight_uom_invalid);
        }
        if (row.getNetWeight() != null && row.getGrossWeight() != null
                && row.getGrossWeight().compareTo(row.getNetWeight()) < 0) {
            result.addError("grossWeight", ValidationCode.item_packaging_gross_weight_less_than_net);
        }
        if ((row.getNetWeight() != null && row.getNetWeight().signum() < 0)
                || (row.getGrossWeight() != null && row.getGrossWeight().signum() <= 0)) {
            result.addError("weight", ValidationCode.item_packaging_weight_invalid);
        }
    }

    private void clearDefaults(ItemPackaging current, List<ItemPackaging> all, RequestContext context) {
        for (ItemPackaging other : all) {
            if (!Objects.equals(other.getItemId(), current.getItemId()) || Objects.equals(other.getId(), current.getId()))
                continue;
            if (Boolean.TRUE.equals(current.getDefaultReceiving())) other.setDefaultReceiving(false);
            if (Boolean.TRUE.equals(current.getDefaultPicking())) other.setDefaultPicking(false);
            if (Boolean.TRUE.equals(current.getDefaultShipping())) other.setDefaultShipping(false);
            other.setUpdateBy(context.getRequester());
            other.setModifiedDate(context.getRequestTime());
        }
    }

    private void prepareInternalBarcode(RequestContext context, ItemPackagingRequest row) {
        if (ApplicationConstants.PackagingBarcodeSource.INTERNAL.name().equals(row.getBarcodeSource())
                && row.getBarcode() == null) {
            row.setBarcode("INT-" + context.getCompanyId() + "-" + SnowflakeId.getInstance().nextId());
            if (row.getBarcodeType() == null)
                row.setBarcodeType(ApplicationConstants.PackagingBarcodeType.CODE128.name());
        }
    }

    private void normalize(ItemPackagingRequest row) {
        row.setCode(upper(row.getCode()));
        row.setItemCode(upper(row.getItemCode()));
        row.setUom(upper(row.getUom()));
        row.setPackagingType(upper(row.getPackagingType()));
        row.setBarcodeSource(upper(row.getBarcodeSource()));
        row.setBarcodeType(upper(row.getBarcodeType()));
        row.setDimensionUom(upper(row.getDimensionUom()));
        row.setWeightUom(upper(row.getWeightUom()));
        row.setBarcode(trim(row.getBarcode()));
    }

    private static <T> Set<String> values(List<T> rows, Function<T, String> getter) {
        return rows.stream().map(getter).filter(Objects::nonNull).collect(Collectors.toSet());
    }

    private static <T> Map<String, Long> count(List<T> rows, Function<T, String> getter) {
        return rows.stream().map(getter).filter(Objects::nonNull)
                .collect(Collectors.groupingBy(Function.identity(), Collectors.counting()));
    }

    private static Map<String, Long> countDefault(List<ItemPackagingRequest> rows,
                                                  Function<ItemPackagingRequest, Boolean> getter) {
        return rows.stream().filter(row -> Boolean.TRUE.equals(getter.apply(row)))
                .map(ItemPackagingRequest::getItemCode).filter(Objects::nonNull)
                .collect(Collectors.groupingBy(Function.identity(), Collectors.counting()));
    }

    private static long count(Map<String, Long> map, String key) {
        return key == null ? 0 : map.getOrDefault(key, 0L);
    }

    private static String upper(String value) {
        return value == null ? null : value.strip().toUpperCase(Locale.ROOT);
    }

    private static String trim(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }

    /**
     * Import có thể thay đổi nhiều code/barcode/default nên xóa cache company sau khi commit.
     */
    private void clearCacheAfterCommit(RequestContext context) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            itemPackagingClient.clearCompanyCache(context);
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                itemPackagingClient.clearCompanyCache(context);
            }
        });
    }
}
