package com.xdp.inv.service;

import com.xdp.inv.model.LotBinding;
import com.xdp.inv.model.LotCatalog;
import com.xdp.inv.repository.custom.ManualLotReceiptCustomRepo;
import com.xdp.inv.repository.custom.ManualLotReceiptCustomRepo.ReceiptCatalog;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.utils.Constants;
import com.xdp.lib.utils.MapperUtils;
import com.xdp.lib.utils.SnowflakeId;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.dto.LotMasterDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.ExpiryDates;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.MathContext;
import java.time.Instant;
import java.util.*;

/**
 * Chuẩn bị batch và tính receipt MANUAL khi duyệt GR.
 *
 * <p>
 * Service kiểm tra lại catalog, resolve đúng một binding độc lập theo cấp
 * Warehouse hoặc Warehouse–Location, tạo LotMaster nếu
 * chưa có hoặc cộng đúng receipt delta vào LotMaster dùng chung. Map batch giúp
 * nhiều dòng cùng binding trong một GR được cộng dồn tuần tự nhưng chỉ lưu một
 * trạng thái cuối của master.
 * </p>
 *
 * <p>
 * HSD dùng snapshot PENDING, không áp lại cấu hình Item. Catalog chưa từng dùng
 * chỉ được bổ sung ngày còn thiếu dưới khóa; ngày đã có và lô từng dùng phải khớp.
 * Catalog/binding được đọc một lượt sau khóa catalog; master đọc sau khóa lot.
 * Resolve từng dòng chỉ dùng bộ nhớ, không query/refresh/save. Mọi thay đổi được
 * chuyển về CalculationResult để ghi cùng batch cuối GR.
 * </p>
 */
@Service
@RequiredArgsConstructor
public class ManualLotReceiptResolver {

    private final ManualLotReceiptCustomRepo receiptRepo;

    private final RedisLockService locks;

    /**
     * Nạp dữ liệu cho toàn phiếu trước vòng tính toán. Chỉ query theo chunk ID đã
     * chọn, không query theo từng dòng hoặc từng scope; AUTO không đọc/khóa catalog.
     * Thứ tự khóa catalog rồi lot tương thích với nghiệp vụ amendment.
     */
    public ReceiptBatch prepare(RequestContext context, InvHeaderDTO header, List<InvTransactionDTO> lines) {
        Set<Long> catalogIds = new LinkedHashSet<>();
        for (InvTransactionDTO line : lines) {
            if (line != null && Boolean.TRUE.equals(line.getUseManualLot())) {
                if (line.getSelectedLotCatalogId() == null || header.getTransDate() == null
                        || line.getItemId() == null || line.getSiteId() == null || line.getWarehouseId() == null) {
                    throw notEligible();
                }
                catalogIds.add(line.getSelectedLotCatalogId());
            }
        }
        ReceiptBatch batch = new ReceiptBatch(context.getCompanyId());
        if (catalogIds.isEmpty()) {
            return batch;
        }
        locks.acquireItemLocksUntilTransactionCompletion(catalogIds.stream()
                .map(id -> RedisLockService.LockKeyBuilder.lotCatalog(context.getCompanyId(), id)).sorted().toList());
        Set<Long> lotIds = new LinkedHashSet<>();
        for (ReceiptCatalog selected : receiptRepo.findReceiptCatalogs(context, catalogIds)) {
            if (!Objects.equals(context.getCompanyId(), selected.catalog().getCompanyId())
                    || batch.catalogs.putIfAbsent(selected.catalog().getId(), selected) != null) {
                throw notEligible();
            }
            if (selected.lotId() != null) {
                lotIds.add(selected.lotId());
            }
        }
        for (InvTransactionDTO line : lines) {
            if (line != null && Boolean.TRUE.equals(line.getUseManualLot())) {
                validateCatalog(context, header, line, batch);
            }
        }
        if (!lotIds.isEmpty()) {
            locks.acquireItemLocksUntilTransactionCompletion(lotIds.stream()
                    .map(id -> RedisLockService.LockKeyBuilder.lot(context.getCompanyId(), id)).sorted().toList());
            for (LotMasterDTO master : receiptRepo.findReceiptMasters(context, lotIds)) {
                if (!Objects.equals(context.getCompanyId(), master.getCompanyId())
                        || batch.mastersByBinding.putIfAbsent(master.getLotBindingId(), master) != null) {
                    throw notEligible();
                }
            }
            for (ReceiptCatalog selected : batch.catalogs.values()) {
                if (selected.lotId() != null) {
                    LotMasterDTO master = batch.mastersByBinding.get(selected.binding().getId());
                    if (master == null || !Objects.equals(master.getId(), selected.lotId())
                            || !Objects.equals(master.getLotCatalogId(), selected.catalog().getId())) {
                        throw notEligible();
                    }
                }
            }
        }
        return batch;
    }

    /**
     * Resolve catalog/binding và trả đồng thời master sau cập nhật, master trước
     * cập nhật và movement riêng của dòng để caller tạo history/transaction đúng delta.
     */
    public ResolvedReceipt resolve(RequestContext context, InvHeaderDTO header,
                                   InvTransactionDTO transaction, LotMasterDTO movement,
                                   ReceiptBatch batch) {
        ReceiptCatalog selected = validateCatalog(context, header, transaction, batch);
        LotCatalog catalog = selected.catalog();
        boolean used = selected.binding() != null;
        LotAssignmentPolicyService.seedDates(transaction, catalog.getManufacturedAt(), catalog.getExpiredAt());
        LotAssignmentPolicyService.requireCompatible(transaction, catalog.getManufacturedAt(), catalog.getExpiredAt(),
                used);
        ReceiptExpiryPolicy.validateStored(transaction, header.getTransDate());
        ReceiptExpiryPolicy.validateDates(transaction, header.getTransDate(), now(context));
        if (!used) {
            boolean filled = (catalog.getManufacturedAt() == null && transaction.getManufacturedAt() != null)
                    || (catalog.getExpiredAt() == null && transaction.getExpiredAt() != null);
            if (catalog.getManufacturedAt() == null) {
                catalog.setManufacturedAt(transaction.getManufacturedAt());
            }
            if (catalog.getExpiredAt() == null) {
                catalog.setExpiredAt(transaction.getExpiredAt());
            }
            if (filled) {
                catalog.setUpdateBy(context.getRequester());
                catalog.setModifiedDate(now(context));
                batch.changedCatalogs.put(catalog.getId(), catalog);
            }
        }
        LotBinding binding = resolveBinding(context, header, transaction, selected, batch.bindingsByCatalog);

        LotMasterDTO master = batch.mastersByBinding.get(binding.getId());
        if (master != null && (!Objects.equals(ExpiryDates.date(master.getManufacturedAt()),
                ExpiryDates.date(catalog.getManufacturedAt()))
                || !Objects.equals(master.getExpiredDate(), catalog.getExpiredAt()))) {
            throw new BusinessException(ApplicationConstants.ValidationCode.lot_master_expiry_dates_mismatch,
                    catalog.getCode());
        }
        LotMasterDTO previous = master == null ? null : LotMasterDTO.copy(master);
        if (master == null) {
            master = createMaster(context, header, transaction, movement, catalog, binding);
        } else {
            mergeIntoExisting(context, master, movement);
        }
        batch.mastersByBinding.put(binding.getId(), master);
        batch.changedMasters.put(binding.getId(), master);

        movement.setId(master.getId());
        movement.setCode(master.getCode());
        movement.setLotCatalogId(catalog.getId());
        movement.setLotBindingId(binding.getId());
        movement.setInvTransactionId(transaction.getId());
        movement.setExpiredDate(master.getExpiredDate());
        movement.setManufacturedAt(master.getManufacturedAt());
        transaction.setExpiredAt(master.getExpiredDate());
        transaction.setManufacturedAt(master.getManufacturedAt());
        transaction.setLotId(master.getId());
        transaction.setLotCode(master.getCode());
        return new ResolvedReceipt(master, previous, movement);
    }

    private static ReceiptCatalog validateCatalog(RequestContext context, InvHeaderDTO header,
                                                   InvTransactionDTO transaction, ReceiptBatch batch) {
        if (!Boolean.TRUE.equals(transaction.getUseManualLot())
                || transaction.getSelectedLotCatalogId() == null
                || header.getTransDate() == null || !Objects.equals(batch.companyId, context.getCompanyId())) {
            throw notEligible();
        }
        ReceiptCatalog selected = batch.catalogs.get(transaction.getSelectedLotCatalogId());
        if (selected == null) {
            throw notEligible();
        }
        LotCatalog catalog = selected.catalog();
        Instant businessTime = header.getTransDate();
        if (!Objects.equals(catalog.getStatus(), Constants.ENTITY_ACTIVE)
                || catalog.getValidFrom() == null || catalog.getValidTo() == null
                || businessTime.isBefore(catalog.getValidFrom()) || !businessTime.isBefore(catalog.getValidTo())
                || (catalog.getExpiredAt() != null && !businessTime.isBefore(catalog.getExpiredAt()))) {
            throw notEligible();
        }
        LotBinding binding = selected.binding();
        if (binding != null) {
            if (!Objects.equals(binding.getStatus(), Constants.ENTITY_ACTIVE)
                    || !ApplicationConstants.LotCatalogState.ACTIVE.name().equals(binding.getState())) {
                throw notEligible();
            }
            requireBindingScope(binding, transaction);
        }
        return selected;
    }

    private static LotBinding resolveBinding(RequestContext context, InvHeaderDTO header,
                                             InvTransactionDTO transaction, ReceiptCatalog selected,
                                             Map<Long, PendingBinding> batchBindingsByCatalog) {
        LotCatalog catalog = selected.catalog();
        Instant now = now(context);
        String level = transaction.getLocationId() == null
                ? ApplicationConstants.LotBindingLevel.WAREHOUSE.name()
                : ApplicationConstants.LotBindingLevel.LOCATION.name();
        PendingBinding pending = batchBindingsByCatalog.get(catalog.getId());
        if (pending != null) {
            LotBinding value = pending.binding();
            // Binding chưa ghi DB cũng phải giữ đúng phạm vi; không dùng chung catalog
            // cho hai Item/kho/vị trí khác nhau trong cùng phiếu.
            requireBindingScope(value, transaction);
            return value;
        }
        Optional<LotBinding> existing = Optional.ofNullable(selected.binding());
        // Không sửa entity đang managed: mọi write được gom và ghi bằng JDBC batch.
        LotBinding binding = existing.map(value -> MapperUtils.copy(value, new LotBinding()))
                .orElseGet(() -> LotBinding.builder()
                        .id(SnowflakeId.getInstance().nextId())
                        .companyId(context.getCompanyId())
                        .lotCatalogId(catalog.getId())
                        .itemId(transaction.getItemId())
                        .siteId(transaction.getSiteId())
                        .warehouseId(transaction.getWarehouseId())
                        .bindingLevel(level)
                        .locationId(transaction.getLocationId())
                        .firstSourceType(ApplicationConstants.TransactionType.GR.name())
                        .firstHeaderId(header.getId())
                        .firstTransactionId(transaction.getId())
                        .firstUsedAt(now)
                        .state(ApplicationConstants.LotCatalogState.ACTIVE.name())
                        .status(Constants.ENTITY_ACTIVE)
                        .createBy(context.getRequester())
                        .createDate(now)
                        .build());
        binding.setLastUsedAt(now);
        binding.setUpdateBy(context.getRequester());
        binding.setModifiedDate(now);
        batchBindingsByCatalog.put(catalog.getId(), new PendingBinding(binding, existing.isEmpty()));
        return binding;
    }

    private static void requireBindingScope(LotBinding binding, InvTransactionDTO transaction) {
        String level = transaction.getLocationId() == null
                ? ApplicationConstants.LotBindingLevel.WAREHOUSE.name()
                : ApplicationConstants.LotBindingLevel.LOCATION.name();
        if (!Objects.equals(binding.getItemId(), transaction.getItemId())
                || !Objects.equals(binding.getSiteId(), transaction.getSiteId())
                || !Objects.equals(binding.getWarehouseId(), transaction.getWarehouseId())
                || !Objects.equals(binding.getLocationId(), transaction.getLocationId())
                || !Objects.equals(binding.getBindingLevel(), level)) {
            throw notEligible();
        }
    }

    private static LotMasterDTO createMaster(RequestContext context, InvHeaderDTO header,
                                             InvTransactionDTO transaction, LotMasterDTO movement,
                                             LotCatalog catalog, LotBinding binding) {
        LotMasterDTO master = LotMasterDTO.copy(movement);
        master.setId(SnowflakeId.getInstance().nextId());
        master.setCode(catalog.getCode());
        master.setLotCatalogId(catalog.getId());
        master.setLotBindingId(binding.getId());
        master.setInvHeaderId(header.getId());
        master.setInvTransactionId(transaction.getId());
        master.setExpiredDate(catalog.getExpiredAt());
        master.setManufacturedAt(catalog.getManufacturedAt());
        master.setQuantity(zero(movement.getQuantity()));
        master.setAvailable(zero(movement.getAvailable()));
        master.setTotalAmount(receiptAmount(movement));
        master.setStatus(Constants.ENTITY_ACTIVE);
        master.setCompanyId(context.getCompanyId());
        master.setCreateBy(context.getRequester());
        master.setUpdateBy(context.getRequester());
        master.setCreateDate(now(context));
        master.setModifiedDate(now(context));
        master.setVersion(0L);
        master.setNew(true);
        return master;
    }

    static void mergeIntoExisting(RequestContext context, LotMasterDTO master, LotMasterDTO movement) {
        if (!Objects.equals(master.getUnit(), movement.getUnit())
                || !Objects.equals(master.getItemId(), movement.getItemId())
                || !Objects.equals(master.getSiteId(), movement.getSiteId())
                || !Objects.equals(master.getWarehouseId(), movement.getWarehouseId())) {
            throw notEligible();
        }
        BigDecimal oldAvailable = zero(master.getAvailable());
        BigDecimal receiptQuantity = zero(movement.getAvailable());
        BigDecimal newAvailable = oldAvailable.add(receiptQuantity);
        BigDecimal remainingValue = oldAvailable.multiply(zero(master.getUnitCost()));
        BigDecimal newValue = remainingValue.add(receiptAmount(movement));

        master.setQuantity(zero(master.getQuantity()).add(zero(movement.getQuantity())));
        master.setAvailable(newAvailable);
        master.setUnitCost(newAvailable.signum() == 0 ? BigDecimal.ZERO
                : newValue.divide(newAvailable, MathContext.DECIMAL128));
        master.setTotalAmount(newValue);
        master.setStatus(Constants.ENTITY_ACTIVE);
        master.setUpdateBy(context.getRequester());
        master.setModifiedDate(now(context));
        // Giữ isNew khi cộng dồn nhiều dòng vào master chưa insert trong cùng batch.
        // Master đã có trong DB vẫn giữ isNew=false như snapshot ban đầu.
    }

    private static BigDecimal receiptAmount(LotMasterDTO movement) {
        return Optional.ofNullable(movement.getTotalAmount())
                .orElseGet(() -> zero(movement.getAvailable()).multiply(zero(movement.getUnitCost())));
    }

    private static BigDecimal zero(BigDecimal value) {
        return value == null ? BigDecimal.ZERO : value;
    }

    private static Instant now(RequestContext context) {
        return context.getRequestTime() == null ? Instant.now() : context.getRequestTime();
    }

    private static BusinessException notEligible() {
        return new BusinessException(ApplicationConstants.ValidationCode.lot_policy_catalog_not_eligible);
    }

    /** Bộ dữ liệu chỉ sống trong một lần tính GR; không dùng làm cache liên request. */
    public static final class ReceiptBatch {

        private final Long companyId;

        private final Map<Long, ReceiptCatalog> catalogs = new LinkedHashMap<>();

        private final Map<Long, LotMasterDTO> mastersByBinding = new LinkedHashMap<>();

        private final Map<Long, PendingBinding> bindingsByCatalog = new LinkedHashMap<>();

        private final Map<Long, LotCatalog> changedCatalogs = new LinkedHashMap<>();

        private final Map<Long, LotMasterDTO> changedMasters = new LinkedHashMap<>();

        private ReceiptBatch(Long companyId) {
            this.companyId = companyId;
        }

        public static ReceiptBatch empty(Long companyId) {
            return new ReceiptBatch(companyId);
        }

        public List<LotCatalog> catalogUpdates() {
            return new ArrayList<>(changedCatalogs.values());
        }

        public List<PendingBinding> bindings() {
            return new ArrayList<>(bindingsByCatalog.values());
        }

        public List<LotMasterDTO> masters() {
            return new ArrayList<>(changedMasters.values());
        }
    }

    public record PendingBinding(
            LotBinding binding,

            boolean insert) {
    }

    public record ResolvedReceipt(
            LotMasterDTO master,

            LotMasterDTO previous,

            LotMasterDTO movement) {
    }
}
