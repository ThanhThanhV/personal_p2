package com.xdp.inv.handler.transaction.adjust;

import com.xdp.inv.dto.request.AuditAdjustmentOptionsRequest;
import com.xdp.inv.dto.request.InvRequest;
import com.xdp.inv.dto.response.AuditAdjustmentHeaderOption;
import com.xdp.inv.dto.response.AuditAdjustmentTransactionOption;
import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.inv.integration.MdItemExchangeService;
import com.xdp.inv.model.*;
import com.xdp.inv.repository.*;
import com.xdp.inv.repository.custom.AuditAdjustmentOptionsCustomRepo;
import com.xdp.inv.service.AccountUsageValidator;
import com.xdp.inv.service.RedisLockService;
import com.xdp.inv.service.external.ExecuteErpMdService;
import com.xdp.inv.utils.ValidateUtils;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.md.sdk.dto.SiteDTO;
import com.xdp.md.sdk.dto.WarehouseDTO;
import com.xdp.md.sdk.dto.WarehouseLocationDTO;
import com.xdp.scm_inv.sdk.dto.*;
import com.xdp.scm_inv.sdk.dto.erp.TransCoaDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.BeanUtils;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static com.xdp.scm_inv.sdk.utils.ApplicationConstants.ValidationCode.*;

/**
 * Chinh sach tham chieu va han muc dieu chinh kiem ke theo tung transaction.
 * Moi phieu co the gom nhieu audit; khong dung refCode o header de chon nguon.
 * InvHeaderService goi chinh sach nay tai cac buoc luu va chuyen trang thai.
 * AdjustTransactionHandler/AdjustTransactionBusiness dung chung van tao va luu
 * giao dich lo, but toan theo batch; lop nay khong tu ghi so du ton kho.
 */
@Component
@RequiredArgsConstructor
@Transactional(propagation = Propagation.MANDATORY)
public class AdjustAuditTransactionBusiness {
    public static final String AUDIT_REFERENCE = "AUDIT";
    private static final int STORAGE_SCALE = 6;
    private static final int STORAGE_PRECISION = 38;

    private final InvAuditRepo audits;
    private final InvAuditDetailRepo details;
    private final InvTransactionRepo transactions;
    private final LotMasterRepo lots;
    private final MdItemExchangeService mdItemExchangeService;
    private final ExecuteErpMdService masterData;
    private final AccountUsageValidator accounts;
    private final RedisLockService redisLockService;
    private final AuditAdjustmentOptionsCustomRepo optionsRepo;
    private final MdInventoryCatalog mdCatalog;

    public static boolean isAudit(String type, String transaction) {
        return ApplicationConstants.AdjustType.AUDIT.getValue().equalsIgnoreCase(type)
                && Set.of("ADJ-IN", "ADJ-OUT").contains(transaction == null ? "" : transaction);
    }

    /** Callback ket thuc khong duoc doi PENDING thanh trang thai khong chiem han muc bat ky. */
    public static void validateCompletionStatus(Integer status) {
        if (status == null || !Set.of(ApplicationConstants.STATUS_APPROVED,
                ApplicationConstants.STATUS_REJECTED, ApplicationConstants.STATUS_CANCELLED).contains(status)) {
            throw new BusinessException(inv_audit_validate_workflow_status, status);
        }
    }

    /** Khoa dau phieu de hai thao tac sua/gui duyet khong doc cung trang thai cu. */
    public void lockDocument(RequestContext context, Long headerId) {
        // Khoa Redis giu den khi transaction ket thuc; khong khoa bang query DB.
        redisLockService.acquireTransactionLock("lock:audit-adjustment:" + context.getCompanyId() + ":" + headerId);
    }

    /** Chuan hoa va validate cac dong tham chieu nhieu audit truoc khi batch persist. */
    public Map<Long, List<InfoMessageDTO>> prepare(RequestContext context, InvRequest request, InvHeader existing) {
        InvHeaderDTO header = request.getHeader();
        if (!isAudit(header.getType(), header.getTransType())) {
            return Map.of();
        }

        Map<Long, List<InfoMessageDTO>> errors = new LinkedHashMap<>();
        boolean showError = request.getItem() != null && request.getItem().isShowError();
        List<InvTransaction> saved = existing == null ? List.of() : saved(context, existing.getId());
        Set<Long> replaced = new HashSet<>();
        if (request.getItem() != null && request.getItem().getDeleteIds() != null) {
            replaced.addAll(request.getItem().getDeleteIds());
        }
        Map<Long, InvTransaction> savedById = saved.stream()
                .collect(Collectors.toMap(InvTransaction::getId, Function.identity()));
        List<InvTransactionDTO> rows = request.getItem() == null || request.getItem().getTransactions() == null
                ? List.of() : request.getItem().getTransactions();

        for (Long deleteId : replaced) {
            if (deleteId != null && deleteId > 0 && !savedById.containsKey(deleteId)) {
                throw new BusinessException(inv_audit_validate_row, existing == null ? null : existing.getCode(), deleteId);
            }
        }
        // ID duong la dong da luu: phai thuoc phieu nay va khong vua sua vua xoa.
        // checkId am duoc gan cho dong moi de UI gan loi dung dong khi chua co ID DB.
        Set<Long> inputIds = new HashSet<>();
        for (int index = 0; index < rows.size(); index++) {
            InvTransactionDTO row = rows.get(index);
            if (row == null) {
                throw new BusinessException(invalid_request);
            }
            if (row.getCheckId() == null) {
                row.setCheckId(row.getId() != null ? row.getId() : -(long) (index + 1));
            }
            if (row.getId() != null && row.getId() > 0) {
                if (!savedById.containsKey(row.getId()) || replaced.contains(row.getId())
                        || !inputIds.add(row.getId())) {
                    error(showError, errors, row, "id", inv_audit_validate_row, row.getRefHeaderCode(), row.getId());
                }
                replaced.add(row.getId());
            }
        }

        // Khi update chi gui mot phan, van tinh ca dong cu con giu lai.
        // Dong bi thay the/xoa khong duoc cong hai lan vao han muc cua phieu.
        List<InvTransactionDTO> effective = new ArrayList<>(rows);
        for (InvTransaction savedRow : saved) {
            if (!replaced.contains(savedRow.getId()) && !Integer.valueOf(0).equals(savedRow.getStatus())) {
                effective.add(toDTO(savedRow));
            }
        }
        if (!errors.isEmpty()) return errors;
        if (effective.isEmpty()) return errors;
        for (InvTransactionDTO row : effective) {
            if (!AUDIT_REFERENCE.equalsIgnoreCase(row.getRefType()) || !present(row.getRefHeaderCode())) {
                error(showError, errors, row, "refHeaderCode", inv_audit_validate_reference, row.getRefHeaderCode());
            }
        }
        if (!errors.isEmpty()) return errors;
        Set<String> auditCodes = collectAuditCodes(effective);
        Snapshot snapshot = loadSnapshot(context, auditCodes, existing == null ? -1L : existing.getId());
        TransCoaDTO coa = effective.isEmpty() ? null : masterData.getTransByCode(context, header.getTransCode());
        Set<String> postable = effective.isEmpty()
                ? Set.of() : accounts.loadPostableAccountCodes(context, "AUDIT.prepare");
        if (request.getItem() != null) {
            request.getItem().setPostableAccountCodes(postable);
        }
        // Chi chuan hoa dong UI gui. Dong cu phai duoc kiem tra snapshot, khong
        // tu sua gia/tien de che sai lech khi gui duyet hoac phe duyet.
        Set<InvTransactionDTO> normalizeRows = Collections.newSetFromMap(new IdentityHashMap<>());
        normalizeRows.addAll(rows);
        validateRows(context, header.getTransType(), effective, snapshot, showError, errors,
                coa, postable, normalizeRows);
        return errors;
    }

    /** Validate lai du lieu da luu truoc khi gui duyet/phe duyet. */
    public void validatePersisted(RequestContext context, InvHeader header) {
        if (!isAudit(header.getType(), header.getTransaction())) {
            return;
        }
        List<InvTransaction> savedRows = saved(context, header.getId()).stream()
                .filter(row -> !Integer.valueOf(0).equals(row.getStatus()))
                .toList();
        if (savedRows.isEmpty()) {
            throw new BusinessException(inv_header_validate_required_transaction);
        }
        Snapshot snapshot = loadSnapshot(context, collectAuditCodes(savedRows), header.getId());
        TransCoaDTO coa = masterData.getTransByCode(context, header.getTransCode());
        Set<String> postable = accounts.loadPostableAccountCodes(context, "AUDIT.submit-approve");
        validateRows(context, header.getTransaction(), savedRows.stream().map(AdjustAuditTransactionBusiness::toDTO).toList(),
                snapshot, false, new LinkedHashMap<>(), coa, postable, Set.of());
    }

    /** Khoa cac audit cua header; khong dung lock trong query DB. */
    public void lockReference(RequestContext context, InvHeader header) {
        if (isAudit(header.getType(), header.getTransaction())) {
            lockAuditRefs(context, saved(context, header.getId()));
        }
    }

    /** Phan trang sau khi DB da loc phieu het han muc; COUNT va content cung snapshot. */
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Page<AuditAdjustmentHeaderOption> findHeaderOptions(
            RequestContext context, AuditAdjustmentOptionsRequest request, Pageable pageable) {
        if (pageable == null) throw new BusinessException(inv_audit_validate_options);
        validateOptions(request, pageable);
        MdInventoryCatalog.CatalogReferences references = optionReferences(context, request);
        AuditAdjustmentOptionsRequest resolved = resolveCatalogFilters(request, references);
        return optionsRepo.findHeaders(context, resolved, pageable, resolveOptionQuantities(context, resolved))
                .map(row -> {
                    WarehouseLocationDTO location = row.locationId() == null ? null
                            : references.getLocations().get(row.locationId());
                    if (location != null && !Objects.equals(location.getWarehouseId(), row.warehouseId())) {
                        location = null;
                    }
                    return new AuditAdjustmentHeaderOption(row.auditId(), row.auditCode(), row.name(), row.period(),
                            row.siteId(), row.warehouseId(), row.locationId(), location == null ? null : location.getCode(),
                            location == null ? null : location.getName(), row.eligibleDetailCount());
                });
    }

    /** Chon mot/nhieu phieu, tra toan bo chi tiet con kha dung theo thu tu refId. */
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public List<AuditAdjustmentTransactionOption> findDetailOptions(
            RequestContext context, AuditAdjustmentOptionsRequest request) {
        validateOptions(request, null);
        if (request.getAuditCodes() == null || request.getAuditCodes().isEmpty()) {
            throw new BusinessException(inv_audit_validate_options);
        }
        MdInventoryCatalog.CatalogReferences references = optionReferences(context, request);
        AuditAdjustmentOptionsRequest resolved = resolveCatalogFilters(request, references);
        List<AuditAdjustmentTransactionOption> rows = optionsRepo.findDetails(
                context, resolved, resolveOptionQuantities(context, resolved));
        List<AuditAdjustmentTransactionOption> result = new ArrayList<>(rows.size());
        for (AuditAdjustmentTransactionOption row : rows) {
            ItemDTO item = references.getItems().get(row.itemId());
            SiteDTO site = references.getSites().get(row.siteId());
            WarehouseDTO warehouse = references.getWarehouses().get(row.warehouseId());
            WarehouseLocationDTO location = row.locationId() == null ? null
                    : references.getLocations().get(row.locationId());
            if (warehouse != null && !Objects.equals(warehouse.getSiteId(), row.siteId())) {
                warehouse = null;
            }
            if (location != null && !Objects.equals(location.getWarehouseId(), row.warehouseId())) {
                location = null;
            }
            result.add(new AuditAdjustmentTransactionOption(row.refType(), row.refHeaderCode(), row.refCode(),
                    row.refId(), row.auditId(), row.itemId(),
                    item == null ? null : item.getCode(), item == null ? null : item.getName(),
                    row.lotId(), row.lotCode(), row.siteId(),
                    site == null ? null : site.getCode(), site == null ? null : site.getName(),
                    row.warehouseId(),
                    warehouse == null ? null : warehouse.getCode(), warehouse == null ? null : warehouse.getName(),
                    row.locationId(),
                    location == null ? null : location.getCode(), location == null ? null : location.getName(),
                    row.unit(), row.unitCost(), row.discrepancy(), row.approvedQuantity(), row.pendingQuantity(),
                    row.draftQuantity(), row.remainingQuantity(), row.usedDocumentCodes()));
        }
        return result;
    }

    private MdInventoryCatalog.CatalogReferences optionReferences(
            RequestContext context, AuditAdjustmentOptionsRequest request) {
        List<Object[]> source = optionsRepo.findDimensions(context, request);
        List<Object[]> dimensions = new ArrayList<>(source.size() * 2);
        for (Object[] row : source) {
            dimensions.add(new Object[]{row[0], row[1], row[2], row[3]});
            if (row[4] != null && !Objects.equals(row[4], row[3])) {
                dimensions.add(new Object[]{null, null, null, row[4]});
            }
        }
        return mdCatalog.references(context, dimensions);
    }

    /** Giữ thứ tự ưu tiên ID > danh sách mã > mã đơn; resolve trước cả usage, COUNT và trang kết quả. */
    private AuditAdjustmentOptionsRequest resolveCatalogFilters(
            AuditAdjustmentOptionsRequest request, MdInventoryCatalog.CatalogReferences references) {
        AuditAdjustmentOptionsRequest resolved = new AuditAdjustmentOptionsRequest();
        BeanUtils.copyProperties(request, resolved);
        resolved.setItemIds(resolveIds(request.getItemId(), request.getItemIds(),
                request.getItemCode(), request.getItemCodes(),
                references.getItems().values(), ItemDTO::getId, ItemDTO::getCode, true));
        resolved.setSiteIds(resolveIds(request.getSiteId(), request.getSiteIds(),
                request.getSiteCode(), request.getSiteCodes(),
                references.getSites().values(), SiteDTO::getId, SiteDTO::getCode, false));
        resolved.setWarehouseIds(resolveIds(request.getWarehouseId(), request.getWarehouseIds(),
                request.getWarehouseCode(), request.getWarehouseCodes(), references.getWarehouses().values(),
                WarehouseDTO::getId, WarehouseDTO::getCode, false));
        resolved.setLocationIds(resolveIds(request.getLocationId(), request.getLocationIds(),
                request.getLocationCode(), request.getLocationCodes(), references.getLocations().values(), WarehouseLocationDTO::getId,
                WarehouseLocationDTO::getCode, false));
        resolved.setItemId(null);
        resolved.setSiteId(null);
        resolved.setWarehouseId(null);
        resolved.setLocationId(null);
        resolved.setItemCode(null);
        resolved.setSiteCode(null);
        resolved.setWarehouseCode(null);
        resolved.setLocationCode(null);
        resolved.setItemCodes(Set.of());
        resolved.setSiteCodes(Set.of());
        resolved.setWarehouseCodes(Set.of());
        resolved.setLocationCodes(Set.of());
        return resolved;
    }

    private <T> Set<Long> resolveIds(Long id, Set<Long> ids, String code, Set<String> codes,
            Collection<T> values, Function<T, Long> idValue, Function<T, String> codeValue, boolean partialCode) {
        Set<Long> selected = ids == null ? new LinkedHashSet<>() : new LinkedHashSet<>(ids);
        if (id != null) {
            selected.add(id);
        }
        if (!selected.isEmpty()) {
            return selected;
        }
        Set<String> exact = new HashSet<>();
        if (codes != null && !codes.isEmpty()) {
            for (String value : codes) {
                exact.add(value.trim().toUpperCase(Locale.ROOT));
            }
            if (exact.contains("#")) {
                return Set.of();
            }
        } else if (!present(code) || "#".equals(code.trim())) {
            return Set.of();
        } else if (!partialCode) {
            exact.add(code.trim().toUpperCase(Locale.ROOT));
        }
        for (T value : values) {
            String candidate = codeValue.apply(value);
            if (candidate != null && (!exact.isEmpty() ? exact.contains(candidate) : candidate.contains(code))) {
                selected.add(idValue.apply(value));
            }
        }
        // Không tìm thấy mã phải trả trang rỗng, không được bỏ filter và lấy toàn bộ nguồn.
        return selected.isEmpty() ? Set.of(-1L) : selected;
    }

    private Map<Long, BigDecimal> resolveOptionQuantities(RequestContext context, AuditAdjustmentOptionsRequest request) {
        // Luong moi da duoc chuan hoa ve don vi kiem ke: DB tong hop truc tiep.
        // Chi tai usage cu khac don vi/tham chieu hong, xu ly chung mot batch.
        List<AuditAdjustmentOptionsCustomRepo.NonCanonicalUsage> usage = optionsRepo.findNonCanonicalUsage(context, request);
        if (usage.isEmpty()) return Map.of();
        Set<String> codes = usage.stream().map(AuditAdjustmentOptionsCustomRepo.NonCanonicalUsage::auditCode)
                .collect(Collectors.toCollection(TreeSet::new));
        Snapshot snapshot = loadSnapshot(context, codes, -1L, false);
        Map<Long, BigDecimal> converted = new LinkedHashMap<>();
        for (var row : usage) {
            InvAuditDetail detail = snapshot.byId.get(row.detailId());
            if (detail == null) throw new BusinessException(inv_audit_validate_row, row.documentCode(), row.id());
            converted.put(row.id(), convert(context, snapshot, detail, row.unit(), row.quantity()));
        }
        return converted;
    }

    private void validateOptions(AuditAdjustmentOptionsRequest request, Pageable pageable) {
        // Bao ve ca caller noi bo khong di qua Bean Validation cua controller.
        if (request == null || !request.validSelectionFilters() || !isAudit(AUDIT_REFERENCE, request.getDirection())
                || (pageable != null && (pageable.isUnpaged() || pageable.getPageSize() > 100
                || pageable.getSort().isSorted()))
                || (request.getAuditCodes() != null && (request.getAuditCodes().size() > 50
                || request.getAuditCodes().stream().anyMatch(code -> !present(code) || code.length() > 100)))
                || (request.getSiteId() != null && request.getSiteId() <= 0)
                || (request.getWarehouseId() != null && request.getWarehouseId() <= 0)
                || (request.getLocationId() != null && request.getLocationId() <= 0)) {
            throw new BusinessException(inv_audit_validate_options);
        }
    }

    private Snapshot loadSnapshot(RequestContext context, Set<String> auditCodes, Long excludeHeaderId) {
        return loadSnapshot(context, auditCodes, excludeHeaderId, true);
    }

    private Snapshot loadSnapshot(RequestContext context, Set<String> auditCodes, Long excludeHeaderId, boolean lock) {
        if (auditCodes.isEmpty()) {
            throw new BusinessException(inv_audit_validate_reference, auditCodes);
        }
        List<InvAudit> auditRows = audits.findByCompanyIdAndCodeIn(context.getCompanyId(), auditCodes);
        Map<String, InvAudit> auditByCode = auditRows.stream()
                .collect(Collectors.toMap(InvAudit::getCode, Function.identity(), (left, right) -> left));
        // Ma kiem ke khong duy nhat khong du thong tin de chon; tra loi row thay vi lay dong dau.
        Map<String, Long> codeCounts = auditRows.stream()
                .collect(Collectors.groupingBy(InvAudit::getCode, Collectors.counting()));
        auditByCode.keySet().removeIf(code -> codeCounts.get(code) != 1L);
        // Audit thieu/sai trang thai duoc validate theo row, khong lam mat checkId cua UI.
        List<Long> auditIds = auditRows.stream().map(InvAudit::getId).sorted().toList();
        if (auditIds.isEmpty()) {
            return new Snapshot(auditByCode, List.of(), Map.of(), Map.of(), Map.of());
        }
        // Khoa ca tap nguon theo thu tu ID truoc khi doc so luong da su dung.
        // Hai phieu cung dieu chinh mot audit phai doi nhau den commit/rollback.
        if (lock) {
            redisLockService.acquireItemLocksUntilTransactionCompletion(auditIds.stream()
                    .map(id -> RedisLockService.LockKeyBuilder.audit(context.getCompanyId(), id)).toList());
        }
        List<InvAuditDetail> detailRows = details.findByCompanyIdAndAuditIdInOrderById(
                context.getCompanyId(), auditIds);
        Set<Long> lotIds = detailRows.stream().map(InvAuditDetail::getLotId)
                .filter(Objects::nonNull).collect(Collectors.toSet());
        Set<Long> itemIds = detailRows.stream().map(InvAuditDetail::getItemId)
                .filter(Objects::nonNull).collect(Collectors.toSet());
        Map<Long, LotMaster> lotById;
        Map<Long, ItemDTO> itemById;
        try (Stream<LotMaster> stream = lots.findByCompanyIdAndIdIn(context.getCompanyId(), lotIds)) {
            lotById = stream.collect(Collectors.toMap(LotMaster::getId, Function.identity()));
        }
        // Một lần nạp MD lấy cả metadata và quy đổi; các vòng tính chỉ tra cùng snapshot.
        itemById = mdItemExchangeService.loadMdItemsWithExchanges(context, itemIds);
        Snapshot snapshot = new Snapshot(auditByCode, detailRows, lotById, itemById, itemById);
        // Nhap, mo lai, cho duyet va da duyet deu chiem han muc da keo.
        // Huy/tu choi tra lai han muc; validate luu/duyet loai tru chinh phieu.
        // API chon nguon khong loai tru phieu nao, ke ca phieu dang sua.
        for (InvTransactionRepo.AuditAdjustmentUsage usage : transactions.findAuditAdjustmentUsage(
                context.getCompanyId(), auditIds, excludeHeaderId)) {
            InvAuditDetail detail = snapshot.byId.get(usage.getDetailId());
            LotMaster sourceLot = detail == null ? null : snapshot.lots.get(detail.getLotId());
            if (detail == null || sourceLot == null
                    || !Objects.equals(detail.getAuditId(), usage.getAuditId())
                    || !Objects.equals(detail.getItemId(), usage.getItemId())
                    || !Objects.equals(sourceLot.getCode(), usage.getLotCode())) {
                // Du lieu cu chua gan duoc dong nguon phai bao loi, khong bo qua
                // vi se tinh thieu phan da dung va cho phep dieu chinh vuot.
                throw new BusinessException(inv_audit_validate_row, usage.getHeaderCode(), usage.getId());
            }
            BigDecimal quantity;
            try {
                quantity = convert(context, snapshot, detail, usage.getUnit(), usage.getQuantity());
            } catch (BusinessException exception) {
                // Neu phieu da keo luu sai don vi/so luong, chi ro phieu va dong
                // de sua du lieu; khong tra so kha dung sai cho UI.
                throw new BusinessException(inv_audit_validate_row, usage.getHeaderCode(), usage.getId());
            }
            snapshot.used.computeIfAbsent(detail.getId(), ignored -> new Used())
                    .add(usage.getStatus(), quantity, usage.getHeaderCode());
        }
        return snapshot;
    }

    private void lockAuditRefs(RequestContext context, List<InvTransaction> rows) {
        Set<String> codes = rows.stream().map(InvTransaction::getRefHeaderCode)
                .filter(this::present).collect(Collectors.toCollection(TreeSet::new));
        if (codes.isEmpty()) {
            return;
        }
        List<Long> ids = audits.findByCompanyIdAndCodeIn(context.getCompanyId(), codes).stream()
                .map(InvAudit::getId).sorted().toList();
        if (ids.size() != codes.size()) {
            throw new BusinessException(inv_audit_validate_reference, codes);
        }
        redisLockService.acquireItemLocksUntilTransactionCompletion(ids.stream()
                .map(id -> RedisLockService.LockKeyBuilder.audit(context.getCompanyId(), id)).toList());
    }

    private Set<String> collectAuditCodes(List<?> rows) {
        Set<String> codes = new TreeSet<>();
        for (Object value : rows) {
            String refType;
            String refHeaderCode;
            if (value instanceof InvTransactionDTO row) {
                refType = row.getRefType();
                refHeaderCode = row.getRefHeaderCode();
            } else {
                InvTransaction row = (InvTransaction) value;
                refType = row.getRefType();
                refHeaderCode = row.getRefHeaderCode();
            }
            if (!AUDIT_REFERENCE.equalsIgnoreCase(refType) || !present(refHeaderCode)) {
                throw new BusinessException(inv_audit_validate_reference, refHeaderCode);
            }
            codes.add(refHeaderCode);
        }
        return codes;
    }

    private List<InvTransaction> saved(RequestContext context, Long headerId) {
        try (var stream = transactions.findByCompanyIdAndInvHeaderId(context.getCompanyId(), headerId)) {
            // Thu tu dong da luu on dinh de thong bao gui/phe duyet co so dong ro rang.
            return stream.sorted(Comparator.comparing(InvTransaction::getId)).toList();
        }
    }

    private void validateRows(RequestContext context, String direction, List<InvTransactionDTO> rows,
                              Snapshot snapshot, boolean showError, Map<Long, List<InfoMessageDTO>> errors,
                              TransCoaDTO coa, Set<String> postable, Set<InvTransactionDTO> normalizeRows) {
        Map<Long, BigDecimal> requested = new HashMap<>();
        Map<Long, List<InvTransactionDTO>> grouped = new LinkedHashMap<>();
        AccountingConfig accounting = accountingConfig(direction, coa);
        // So dong theo danh sach giao dich, khong dung ID chi tiet kiem ke lam so dong.
        for (int rowIndex = 0; rowIndex < rows.size(); rowIndex++) {
            InvTransactionDTO row = rows.get(rowIndex);
            String rowNumber = Integer.toString(rowIndex + 1);
            InvAudit audit = snapshot.auditByCode.get(row.getRefHeaderCode());
            if (audit == null || !Objects.equals(audit.getStatus(), ApplicationConstants.STATUS_APPROVED)) {
                error(showError, errors, row, "refHeaderCode", inv_audit_validate_reference, row.getRefHeaderCode());
                continue;
            }
            InvAuditDetail detail = row.getRefId() == null ? null : snapshot.byId.get(row.getRefId());
            LotMaster lot = detail == null ? null : snapshot.lots.get(detail.getLotId());
            ItemDTO item = detail == null ? null : snapshot.items.get(detail.getItemId());
            if (item != null && Objects.equals(item.getStatus(), ApplicationConstants.ENTITY_INACTIVE)) {
                error(showError, errors, row, "item", item_validate_inactive, item.getCode());
                continue;
            }
            ItemDTO itemSnapshot = detail == null ? null : snapshot.exchangeItems.get(detail.getItemId());
            ApplicationConstants.ValidationCode itemError = ValidateUtils.inventoryItemError(itemSnapshot);
            if (itemError != null) {
                error(showError, errors, row, "item", itemError, itemSnapshot.getCode());
                continue;
            }
            // Bao ro sai chieu thay vi gop vao loi tham chieu hang/lo/kho chung.
            if (detail != null && detail.getDiscrepancy() != null && detail.getDiscrepancy().signum() != 0
                    && ("ADJ-IN".equals(direction) != (detail.getDiscrepancy().signum() > 0))) {
                error(showError, errors, row, "refId", inv_audit_validate_direction,
                        audit.getCode(), detail.getId(), detail.getDiscrepancy(),
                        detail.getDiscrepancy().signum() > 0 ? "ADJ-IN" : "ADJ-OUT", direction);
                continue;
            }
            if (!validSource(direction, audit, detail, lot, item)) {
                error(showError, errors, row, "refId", inv_audit_validate_row, row.getRefHeaderCode(), row.getRefId());
                continue;
            }
            String inventoryAccount = itemSnapshot == null ? null : itemSnapshot.getAccountId();
            // Tham chieu la nguon su that; khong am tham thay hang/lo/kho ma UI gui sai.
            if ((row.getAuditDetailId() != null && !Objects.equals(row.getAuditDetailId(), detail.getId()))
                    || (row.getItemId() != null && !Objects.equals(row.getItemId(), detail.getItemId()))
                    || (present(row.getItemCode()) && !Objects.equals(row.getItemCode(), item.getCode()))
                    || (row.getLotId() != null && !Objects.equals(row.getLotId(), lot.getId()))
                    || (present(row.getLotCode()) && !Objects.equals(row.getLotCode(), lot.getCode()))
                    || (row.getSiteId() != null && !Objects.equals(row.getSiteId(), lot.getSiteId()))
                    || (row.getWarehouseId() != null && !Objects.equals(row.getWarehouseId(), lot.getWarehouseId()))
                    || (row.getLocationId() != null && !Objects.equals(row.getLocationId(), lot.getLocationId()))) {
                error(showError, errors, row, "refId", inv_audit_validate_row, audit.getCode(), detail.getId());
                continue;
            }
            row.setLotCode(lot.getCode());
            BigDecimal quantity;
            try {
                quantity = convert(context, snapshot, detail, row.getUnit(), row.getQuantity());
            } catch (BusinessException exception) {
                error(showError, errors, row, "quantity", inv_audit_validate_quantity,
                        audit.getCode(), detail.getId(), row.getQuantity(), row.getUnit(), detail.getUnit());
                continue;
            }
            if (quantity.signum() <= 0) {
                error(showError, errors, row, "quantity", inv_audit_validate_quantity,
                        audit.getCode(), detail.getId(), row.getQuantity(), row.getUnit(), detail.getUnit());
                continue;
            }
            // Quy doi ve don vi kiem ke truoc khi tinh tien theo gia snapshot.
            // Tien NUMERIC(38,6) can cung mot muc lam tron khi luu va validate lai;
            // neu so sanh tich chua lam tron se chan nham cac dong co gia/luong le.
            BigDecimal amount = quantity.multiply(detail.getUnitCost()).setScale(STORAGE_SCALE, RoundingMode.HALF_UP);
            if (amount.precision() > STORAGE_PRECISION) {
                error(showError, errors, row, "totalAmount", inv_audit_validate_snapshot, audit.getCode(), detail.getId());
                continue;
            }
            if (normalizeRows.contains(row)) {
                row.setRefType(AUDIT_REFERENCE);
                // refCode la ma chi tiet, khong phai ma phieu. AuditDetail hien chua co code.
                // Lien ket/han muc dung refId + refHeaderCode + refType, cho phep refCode null.
                row.setRefCode(null);
                row.setRefHeaderCode(audit.getCode());
                row.setRefId(detail.getId());
                row.setAuditDetailId(detail.getId());
                row.setItemId(detail.getItemId());
                row.setItemCode(item.getCode());
                row.setLotId(lot.getId());
                row.setLotCode(lot.getCode());
                row.setSiteCode(null);
                row.setWarehouseCode(null);
                row.setLocationCode(null);
                row.setSiteId(lot.getSiteId());
                row.setWarehouseId(lot.getWarehouseId());
                row.setLocationId(lot.getLocationId());
                row.setUnit(detail.getUnit());
                row.setQuantity(quantity);
                row.setUnitCost(detail.getUnitCost());
                row.setTotalAmount(amount);
                row.setLotMasterDTOs(new ArrayList<>());
                applyAccounts(row, inventoryAccount, accounting);
            } else if (row.getUnitCost() == null || row.getUnitCost().compareTo(detail.getUnitCost()) != 0
                    || row.getTotalAmount() == null || row.getTotalAmount().compareTo(amount) != 0) {
                error(showError, errors, row, "totalAmount", inv_audit_validate_snapshot,
                        audit.getCode(), detail.getId());
                continue;
            }
            String expectedDebit = accounting.increase() ? inventoryAccount : accounting.adjustAccount();
            String expectedCredit = accounting.increase() ? accounting.adjustAccount() : inventoryAccount;
            if (!present(expectedDebit) || !present(expectedCredit)
                    || !Objects.equals(row.getDebit(), expectedDebit)
                    || !Objects.equals(row.getCredit(), expectedCredit)) {
                error(showError, errors, row, "accounting", inv_audit_validate_accounting,
                        audit.getCode(), rowNumber, accountLabel(expectedDebit), accountLabel(expectedCredit),
                        accountLabel(row.getDebit()), accountLabel(row.getCredit()), detail.getId().toString());
                continue;
            }
            // Tai khoan khop cau hinh van co the khong duoc MD cho phep hach toan.
            // Tach loi nay khoi sai No/Co; dung snapshot chung, khong goi MD trong loop.
            Set<String> invalidAccounts = accounts.findInvalidCodes(
                    Arrays.asList(expectedDebit, expectedCredit), postable);
            if (!invalidAccounts.isEmpty()) {
                error(showError, errors, row, "accounting", inv_audit_validate_accounting_postable,
                        audit.getCode(), rowNumber, String.join(", ", new TreeSet<>(invalidAccounts)),
                        accountLabel(expectedDebit), accountLabel(expectedCredit), detail.getId().toString());
                continue;
            }
            // Nhieu dong cung refId phai cong chung; tach dong khong duoc vuot han muc.
            requested.merge(detail.getId(), quantity, BigDecimal::add);
            grouped.computeIfAbsent(detail.getId(), ignored -> new ArrayList<>()).add(row);
        }
        // Han muc nay la chenh lech kiem ke, khong phai allocation/giu hang WMS.
        // Kiem tra ton kho va ghi tang/giam ton van theo pipeline phe duyet chung.
        for (var entry : grouped.entrySet()) {
            InvAuditDetail detail = snapshot.byId.get(entry.getKey());
            Used used = snapshot.used.getOrDefault(detail.getId(), new Used());
            BigDecimal remaining = used.remaining(detail);
            if (requested.get(detail.getId()).compareTo(remaining) > 0) {
                for (InvTransactionDTO row : entry.getValue()) {
                    error(showError, errors, row, "quantity", inv_audit_validate_limit,
                            snapshot.auditByCode.get(row.getRefHeaderCode()).getCode(), detail.getId(),
                            row.getLotCode(), detail.getDiscrepancy().abs(), used.approved,
                            used.pending, remaining, detail.getUnit(), requested.get(detail.getId()),
                            used.documentDetails(detail.getUnit()), used.draft);
                }
            }
        }
    }

    /** Cung mot quy tac cho API chon nguon va validate luu/gui/phe duyet. */
    private boolean validSource(String direction, InvAudit audit, InvAuditDetail detail, LotMaster lot, ItemDTO item) {
        return audit != null && detail != null && lot != null && item != null
                && Objects.equals(detail.getAuditId(), audit.getId())
                && !Integer.valueOf(0).equals(detail.getStatus())
                && present(detail.getUnit())
                && detail.getDiscrepancy() != null && detail.getDiscrepancy().signum() != 0
                && detail.getUnitCost() != null && detail.getUnitCost().signum() >= 0
                && Objects.equals(audit.getSiteId(), lot.getSiteId())
                && Objects.equals(audit.getWarehouseId(), lot.getWarehouseId())
                && (audit.getLocationId() == null || Objects.equals(audit.getLocationId(), lot.getLocationId()))
                && Objects.equals(detail.getItemId(), lot.getItemId())
                && ("ADJ-IN".equals(direction) == (detail.getDiscrepancy().signum() > 0));
    }

    private AccountingConfig accountingConfig(String direction, TransCoaDTO coa) {
        // Tang: No tai khoan hang, Co tai khoan dieu chinh; giam thi dao hai ben.
        // Chi lay cau hinh mot lan cho ca batch; khong chon dai tai khoan dau tien.
        boolean increase = "ADJ-IN".equals(direction);
        int side = increase ? ApplicationConstants.AccountType.CREDIT.getValue()
                : ApplicationConstants.AccountType.DEBIT.getValue();
        List<String> codes = coa == null || coa.getItems() == null ? List.of() : coa.getItems().stream()
                .filter(account -> Objects.equals(account.getAccountRefType(), side))
                .map(account -> account.getAccountCode()).filter(this::present).distinct().toList();
        String adjustAccount = codes.size() == 1 ? codes.getFirst() : null;
        return new AccountingConfig(increase, adjustAccount,
                coa == null ? null : coa.getCoaId(), coa == null ? null : coa.getSetOfBooksId());
    }

    private void applyAccounts(InvTransactionDTO row, String inventoryAccount, AccountingConfig accounting) {
        // Lay accountId tu ItemDTO MD da preload; handler hach toan cung dung nguon nay.
        // Bo qua No/Co FE gui; chi luu tai khoan duoc BE tinh tu hang va transCode.
        row.setDebit(accounting.increase() ? inventoryAccount : accounting.adjustAccount());
        row.setCredit(accounting.increase() ? accounting.adjustAccount() : inventoryAccount);
        row.setCoaId(accounting.coaId());
        row.setSobId(accounting.sobId());
    }

    private record AccountingConfig(boolean increase, String adjustAccount, Long coaId, Long sobId) { }

    private BigDecimal convert(RequestContext context, Snapshot snapshot, InvAuditDetail detail, String unit, BigDecimal quantity) {
        if (quantity == null || quantity.signum() <= 0 || (unit != null && unit.isBlank())) {
            throw new BusinessException(transaction_validate_not_blank_quantity);
        }
        BigDecimal converted = quantity;
        if (unit != null && !unit.equals(detail.getUnit())) {
            ItemDTO item = snapshot.exchangeItems.get(detail.getItemId());
            if (item == null) throw new BusinessException(inv_audit_validate_row, detail.getAuditId(), detail.getId());
            converted = mdItemExchangeService.convertQuantity(context, item.getCode(), unit, detail.getUnit(), quantity, item);
        }
        try {
            // Quantity NUMERIC(38,6): khong de DB tu lam tron sau khi da check han muc.
            converted = converted.setScale(STORAGE_SCALE, RoundingMode.UNNECESSARY);
        } catch (ArithmeticException exception) {
            throw new BusinessException(inv_audit_validate_quantity, detail.getAuditId(), detail.getId(), quantity, unit, detail.getUnit());
        }
        if (converted.signum() <= 0 || converted.precision() > STORAGE_PRECISION) {
            throw new BusinessException(inv_audit_validate_quantity, detail.getAuditId(), detail.getId(), quantity, unit, detail.getUnit());
        }
        return converted;
    }

    private boolean present(String value) {
        return value != null && !value.isBlank();
    }

    private String accountLabel(String value) {
        return present(value) ? value : "-";
    }

    private static InvTransactionDTO toDTO(InvTransaction transaction) {
        return InvTransactionDTO.builder().id(transaction.getId()).checkId(transaction.getId())
                .refType(transaction.getRefType()).refCode(transaction.getRefCode())
                .refHeaderCode(transaction.getRefHeaderCode()).refId(transaction.getRefId())
                .auditDetailId(transaction.getRefId()).itemId(transaction.getItemId())
                .lotId(transaction.getLotId()).siteId(transaction.getSiteId())
                .warehouseId(transaction.getWarehouseId()).locationId(transaction.getLocationId())
                .quantity(transaction.getQuantity()).unit(transaction.getUnit())
                .unitCost(transaction.getUnitCost()).totalAmount(transaction.getStoredTotalAmount())
                .debit(transaction.getDebit()).credit(transaction.getCredit()).build();
    }

    /** So luong da dung theo don vi kiem ke va cac ma phieu de giai thich loi vuot. */
    static class Used {
        BigDecimal approved = BigDecimal.ZERO;
        BigDecimal pending = BigDecimal.ZERO;
        BigDecimal draft = BigDecimal.ZERO;
        // Gom theo ma phieu va trang thai de loi chi ro ai dang chiem han muc,
        // khong liet ke lap ma phieu khi mot phieu keo nhieu dong cung nguon.
        final Map<String, Map<Integer, BigDecimal>> documents = new TreeMap<>();

        void add(Integer status, BigDecimal quantity, String document) {
            if (ApplicationConstants.STATUS_APPROVED.equals(status)) {
                approved = approved.add(quantity);
            } else if (ApplicationConstants.STATUS_PENDING.equals(status)) {
                pending = pending.add(quantity);
            } else if (ApplicationConstants.STATUS_NEW.equals(status) || ApplicationConstants.STATUS_RE_OPEN.equals(status)) {
                draft = draft.add(quantity);
            }
            int group = ApplicationConstants.STATUS_RE_OPEN.equals(status)
                    ? ApplicationConstants.STATUS_NEW : status;
            documents.computeIfAbsent(document, ignored -> new HashMap<>())
                    .merge(group, quantity, BigDecimal::add);
        }

        String documentDetails(String unit) {
            return documents.entrySet().stream().map(entry -> {
                Map<Integer, BigDecimal> quantities = entry.getValue();
                return ValidateUtils.resolveMessage(inv_audit_validate_usage_document, entry.getKey(),
                        quantities.getOrDefault(ApplicationConstants.STATUS_NEW, BigDecimal.ZERO),
                        quantities.getOrDefault(ApplicationConstants.STATUS_PENDING, BigDecimal.ZERO),
                        quantities.getOrDefault(ApplicationConstants.STATUS_APPROVED, BigDecimal.ZERO), unit);
            }).collect(Collectors.joining("; "));
        }

        BigDecimal remaining(InvAuditDetail detail) {
            return detail.getDiscrepancy().abs().subtract(approved).subtract(pending).subtract(draft);
        }
    }

    private static class Snapshot {
        final Map<String, InvAudit> auditByCode;
        final Map<Long, InvAudit> auditById;
        final Map<Long, InvAuditDetail> byId = new HashMap<>();
        final Map<Long, LotMaster> lots;
        final Map<Long, ItemDTO> items;
        final Map<Long, ItemDTO> exchangeItems;
        final Map<Long, Used> used = new HashMap<>();

        Snapshot(Map<String, InvAudit> auditByCode, List<InvAuditDetail> lines,
                 Map<Long, LotMaster> lots, Map<Long, ItemDTO> items, Map<Long, ItemDTO> exchangeItems) {
            this.auditByCode = auditByCode;
            this.auditById = auditByCode.values().stream().collect(Collectors.toMap(InvAudit::getId, Function.identity()));
            this.lots = lots;
            this.items = items;
            this.exchangeItems = exchangeItems;
            for (InvAuditDetail detail : lines) {
                byId.put(detail.getId(), detail);
            }
        }
    }

    private static void error(boolean showError, Map<Long, List<InfoMessageDTO>> errors,
                              InvTransactionDTO row, String field,
                              ApplicationConstants.ValidationCode code, Object... args) {
        ValidateUtils.handleInfoMessages(showError, errors,
                row.getCheckId() != null ? row.getCheckId() : row.getId(), field, code, args);
    }
}
