package com.xdp.inv.service.workflow.inv_audit;

import com.xdp.inv.model.InvAudit;
import com.xdp.inv.model.InvAuditDetail;
import com.xdp.inv.model.Item;
import com.xdp.inv.model.LotMaster;
import com.xdp.inv.repository.InvAuditDetailRepo;
import com.xdp.inv.repository.ItemRepo;
import com.xdp.inv.repository.LotMasterRepo;
import com.xdp.inv.service.support.AuditStorageValidator;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Kiểm tra phạm vi và tính nhất quán của nguồn kiểm kê, dùng chung CRUD và workflow.
 * <p><b>Dữ liệu đã lưu:</b> đọc detail của audit, kiểm lotId thiếu/trùng; đọc lô theo company và
 * gom trực tiếp từ cursor vào Map. Đóng cursor trước query Item rồi đối chiếu từng detail với lô.</p>
 * <p><b>Guard:</b> lô phải thuộc đúng company, nhà máy, kho/vị trí của audit, còn hoạt động,
 * có Item/đơn vị và đơn giá hợp lệ. Item phải tồn tại để chặn lô mồ côi; không tin riêng bộ lọc
 * của màn chọn lô. Các hàm chọn lô được CRUD dùng lại trước khi tạo chi tiết.</p>
 * <p>Caller giữ transaction cho stream. Query chạy theo tập ID, vòng kiểm chỉ tra Map/Set;
 * Collection đầu vào cho phép dùng trực tiếp Map.values mà không tạo thêm List. Class không lưu dữ liệu.</p>
 */
@Service
@RequiredArgsConstructor
public class InvAuditScopeValidator {

    private final InvAuditDetailRepo invAuditDetailRepo;
    private final LotMasterRepo lotMasterRepo;
    private final ItemRepo itemRepo;
    private final AuditStorageValidator auditStorageValidator;

    /**
     * Đối chiếu snapshot detail đã lưu với lô/Item hiện tại theo batch trước khi gửi hoặc duyệt kiểm kê.
     */
    public void validateStoredScope(RequestContext context, InvAudit audit) {
        // Kể cả kiểm kê cấp kho không có location vẫn phải đối chiếu cấp giá trước workflow.
        auditStorageValidator.validatePricingScope(context);
        if (audit.getLocationId() != null) {
            auditStorageValidator.resolve(context, null, audit.getSiteId(), null, audit.getWarehouseId(), null,
                    audit.getLocationId());
        }
        List<InvAuditDetail> rows =
                invAuditDetailRepo.findByCompanyIdAndAuditIdOrderById(context.getCompanyId(), audit.getId());
        Set<Long> lotIds =
                rows.stream().map(InvAuditDetail::getLotId).filter(Objects::nonNull).collect(Collectors.toSet());
        if (lotIds.size() != rows.size()) {
            throw new BusinessException(ApplicationConstants.ValidationCode.inv_audit_validate_storage);
        }
        Map<Long, LotMaster> byId;
        // Gom thẳng cursor vào Map theo lô; không giữ thêm List và đóng trước query Item kế tiếp.
        try (Stream<LotMaster> stream = lotMasterRepo.findByCompanyIdAndIdIn(context.getCompanyId(), lotIds)) {
            byId = stream.collect(Collectors.toMap(LotMaster::getId, lot -> lot,
                    (first, duplicate) -> {
                        throw new BusinessException(ApplicationConstants.ValidationCode.inv_audit_validate_storage);
                    }, LinkedHashMap::new));
        }
        if (byId.size() != lotIds.size()) {
            throw new BusinessException(ApplicationConstants.ValidationCode.inv_audit_validate_storage);
        }
        validateLotScope(audit, byId.values());
        validateSelectedItems(context, audit, byId.values());
        for (InvAuditDetail row : rows) {
            LotMaster lot = byId.get(row.getLotId());
            if (lot == null || !Objects.equals(row.getCompanyId(), audit.getCompanyId())
                    || !Objects.equals(row.getItemId(), lot.getItemId())) {
                throw new BusinessException(ApplicationConstants.ValidationCode.inv_audit_validate_storage);
            }
        }
    }

    public void validateStoredItemStorage(RequestContext context, Set<Long> auditIds) {
        invAuditDetailRepo.findDuplicateItemStorage(context.getCompanyId(), auditIds).ifPresent(duplicate -> {
            throw new BusinessException(ApplicationConstants.ValidationCode.inv_audit_duplicate_item_storage,
                    duplicate.getAuditCode(), duplicate.getLotCode());
        });
    }

    /**
     * Guard phạm vi và dữ liệu lô thực tế cho cả Web/Mobile; kiểm trùng ID trước khi CRUD tạo detail.
     */
    public void validateLotScope(InvAudit audit, Collection<LotMaster> lots) {
        // Web/Mobile và allWarehouse đều kiểm tra lô thực tế; bộ lọc của màn chọn lô
        // không thay thế được guard company/kho/vị trí trước khi lưu hoặc phê duyệt.
        Set<Long> selected = new HashSet<>();
        Set<ItemStorage> selectedStorage = new HashSet<>();
        for (LotMaster lot : lots) {
            if (lot == null || lot.getId() == null || !selected.add(lot.getId())
                    || !Objects.equals(audit.getCompanyId(), lot.getCompanyId())
                    || !Objects.equals(audit.getSiteId(), lot.getSiteId())
                    || !Objects.equals(audit.getWarehouseId(), lot.getWarehouseId())
                    || (audit.getLocationId() != null && !Objects.equals(audit.getLocationId(), lot.getLocationId()))
                    || !Objects.equals(lot.getStatus(), ApplicationConstants.ENTITY_ACTIVE)
                    || lot.getItemId() == null || lot.getUnit() == null || lot.getUnit().isBlank()
                    || lot.getUnitCost() == null || lot.getUnitCost().signum() < 0) {
                throw invalidSelectedLot(audit, lot);
            }
            // Mã lô/đơn vị/trạng thái không tạo thêm một dòng hàng cho cùng bucket kiểm kê.
            // Kiểm ngay trong lượt đối chiếu lô sẵn có; location null là bucket cấp kho riêng.
            if (!selectedStorage.add(ItemStorage.of(lot))) {
                throw duplicateItemStorage(audit, lot);
            }
        }
    }

    /**
     * Retry cùng lot không tạo lại detail; lot mới phải khác bucket của mọi detail đã lưu.
     * Nạp lô cũ một batch trước filter có sẵn, trong filter chỉ tra Map/Set và không phát sinh I/O.
     */
    public List<LotMaster> selectNewLots(RequestContext context, InvAudit audit, List<LotMaster> lots) {
        Set<Long> existingIds = invAuditDetailRepo
                .findByCompanyIdAndAuditIdOrderById(context.getCompanyId(), audit.getId()).stream()
                .map(InvAuditDetail::getLotId).filter(Objects::nonNull).collect(Collectors.toSet());
        Map<ItemStorage, LotMaster> existingStorage;
        if (existingIds.isEmpty()) {
            existingStorage = new LinkedHashMap<>();
        } else {
            try (Stream<LotMaster> stream = lotMasterRepo.findByCompanyIdAndIdIn(context.getCompanyId(), existingIds)) {
                existingStorage = stream.collect(Collectors.toMap(ItemStorage::of, lot -> lot,
                        (first, duplicate) -> {
                            throw duplicateItemStorage(audit, duplicate);
                        }, LinkedHashMap::new));
            }
        }
        return lots.stream().filter(lot -> {
            if (existingIds.contains(lot.getId())) {
                return false;
            }
            if (existingStorage.putIfAbsent(ItemStorage.of(lot), lot) != null) {
                throw duplicateItemStorage(audit, lot);
            }
            return true;
        }).toList();
    }

    private BusinessException duplicateItemStorage(InvAudit audit, LotMaster lot) {
        return new BusinessException(ApplicationConstants.ValidationCode.inv_audit_duplicate_item_storage,
                audit.getCode(), lot.getCode());
    }

    private record ItemStorage(Long itemId, Long siteId, Long warehouseId, Long locationId) {

        private static ItemStorage of(LotMaster lot) {
            Long location = lot.getLocationId();
            return new ItemStorage(lot.getItemId(), lot.getSiteId(), lot.getWarehouseId(),
                    location == null || location == 0 ? null : location);
        }
    }

    private BusinessException invalidSelectedLot(InvAudit audit, LotMaster lot) {
        return new BusinessException(ApplicationConstants.ValidationCode.inv_audit_validate_lot,
                lot == null ? "-" : Objects.toString(lot.getCode(), Objects.toString(lot.getId(), "-")),
                audit.getId(), audit.getSiteId(), audit.getWarehouseId(), audit.getLocationId(),
                lot == null ? "-" : lot.getSiteId(), lot == null ? "-" : lot.getWarehouseId(),
                lot == null ? "-" : lot.getLocationId(), lot == null ? "-" : lot.getStatus());
    }

    /**
     * Đọc tập Item một lần để chặn lô mồ côi; vòng kiểm tiếp theo chỉ dùng tập ID đã tải.
     */
    public void validateSelectedItems(RequestContext context, InvAudit audit, Collection<LotMaster> lots) {
        // Không phải DB nào cũng có FK Item/lô; đọc một batch để chặn lô mất Item nguồn.
        Set<Long> itemIds = lots.stream().map(LotMaster::getItemId).collect(Collectors.toSet());
        if (itemIds.isEmpty()) {
            return;
        }
        Set<Long> existing;
        try (Stream<Item> stream = itemRepo.findByCompanyIdAndIds(context.getCompanyId(), itemIds)) {
            existing = stream.map(Item::getId).collect(Collectors.toSet());
        }
        if (existing.size() != itemIds.size()) {
            LotMaster missing =
                    lots.stream().filter(lot -> !existing.contains(lot.getItemId())).findFirst().orElse(null);
            throw invalidSelectedLot(audit, missing);
        }
    }
}
