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
import java.util.*;

/**
 * Nạp catalog/binding theo batch cho form/import/sync GR và kiểm tra nháp toàn phiếu.
 * Item đã được caller nạp dưới khóa mutation. Xử lý từng dòng chỉ tra map, không query/save.
 * Duyệt GR vẫn đọc lại catalog/master dưới khóa trước ghi tồn.
 */
@Service
@RequiredArgsConstructor
public class LotAssignmentPolicyService {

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
                    throw notEligible();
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
    public ValidationCode applyDraftPolicy(
            ItemDTO item, Instant time, InvTransactionDTO line, ReceiptCatalogs batch
    ) {
        return applyPolicy(item, time, line, batch, false);
    }

    /** Resolve mã import/sync bằng map; caller gắn lỗi đúng dòng như trước. */
    public ValidationCode applyImportDraftPolicy(
            ItemDTO item, Instant time, InvTransactionDTO line, ReceiptCatalogs batch
    ) {
        return applyPolicy(item, time, line, batch, true);
    }

    private ValidationCode applyPolicy(ItemDTO item, Instant time, InvTransactionDTO line,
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
        if (importByCode) {
            line.setSelectedLotCatalogId(null);
            String raw = line.getSelectedLotCatalogCode();
            if (raw == null || raw.isBlank()) {
                return ValidationCode.lot_policy_manual_catalog_required;
            }
            if (CodeValidator.checkValidate(raw) != null) {
                return ValidationCode.lot_policy_catalog_not_eligible;
            }
            String code = CodeValidator.normalizeCode(raw);
            line.setSelectedLotCatalogCode(code);
            line.setSelectedLotCatalogId(batch.idsByCode.get(code));
            if (line.getSelectedLotCatalogId() == null) {
                return ValidationCode.lot_policy_catalog_not_eligible;
            }
        }
        if (line.getSelectedLotCatalogId() == null) {
            return ValidationCode.lot_policy_manual_catalog_required;
        }
        try {
            batch.seedDates(line, time);
            return null;
        } catch (BusinessException failure) {
            return ValidationCode.lot_policy_catalog_not_eligible;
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
            }
        }

        private LotCatalog selected(InvTransactionDTO line, Instant time) {
            List<ReceiptCatalog> rows = rowsById.get(line.getSelectedLotCatalogId());
            if (rows == null || time == null || line.getItemId() == null
                    || line.getSiteId() == null || line.getWarehouseId() == null) {
                throw notEligible();
            }
            LotCatalog catalog = rows.getFirst().catalog();
            if (!Objects.equals(companyId, catalog.getCompanyId())
                    || !Objects.equals(catalog.getStatus(), Constants.ENTITY_ACTIVE)
                    || catalog.getValidFrom() == null || catalog.getValidTo() == null
                    || time.isBefore(catalog.getValidFrom()) || !time.isBefore(catalog.getValidTo())
                    || (catalog.getExpiredAt() != null && !time.isBefore(catalog.getExpiredAt()))) {
                throw notEligible();
            }
            boolean hasBinding = false;
            boolean matched = false;
            for (ReceiptCatalog row : rows) {
                LotBinding binding = row.binding();
                // Binding ngừng hoạt động vẫn là lô đã dùng; chặn ngay từ nháp/import
                // như bước duyệt, không coi là catalog mới để nhận hàng hoặc bổ sung ngày.
                hasBinding |= binding != null;
                if (binding != null && Objects.equals(binding.getStatus(), Constants.ENTITY_ACTIVE)
                        && ApplicationConstants.LotCatalogState.ACTIVE.name().equals(binding.getState())) {
                    String level = line.getLocationId() == null
                            ? ApplicationConstants.LotBindingLevel.WAREHOUSE.name()
                            : ApplicationConstants.LotBindingLevel.LOCATION.name();
                    matched |= Objects.equals(binding.getCompanyId(), companyId)
                            && Objects.equals(binding.getItemId(), line.getItemId())
                            && Objects.equals(binding.getSiteId(), line.getSiteId())
                            && Objects.equals(binding.getWarehouseId(), line.getWarehouseId())
                            && Objects.equals(binding.getLocationId(), line.getLocationId())
                            && level.equals(binding.getBindingLevel());
                }
            }
            if (hasBinding && !matched) {
                throw notEligible();
            }
            // Catalog chưa bind cũng chỉ được dùng cho một bộ chiều trong cùng request.
            // Chặn ngay ở nháp/gửi duyệt, cùng bất biến với resolver lúc ghi sổ; không query thêm.
            ReceiptScope scope = new ReceiptScope(line.getItemId(), line.getSiteId(),
                    line.getWarehouseId(), line.getLocationId());
            ReceiptScope previous = receiptScopes.putIfAbsent(catalog.getId(), scope);
            if (previous != null && !previous.equals(scope)) {
                throw notEligible();
            }
            return catalog;
        }

        private record ReceiptScope(Long itemId, Long siteId, Long warehouseId, Long locationId) {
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
