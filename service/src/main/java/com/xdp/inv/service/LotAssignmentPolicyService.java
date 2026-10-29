package com.xdp.inv.service;

import com.xdp.inv.model.LotBinding;
import com.xdp.inv.model.LotCatalog;
import com.xdp.inv.repository.custom.ManualLotReceiptCustomRepo;
import com.xdp.inv.repository.custom.ManualLotReceiptCustomRepo.ReceiptCatalog;
import com.xdp.inv.utils.ValidateUtils;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.utils.Constants;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.dto.ItemDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ValidationCode;
import com.xdp.scm_inv.sdk.utils.CodeValidator;
import com.xdp.scm_inv.sdk.utils.ExpiryDates;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.util.*;

/**
 * Nạp catalog/binding theo batch cho form/import/sync GR và kiểm tra nháp toàn phiếu.
 * Item đã được caller nạp dưới khóa mutation. Xử lý từng dòng chỉ tra map, không query/save.
 * Duyệt GR vẫn đọc lại catalog/master dưới khóa trước ghi tồn.
 */
@Service
@RequiredArgsConstructor
public class LotAssignmentPolicyService {

    private static final DateTimeFormatter DISPLAY_TIME = DateTimeFormatter.ofPattern("dd/MM/uuuu HH:mm:ss.SSS")
            .withZone(ExpiryDates.ZONE);

    private final ManualLotReceiptCustomRepo receiptRepo;

    /**
     * Một snapshot cho toàn request/file dù các dòng khác Item/kho/vị trí/ngày.
     * AUTO không đọc catalog. Import chỉ nhận mã, không nhận ID từ nguồn.
     */
    @Transactional(readOnly = true)
    public ReceiptCatalogs prepareDraftCatalogs(
            RequestContext context,
            Collection<InvTransactionDTO> lines,
            Collection<ItemDTO> items,
            boolean importByCode
    ) {
        Map<Long, ItemDTO> itemsById = new HashMap<>();
        Map<String, ItemDTO> itemsByCode = new HashMap<>();
        for (ItemDTO item : items) {
            itemsById.put(item.getId(), item);
            itemsByCode.put(item.getCode(), item);
        }
        Set<Long> ids = new HashSet<>();
        Set<String> codes = new HashSet<>();
        for (InvTransactionDTO line : lines) {
            if (line == null) {
                continue;
            }
            ItemDTO item = ValidateUtils.resolveByCodeThenId(line.getItemCode(), line.getItemId(),
                    itemsByCode, itemsById);
            if (!isManual(item)) {
                continue;
            }
            if (importByCode) {
                String code = line.getSelectedLotCatalogCode();
                if (code != null && !code.isBlank() && CodeValidator.checkValidate(code) == null) {
                    codes.add(CodeValidator.normalizeCode(code));
                }
            } else if (line.getSelectedLotCatalogId() != null) {
                ids.add(line.getSelectedLotCatalogId());
            }
        }
        List<ReceiptCatalog> rows = importByCode
                ? (codes.isEmpty() ? List.of() : receiptRepo.findReceiptCatalogsByCodes(context, codes))
                : (ids.isEmpty() ? List.of() : receiptRepo.findReceiptCatalogs(context, ids));
        return new ReceiptCatalogs(context.getCompanyId(), rows, null);
    }

    /** Đọc ID đã lưu theo chunk; không query theo từng scope khi đổi ngày/gửi duyệt. */
    @Transactional(readOnly = true)
    public ReceiptCatalogs prepareReceiptCatalogs(
            RequestContext context,
            Collection<InvTransactionDTO> lines,
            Instant transactionTime
    ) {
        Set<Long> ids = new HashSet<>();
        for (InvTransactionDTO line : lines) {
            if (Boolean.TRUE.equals(line.getUseManualLot())) {
                if (line.getSelectedLotCatalogId() == null || transactionTime == null) {
                    throw notEligible(line, line.getSelectedLotCatalogId() == null
                            ? CatalogFailure.SELECTION_REQUIRED : CatalogFailure.MISSING_DATE);
                }
                ids.add(line.getSelectedLotCatalogId());
            }
        }
        ReceiptCatalogs batch = new ReceiptCatalogs(context.getCompanyId(),
                ids.isEmpty() ? List.of() : receiptRepo.findReceiptCatalogs(context, ids), transactionTime);
        for (InvTransactionDTO line : lines) {
            if (Boolean.TRUE.equals(line.getUseManualLot())) {
                batch.selected(line, transactionTime);
            }
        }
        return batch;
    }

    /** Chuẩn hóa lựa chọn lô form bằng snapshot đã nạp, không I/O. */
    public BusinessException applyDraftPolicy(
            ItemDTO item, Instant time, InvTransactionDTO line, ReceiptCatalogs batch
    ) {
        return applyPolicy(item, time, line, batch, false);
    }

    /** Resolve mã import/sync bằng map; caller gắn lỗi đúng dòng như trước. */
    public BusinessException applyImportDraftPolicy(
            ItemDTO item, Instant time, InvTransactionDTO line, ReceiptCatalogs batch
    ) {
        return applyPolicy(item, time, line, batch, true);
    }

    private BusinessException applyPolicy(ItemDTO item, Instant time, InvTransactionDTO line,
                                          ReceiptCatalogs batch, boolean importByCode) {
        boolean manual = isManual(item);
        line.setUseManualLot(manual);
        line.setLotId(null);
        if (!manual) {
            line.setSelectedLotCatalogId(null);
            line.setSelectedLotCatalogCode(null);
            line.setLotCode(null);
            return null;
        }
        line.setItemCode(item.getCode());
        if (importByCode) {
            line.setSelectedLotCatalogId(null);
            String raw = line.getSelectedLotCatalogCode();
            if (raw == null || raw.isBlank()) {
                return notEligible(line, CatalogFailure.SELECTION_REQUIRED);
            }
            if (CodeValidator.checkValidate(raw) != null) {
                return notEligible(line, CatalogFailure.INVALID_CODE);
            }
            String code = CodeValidator.normalizeCode(raw);
            line.setSelectedLotCatalogCode(code);
            line.setSelectedLotCatalogId(batch.idsByCode.get(code));
            if (line.getSelectedLotCatalogId() == null) {
                return notEligible(line, CatalogFailure.NOT_FOUND);
            }
        }
        if (line.getSelectedLotCatalogId() == null) {
            return notEligible(line, CatalogFailure.SELECTION_REQUIRED);
        }
        try {
            batch.seedDates(line, time);
            return null;
        } catch (BusinessException failure) {
            // Giữ nguyên mã lỗi, nguyên nhân và tham số để form/import gắn đúng dòng.
            return failure;
        }
    }

    private static boolean isManual(ItemDTO item) {
        return item != null && Objects.equals(item.getStatus(), Constants.ENTITY_ACTIVE)
                && Boolean.TRUE.equals(item.getUseManualLot());
    }

    /** Snapshot chỉ sống trong command hiện tại; không cache dùng chung giữa các request. */
    public static final class ReceiptCatalogs {

        private final Long companyId;

        private final Map<Long, List<ReceiptCatalog>> rowsById = new HashMap<>();

        private final Map<String, Long> idsByCode = new HashMap<>();

        private final Map<Long, ReceiptScope> receiptScopes = new HashMap<>();

        private final Map<Long, ReceiptDates> receiptDates = new HashMap<>();

        private final Instant transactionTime;

        private ReceiptCatalogs(Long companyId, List<ReceiptCatalog> rows, Instant transactionTime) {
            this.companyId = companyId;
            this.transactionTime = transactionTime;
            for (ReceiptCatalog row : rows) {
                if (!Objects.equals(companyId, row.catalog().getCompanyId())) {
                    throw notEligible();
                }
                rowsById.computeIfAbsent(row.catalog().getId(), key -> new ArrayList<>()).add(row);
                idsByCode.put(CodeValidator.normalizeCode(row.catalog().getCode()), row.catalog().getId());
            }
        }

        public static ReceiptCatalogs empty() {
            return new ReceiptCatalogs(null, List.of(), null);
        }

        public void seedDates(InvTransactionDTO line) {
            seedDates(line, transactionTime);
        }

        public void seedDates(InvTransactionDTO line, Instant time) {
            if (Boolean.TRUE.equals(line.getUseManualLot())) {
                LotCatalog catalog = selected(line, time);
                LotAssignmentPolicyService.seedDates(line, catalog.getManufacturedAt(), catalog.getExpiredAt());
                ReceiptDates previous = receiptDates.get(catalog.getId());
                if (previous != null) {
                    LotAssignmentPolicyService.seedDates(line, previous.manufacture(), previous.expiry());
                }
            }
        }

        public void validateDates(InvTransactionDTO line) {
            validateDates(line, transactionTime);
        }

        /** Binding inactive vẫn là dấu vết từng dùng, không cho bổ sung ngày/gia hạn qua receipt. */
        public void validateDates(InvTransactionDTO line, Instant time) {
            if (Boolean.TRUE.equals(line.getUseManualLot())) {
                LotCatalog catalog = selected(line, time);
                boolean used = rowsById.get(catalog.getId()).stream().anyMatch(row -> row.binding() != null);
                requireCompatible(line, catalog.getManufacturedAt(), catalog.getExpiredAt(), used);
                requireReceiptDates(line, receiptDates);
            }
        }

        private LotCatalog selected(InvTransactionDTO line, Instant time) {
            List<ReceiptCatalog> rows = rowsById.get(line.getSelectedLotCatalogId());
            if (rows == null) {
                throw notEligible(line, CatalogFailure.NOT_FOUND);
            }
            LotCatalog catalog = rows.getFirst().catalog();
            requireCatalogEligibility(companyId, catalog, time, line);
            if (line.getItemId() == null || line.getSiteId() == null || line.getWarehouseId() == null) {
                throw notEligible(line, CatalogFailure.MISSING_DIMENSIONS);
            }
            boolean hasBinding = false;
            boolean matched = false;
            CatalogFailure bindingFailure = null;
            for (ReceiptCatalog row : rows) {
                LotBinding binding = row.binding();
                // Binding ngừng hoạt động vẫn là lô đã dùng; chặn ngay từ nháp/import
                // như bước duyệt, không coi là catalog mới để nhận hàng hoặc bổ sung ngày.
                hasBinding |= binding != null;
                if (binding != null) {
                    CatalogFailure failure = bindingFailure(companyId, binding, line);
                    matched |= failure == null;
                    if (bindingFailure == null) {
                        bindingFailure = failure;
                    }
                }
            }
            if (hasBinding && !matched) {
                throw notEligible(line, bindingFailure);
            }
            requireReceiptScope(line, receiptScopes);
            return catalog;
        }
    }

    /** Cùng điều kiện catalog cho lưu, gửi duyệt và snapshot đọc lại dưới khóa khi phê duyệt. */
    static void requireCatalogEligibility(Long companyId, LotCatalog catalog, Instant time, InvTransactionDTO line) {
        if (catalog == null || !Objects.equals(companyId, catalog.getCompanyId())) {
            throw notEligible(line, CatalogFailure.NOT_FOUND);
        }
        line.setSelectedLotCatalogCode(catalog.getCode());
        if (time == null) {
            throw notEligible(line, CatalogFailure.MISSING_DATE);
        }
        if (!Objects.equals(catalog.getStatus(), Constants.ENTITY_ACTIVE)) {
            throw notEligible(line, CatalogFailure.INACTIVE);
        }
        if (catalog.getValidFrom() == null || catalog.getValidTo() == null) {
            throw notEligible(line, CatalogFailure.INVALID_PERIOD);
        }
        if (time.isBefore(catalog.getValidFrom())) {
            throw notEligible(line, CatalogFailure.NOT_YET_VALID, DISPLAY_TIME.format(time),
                    DISPLAY_TIME.format(catalog.getValidFrom()));
        }
        if (!time.isBefore(catalog.getValidTo())) {
            throw notEligible(line, CatalogFailure.NO_LONGER_VALID, DISPLAY_TIME.format(time),
                    DISPLAY_TIME.format(catalog.getValidTo()));
        }
        if (catalog.getExpiredAt() != null && !time.isBefore(catalog.getExpiredAt())) {
            throw notEligible(line, CatalogFailure.EXPIRED, DISPLAY_TIME.format(time),
                    DISPLAY_TIME.format(catalog.getExpiredAt()));
        }
    }

    static void requireBinding(Long companyId, LotBinding binding, InvTransactionDTO line) {
        CatalogFailure failure = bindingFailure(companyId, binding, line);
        if (failure != null) {
            throw notEligible(line, failure);
        }
    }

    private static CatalogFailure bindingFailure(Long companyId, LotBinding binding, InvTransactionDTO line) {
        if (binding == null || !Objects.equals(companyId, binding.getCompanyId())) {
            return CatalogFailure.NOT_FOUND;
        }
        if (!Objects.equals(binding.getStatus(), Constants.ENTITY_ACTIVE)
                || !ApplicationConstants.LotCatalogState.ACTIVE.name().equals(binding.getState())) {
            return CatalogFailure.BINDING_INACTIVE;
        }
        if (!Objects.equals(binding.getItemId(), line.getItemId())) {
            return CatalogFailure.BINDING_ITEM;
        }
        if (!Objects.equals(binding.getSiteId(), line.getSiteId())) {
            return CatalogFailure.BINDING_SITE;
        }
        if (!Objects.equals(binding.getWarehouseId(), line.getWarehouseId())) {
            return CatalogFailure.BINDING_WAREHOUSE;
        }
        String level = line.getLocationId() == null
                ? ApplicationConstants.LotBindingLevel.WAREHOUSE.name()
                : ApplicationConstants.LotBindingLevel.LOCATION.name();
        return Objects.equals(binding.getLocationId(), line.getLocationId()) && level.equals(binding.getBindingLevel())
                ? null : CatalogFailure.BINDING_LOCATION;
    }

    /** Tra map ngay trong vòng dòng hiện có; catalog chưa bind cũng chỉ được nhận một bộ chiều. */
    static void requireReceiptScope(InvTransactionDTO line, Map<Long, ReceiptScope> receiptScopes) {
        ReceiptScope scope = new ReceiptScope(line.getItemId(), line.getSiteId(),
                line.getWarehouseId(), line.getLocationId(), line.getItemCode());
        ReceiptScope previous = receiptScopes.putIfAbsent(line.getSelectedLotCatalogId(), scope);
        if (previous != null) {
            if (!Objects.equals(previous.itemId(), scope.itemId())) {
                throw notEligible(line, CatalogFailure.SHARED_ITEM, displayCode(previous.itemCode()));
            }
            if (!Objects.equals(previous.siteId(), scope.siteId())) {
                throw notEligible(line, CatalogFailure.SHARED_SITE);
            }
            if (!Objects.equals(previous.warehouseId(), scope.warehouseId())) {
                throw notEligible(line, CatalogFailure.SHARED_WAREHOUSE);
            }
            if (!Objects.equals(previous.locationId(), scope.locationId())) {
                throw notEligible(line, CatalogFailure.SHARED_LOCATION);
            }
        }
    }

    record ReceiptScope(Long itemId, Long siteId, Long warehouseId, Long locationId, String itemCode) {
    }

    /** Dòng chung lô tạo cùng một master, kể cả catalog chưa có ngày; chỉ tra map trong vòng hiện có. */
    static void requireReceiptDates(InvTransactionDTO line, Map<Long, ReceiptDates> receiptDates) {
        ReceiptDates dates = new ReceiptDates(line.getManufacturedAt(), line.getExpiredAt());
        ReceiptDates previous = receiptDates.putIfAbsent(line.getSelectedLotCatalogId(), dates);
        if (previous != null && (!Objects.equals(ExpiryDates.date(previous.manufacture()),
                ExpiryDates.date(dates.manufacture())) || !Objects.equals(previous.expiry(), dates.expiry()))) {
            throw notEligible(line, CatalogFailure.SHARED_DATES);
        }
    }

    record ReceiptDates(Instant manufacture, Instant expiry) {
    }

    static BusinessException notEligible(InvTransactionDTO line, CatalogFailure reason, Object... details) {
        Object[] args = new Object[2 + details.length];
        args[0] = displayCode(line.getItemCode());
        args[1] = displayCode(line.getSelectedLotCatalogCode());
        System.arraycopy(details, 0, args, 2, details.length);
        ValidationCode code = reason == CatalogFailure.SELECTION_REQUIRED
                ? ValidationCode.lot_policy_manual_catalog_required : ValidationCode.lot_policy_catalog_not_eligible;
        return new BusinessException(code.getCode(), code.getTitle(), reason.messageKey, args);
    }

    private static String displayCode(String code) {
        return code == null || code.isBlank() ? "—" : code;
    }

    enum CatalogFailure {
        SELECTION_REQUIRED("selection_required"),
        INVALID_CODE("invalid_code"),
        NOT_FOUND("not_found"),
        MISSING_DATE("missing_date"),
        MISSING_DIMENSIONS("missing_dimensions"),
        INACTIVE("inactive"),
        INVALID_PERIOD("invalid_period"),
        NOT_YET_VALID("not_yet_valid"),
        NO_LONGER_VALID("no_longer_valid"),
        EXPIRED("expired"),
        BINDING_INACTIVE("binding_inactive"),
        BINDING_ITEM("binding_item"),
        BINDING_SITE("binding_site"),
        BINDING_WAREHOUSE("binding_warehouse"),
        BINDING_LOCATION("binding_location"),
        SHARED_ITEM("shared_item"),
        SHARED_SITE("shared_site"),
        SHARED_WAREHOUSE("shared_warehouse"),
        SHARED_LOCATION("shared_location"),
        SHARED_DATES("shared_dates");

        private final String messageKey;

        CatalogFailure(String reason) {
            this.messageKey = "lot_policy.validate.catalog.detail." + reason;
        }
    }

    private static BusinessException notEligible() {
        return new BusinessException(ValidationCode.lot_policy_catalog_not_eligible);
    }

    static void seedDates(InvTransactionDTO line, Instant manufacture, Instant expiry) {
        if (line.getManufacturedAt() == null) {
            line.setManufacturedAt(manufacture);
        }
        if (line.getExpiredAt() == null) {
            line.setExpiredAt(expiry);
        }
    }

    static void requireCompatible(InvTransactionDTO line, Instant manufacture, Instant expiry, boolean used) {
        boolean manufactureMatches = Objects.equals(ExpiryDates.date(manufacture),
                ExpiryDates.date(line.getManufacturedAt()));
        boolean expiryMatches = Objects.equals(expiry, line.getExpiredAt());
        if ((!manufactureMatches && (used || manufacture != null)) || (!expiryMatches && (used || expiry != null))) {
            throw new BusinessException(ApplicationConstants.ValidationCode.lot_master_expiry_dates_mismatch,
                    line.getSelectedLotCatalogCode());
        }
    }
}
