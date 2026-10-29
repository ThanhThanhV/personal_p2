package com.xdp.inv.service;

import com.xdp.inv.model.LotBinding;
import com.xdp.inv.model.LotCatalog;
import com.xdp.inv.repository.custom.ManualLotReceiptCustomRepo;
import com.xdp.inv.repository.custom.ManualLotReceiptCustomRepo.ReceiptCatalog;
import com.xdp.inv.service.LotAssignmentPolicyService.CatalogFailure;
import com.xdp.inv.service.LotAssignmentPolicyService.ReceiptDates;
import com.xdp.inv.service.LotAssignmentPolicyService.ReceiptScope;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.utils.Constants;
import com.xdp.lib.utils.MapperUtils;
import com.xdp.lib.utils.SnowflakeId;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.dto.ItemDTO;
import com.xdp.scm_inv.sdk.dto.LotMasterDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.CodeValidator;
import com.xdp.scm_inv.sdk.utils.ExpiryDates;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.MathContext;
import java.time.Instant;
import java.util.*;
import java.util.function.Function;

/**
 * Chuẩn bị dữ liệu lô thủ công và tính biến động GR trong bộ nhớ.
 * Caller giữ transaction; kết quả được gom vào CalculationResult để ghi batch cuối GR.
 */
@Service
@RequiredArgsConstructor
public class ManualLotReceiptResolver {

    private final ManualLotReceiptCustomRepo manualLotReceiptCustomRepo;

    private final RedisLockService redisLockService;

    public ReceiptBatch prepare(RequestContext context, InvHeaderDTO header, List<InvTransactionDTO> lines) {
        // GR thường phải chọn catalog; không cấp generator để tự tìm/tạo ngầm.
        return prepare(context, header, lines, null);
    }

    public ReceiptBatch prepare(RequestContext context, InvHeaderDTO header, List<InvTransactionDTO> lines,
                                 Function<InvTransactionDTO, String> codeGenerator) {
        return prepare(context, header, lines, codeGenerator, Map.of());
    }

    /** Item chỉ do luồng duyệt PENDING đã nạp theo batch cung cấp, không đọc lại trong vòng dòng. */
    public ReceiptBatch prepare(RequestContext context, InvHeaderDTO header, List<InvTransactionDTO> lines,
                                Function<InvTransactionDTO, String> codeGenerator,
                                Map<Long, ItemDTO> legacyApprovalItems) {
        // Chỉ GR-PO auto từ PO được tự tạo catalog khi Item dùng lô thủ công.
        boolean automatic = codeGenerator != null && Boolean.TRUE.equals(header.getSyncAuto())
                && ApplicationConstants.TransactionType.GR_PO.getValue().equals(header.getTransType())
                && ApplicationConstants.Application.scm_po_service.getValue().equals(header.getApplication());
        List<InvTransactionDTO> missing = new ArrayList<>();
        Set<Long> catalogIds = new LinkedHashSet<>();
        Set<Long> receiptLineIds = new HashSet<>();
        for (InvTransactionDTO line : lines) {
            if (line == null || !Boolean.TRUE.equals(line.getUseManualLot())) {
                continue;
            }
            if (header.getNullableTransDate() == null || line.getItemId() == null
                    || line.getSiteId() == null || line.getWarehouseId() == null) {
                throw LotAssignmentPolicyService.notEligible(line, header.getNullableTransDate() == null
                        ? CatalogFailure.MISSING_DATE : CatalogFailure.MISSING_DIMENSIONS);
            }
            if (line.getSelectedLotCatalogId() == null) {
                if (!automatic) {
                    throw LotAssignmentPolicyService.notEligible(line, CatalogFailure.SELECTION_REQUIRED);
                }
                if (line.getId() == null || !receiptLineIds.add(line.getId())) {
                    throw notEligible();
                }
                ReceiptExpiryPolicy.validateStoredForApproval(line, header.getNullableTransDate(),
                        legacyApprovalItems.get(line.getItemId()));
                ReceiptExpiryPolicy.validateDates(line, header.getNullableTransDate(), now(context));
                missing.add(line);
            } else {
                catalogIds.add(line.getSelectedLotCatalogId());
            }
        }
        ReceiptBatch batch = new ReceiptBatch(context.getCompanyId(), legacyApprovalItems);
        if (catalogIds.isEmpty() && missing.isEmpty()) {
            return batch;
        }
        // Khóa catalog theo ID rồi đọc lại để thấy mọi thay đổi vừa commit.
        if (!catalogIds.isEmpty()) {
            redisLockService.acquireItemLocksUntilTransactionCompletion(catalogIds.stream()
                    .map(id -> RedisLockService.LockKeyBuilder.lotCatalog(context.getCompanyId(), id)).sorted().toList());
            for (ReceiptCatalog selected : manualLotReceiptCustomRepo.findReceiptCatalogs(context, catalogIds)) {
                if (!Objects.equals(context.getCompanyId(), selected.catalog().getCompanyId())
                        || batch.catalogs.putIfAbsent(selected.catalog().getId(), selected) != null) {
                    throw notEligible();
                }
            }
        }
        // PO chưa cung cấp định danh lô: mỗi dòng nguồn nhận một catalog riêng,
        // kể cả trùng Item/NSX/HSD hoặc không có ngày. Retry đã được chặn theo phiếu GR-PO.
        for (InvTransactionDTO line : missing) {
            // MD chỉ cấp mã theo pattern hiện hữu; toàn bộ dữ liệu lô ghi batch cuối GR.
            LotCatalog catalog = newCatalog(context, header, line, codeGenerator.apply(line));
            batch.catalogs.put(catalog.getId(), new ReceiptCatalog(catalog, null, null));
            batch.newCatalogs.put(catalog.getId(), catalog);
            line.setSelectedLotCatalogId(catalog.getId());
            line.setSelectedLotCatalogCode(catalog.getCode());
        }
        Set<Long> lotIds = new LinkedHashSet<>();
        for (InvTransactionDTO line : lines) {
            if (line != null && Boolean.TRUE.equals(line.getUseManualLot())) {
                ReceiptCatalog selected = validateCatalog(context, header, line, batch);
                if (selected.lotId() != null) {
                    lotIds.add(selected.lotId());
                }
            }
        }
        // Khóa lot sau catalog và nạp số dư mới; tránh dùng master cũ trong JPA context.
        if (!lotIds.isEmpty()) {
            redisLockService.acquireItemLocksUntilTransactionCompletion(lotIds.stream()
                    .map(id -> RedisLockService.LockKeyBuilder.lot(context.getCompanyId(), id)).sorted().toList());
            for (LotMasterDTO master : manualLotReceiptCustomRepo.findReceiptMasters(context, lotIds)) {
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

    public ResolvedReceipt resolve(RequestContext context, InvHeaderDTO header,
                                   InvTransactionDTO transaction, LotMasterDTO movement,
                                   ReceiptBatch batch) {
        // Chỉ dùng batch đã prepare, không query/save khi tính từng dòng.
        ReceiptCatalog selected = validateCatalog(context, header, transaction, batch);
        LotCatalog catalog = selected.catalog();
        boolean used = selected.binding() != null;
        LotAssignmentPolicyService.seedDates(transaction, catalog.getManufacturedAt(), catalog.getExpiredAt());
        LotAssignmentPolicyService.requireReceiptDates(transaction, batch.receiptDates);
        LotAssignmentPolicyService.requireCompatible(transaction, catalog.getManufacturedAt(), catalog.getExpiredAt(),
                used);
        ReceiptExpiryPolicy.validateStoredForApproval(transaction, header.getTransDate(),
                batch.legacyApprovalItems.get(transaction.getItemId()));
        ReceiptExpiryPolicy.validateDates(transaction, header.getTransDate(), now(context));
        // Catalog chưa dùng chỉ được bổ sung ngày thiếu; ngày đã có/lô đã dùng phải khớp.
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
                if (!batch.newCatalogs.containsKey(catalog.getId())) {
                    batch.changedCatalogs.put(catalog.getId(), catalog);
                }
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
        // Chụp số dư trước dòng hiện tại để history giữ đúng delta khi nhiều dòng chung binding.
        LotMasterDTO previous = master == null ? null : LotMasterDTO.copy(master);
        if (master == null) {
            master = createMaster(context, header, transaction, movement, catalog, binding);
        } else {
            mergeIntoExisting(context, master, movement);
        }
        batch.mastersByBinding.put(binding.getId(), master);
        // Mỗi binding chỉ giữ trạng thái cuối để ghi master một lần ở cuối GR.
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

    private static LotCatalog newCatalog(RequestContext context, InvHeaderDTO header,
                                           InvTransactionDTO line, String generatedCode) {
        String code = CodeValidator.normalizeCode(CodeValidator.validateAndNormalize(generatedCode));
        // Catalog không HSD dùng mốc cuối miền ngày phổ biến; không suy ra HSD cho hàng sắt/thép.
        Instant validTo = line.getExpiredAt() == null ? Instant.parse("9999-12-31T23:59:59Z") : line.getExpiredAt();
        if (!header.getNullableTransDate().isBefore(validTo)) {
            throw notEligible();
        }
        return LotCatalog.builder().id(SnowflakeId.getInstance().nextId()).companyId(context.getCompanyId())
                .code(code).normalizedCode(code).name(code)
                .description("Tự tạo khi đồng bộ GR-PO: " + header.getCode())
                .validFrom(header.getNullableTransDate()).validTo(validTo)
                .manufacturedAt(line.getManufacturedAt()).expiredAt(line.getExpiredAt())
                .status(Constants.ENTITY_ACTIVE).version(0L).isNew(true)
                .createBy(context.getRequester()).updateBy(context.getRequester())
                .createDate(now(context)).modifiedDate(now(context)).build();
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
            throw LotAssignmentPolicyService.notEligible(transaction, CatalogFailure.NOT_FOUND);
        }
        LotAssignmentPolicyService.requireCatalogEligibility(context.getCompanyId(), selected.catalog(),
                header.getTransDate(), transaction);
        LotBinding binding = selected.binding();
        if (binding != null) {
            LotAssignmentPolicyService.requireBinding(context.getCompanyId(), binding, transaction);
        }
        // Cùng guard với lưu/gửi duyệt, chạy trong vòng prepare sẵn có trước khi resolve tạo binding/master.
        LotAssignmentPolicyService.requireReceiptScope(transaction, batch.receiptScopes);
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
            LotAssignmentPolicyService.requireBinding(context.getCompanyId(), value, transaction);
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

    private static LotMasterDTO createMaster(RequestContext context, InvHeaderDTO header,
                                             InvTransactionDTO transaction, LotMasterDTO movement,
                                             LotCatalog catalog, LotBinding binding) {
        // Master mới chỉ nằm trong RAM, dùng ngày catalog đã đối chiếu.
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
        // Giá mới dựa trên giá trị tồn còn lại cộng giá trị nhập, không dùng tổng lượng nhập lịch sử.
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
        // Ưu tiên thành tiền đã tính; chỉ suy từ lượng × đơn giá nếu movement chưa có thành tiền.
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

    /**
     * Bộ dữ liệu chỉ sống trong một lần tính GR; không dùng làm cache liên request.
     * Các map khử trùng theo catalog/binding, giữ trạng thái cuối cho CalculationResult.
     * Các danh sách trả về là kế hoạch ghi, chưa có thao tác persist tại resolver.
     */
    public static final class ReceiptBatch {

        private final Long companyId;

        private final Map<Long, ItemDTO> legacyApprovalItems;

        private final Map<Long, ReceiptCatalog> catalogs = new LinkedHashMap<>();

        private final Map<Long, ReceiptScope> receiptScopes = new HashMap<>();

        private final Map<Long, ReceiptDates> receiptDates = new HashMap<>();

        private final Map<Long, LotMasterDTO> mastersByBinding = new LinkedHashMap<>();

        private final Map<Long, PendingBinding> bindingsByCatalog = new LinkedHashMap<>();

        private final Map<Long, LotCatalog> newCatalogs = new LinkedHashMap<>();

        private final Map<Long, LotCatalog> changedCatalogs = new LinkedHashMap<>();

        private final Map<Long, LotMasterDTO> changedMasters = new LinkedHashMap<>();

        private ReceiptBatch(Long companyId, Map<Long, ItemDTO> legacyApprovalItems) {
            this.companyId = companyId;
            this.legacyApprovalItems = legacyApprovalItems;
        }

        public static ReceiptBatch empty(Long companyId) {
            return new ReceiptBatch(companyId, Map.of());
        }

        public List<LotCatalog> catalogInserts() {
            return new ArrayList<>(newCatalogs.values());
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

    // Binding chờ ghi; insert=true cho bản mới, false để cập nhật binding đã có.
    public record PendingBinding(
            LotBinding binding,

            boolean insert) {
    }

    /**
     * Kết quả tính riêng một dòng lô thủ công.
     *
     * @param master số dư cộng dồn sau dòng hiện tại; tiếp tục được cập nhật nếu có dòng cùng binding
     * @param previous bản sao trước dòng hiện tại, null khi chưa có master
     * @param movement lượng/giá trị riêng của dòng dùng để lập history và lot transaction
     */
    public record ResolvedReceipt(
            LotMasterDTO master,

            LotMasterDTO previous,

            LotMasterDTO movement) {
    }
}
