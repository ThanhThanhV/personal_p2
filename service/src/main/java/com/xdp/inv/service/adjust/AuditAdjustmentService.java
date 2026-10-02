package com.xdp.inv.service.adjust;

import com.xdp.inv.dto.request.InvRequest;
import com.xdp.inv.model.*;
import com.xdp.inv.repository.*;
import com.xdp.inv.service.AccountUsageValidator;
import com.xdp.inv.service.ItemExchangeService;
import com.xdp.inv.service.RedisLockService;
import com.xdp.inv.service.external.ExecuteErpMdService;
import com.xdp.inv.utils.ValidateUtils;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.*;
import com.xdp.scm_inv.sdk.dto.erp.TransCoaDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

import static com.xdp.scm_inv.sdk.utils.ApplicationConstants.ValidationCode.*;

/** Lien ket dieu chinh voi chenh lech kiem ke. Khong giu/nha ton WMS. */
@Service
@RequiredArgsConstructor
@Transactional(propagation = Propagation.MANDATORY)
public class AuditAdjustmentService {
    public static final String AUDIT_REFERENCE = "AUDIT";
    private final InvAuditRepo audits;
    private final InvAuditDetailRepo details;
    private final InvTransactionRepo transactions;
    private final LotMasterRepo lots;
    private final ItemRepo items;
    private final ItemExchangeService exchanges;
    private final ExecuteErpMdService masterData;
    private final AccountUsageValidator accounts;
    private final RedisLockService redisLockService;

    public static boolean isAudit(String type, String transaction) {
        return ApplicationConstants.AdjustType.AUDIT.getValue().equalsIgnoreCase(type)
                && Set.of("ADJ-IN", "ADJ-OUT").contains(transaction == null ? "" : transaction);
    }

    /** Dang ky khoa Redis theo nguon kiem ke; khong khoa row/query DB. */
    public void lockDocument(RequestContext context, Long id) {
        redisLockService.acquireTransactionLock(RedisLockService.LockKeyBuilder.audit(context.getCompanyId(), id));
    }

    /** Chuan hoa truoc khi luu header/detail de loi row khong lam doi tham chieu phieu dang sua. */
    public Map<Long, List<InfoMessageDTO>> prepare(RequestContext context, InvRequest request, InvHeader existing) {
        InvHeaderDTO h = request.getHeader();
        if (!isAudit(h.getType(), h.getTransType())) {
            return Map.of();
        }

        // Buoc 1: xac dinh phieu kiem ke va chuan hoa tham chieu dau phieu.
        Map<Long, List<InfoMessageDTO>> errors = new LinkedHashMap<>();
        boolean show = request.getItem() != null && request.getItem().isShowError();
        InvAudit audit = resolve(context, h.getAuditId(), h.getRefCode());
        h.setAuditId(audit.getId());
        h.setRefCode(audit.getCode());
        h.setRefType(AUDIT_REFERENCE);
        Map<String, Object> headerData = h.getData() == null
                ? new LinkedHashMap<>() : new LinkedHashMap<>(h.getData());
        headerData.put("auditId", audit.getId());
        h.setData(headerData);
        // Buoc 2: ghep dong moi voi dong cu; khong doi nguon khi con dong cu giu lai.
        List<InvTransaction> saved = existing == null ? List.of() : saved(context, existing.getId());
        Set<Long> replaced = new HashSet<>();
        List<InvTransactionDTO> rows = request.getItem() == null || request.getItem().getTransactions() == null
                ? List.of() : request.getItem().getTransactions();
        if (request.getItem() != null && request.getItem().getDeleteIds() != null) {
            replaced.addAll(request.getItem().getDeleteIds());
        }
        Map<Long, InvTransaction> savedById = saved.stream().collect(Collectors.toMap(InvTransaction::getId, Function.identity()));
        for (Long deleteId : replaced) {
            if (deleteId != null && deleteId > 0 && !savedById.containsKey(deleteId)) {
                throw new BusinessException(inv_audit_validate_row, audit.getCode(), deleteId);
            }
        }
        for (int i = 0; i < rows.size(); i++) {
            InvTransactionDTO row = rows.get(i);
            if (row == null) {
                throw new BusinessException(invalid_request);
            }
            if (row.getCheckId() == null) {
                row.setCheckId(row.getId() != null ? row.getId() : -(long) (i + 1));
            }
            if (row.getId() != null && row.getId() > 0) {
                if (!savedById.containsKey(row.getId())) {
                    error(show, errors, row, "id", inv_audit_validate_row, audit.getCode(), row.getId());
                }
                replaced.add(row.getId());
            }
        }
        if (existing != null && !Objects.equals(existing.getRefCode(), audit.getCode())
                && saved.stream().anyMatch(t -> !replaced.contains(t.getId()))) {
            throw new BusinessException(inv_audit_validate_reference, audit.getCode());
        }
        // Buoc 3: doc han muc da dung va kiem tra tong so luong theo dong kiem ke.
        Snapshot snapshot = snapshot(context, audit, existing == null ? -1L : existing.getId());
        List<InvTransactionDTO> effective = new ArrayList<>(rows);
        for (InvTransaction t : saved) {
            if (!replaced.contains(t.getId()) && !Integer.valueOf(0).equals(t.getStatus())) {
                effective.add(toDTO(t));
            }
        }
        TransCoaDTO coa = rows.isEmpty() ? null : masterData.getTransByCode(context, h.getTransCode());
        Set<String> postable = effective.isEmpty() ? Set.of() : accounts.loadPostableAccountCodes(context, "AUDIT.prepare");
        if (request.getItem() != null) {
            request.getItem().setPostableAccountCodes(postable);
        }
        Set<InvTransactionDTO> normalizeRows = Collections.newSetFromMap(new IdentityHashMap<>());
        normalizeRows.addAll(rows);
        validateRows(context, audit, h.getTransType(), effective, snapshot, show, errors, coa, postable, normalizeRows);
        return errors;
    }

    /** Gui/duyet dung du lieu da luu, loai chinh phieu khoi phan da dung de khong dem hai lan. */
    public void validatePersisted(RequestContext context, InvHeader h) {
        if (!isAudit(h.getType(), h.getTransaction())) return;
        InvAudit audit = resolve(context, null, h.getRefCode());
        Snapshot snapshot = snapshot(context, audit, h.getId());
        List<InvTransactionDTO> rows = saved(context, h.getId()).stream()
                .filter(t -> !Integer.valueOf(0).equals(t.getStatus())).map(AuditAdjustmentService::toDTO).toList();
        if (rows.isEmpty()) throw new BusinessException(inv_header_validate_required_transaction);
        Set<String> postable = accounts.loadPostableAccountCodes(context, "AUDIT.submit/approve");
        // Khong ghi lai gia/tai khoan o buoc workflow; kiem snapshot da luu de chan du lieu cu sai.
        validateRows(context, audit, h.getTransaction(), rows, snapshot, false, new LinkedHashMap<>(), null, postable, Set.of());
    }

    /** Huy/tu choi van khoa cung nguon; trang thai header la so han muc nen khong co bo dem rieng. */
    public void lockReference(RequestContext context, InvHeader h) {
        if (isAudit(h.getType(), h.getTransaction())) resolve(context, null, h.getRefCode());
    }

    private InvAudit resolve(RequestContext context, Long id, String code) {
        List<InvAudit> matches = id == null ? audits.findByCompanyIdAndCode(context.getCompanyId(), code) : List.of();
        if (id == null && matches.size() != 1) throw new BusinessException(inv_audit_validate_reference, code);
        Long resolvedId = id == null ? matches.getFirst().getId() : id;
        redisLockService.acquireTransactionLock(RedisLockService.LockKeyBuilder.audit(context.getCompanyId(), resolvedId));
        InvAudit audit = audits.findByCompanyIdAndId(context.getCompanyId(), resolvedId).orElseThrow(
                () -> new BusinessException(inv_audit_validate_reference, resolvedId));
        if (!Integer.valueOf(ApplicationConstants.STATUS_APPROVED).equals(audit.getStatus())
                || (code != null && !code.isBlank() && !code.equals(audit.getCode())))
            throw new BusinessException(inv_audit_validate_reference, code == null ? resolvedId : code);
        return audit;
    }

    private List<InvTransaction> saved(RequestContext context, Long headerId) {
        try (var stream = transactions.findByCompanyIdAndInvHeaderId(context.getCompanyId(), headerId)) {
            return stream.toList();
        }
    }

    private Snapshot snapshot(RequestContext context, InvAudit audit, Long excludeId) {
        List<InvAuditDetail> lines = details.findByCompanyIdAndAuditIdOrderById(context.getCompanyId(), audit.getId());
        Set<Long> lotIds = lines.stream().map(InvAuditDetail::getLotId).filter(Objects::nonNull).collect(Collectors.toSet());
        Set<Long> itemIds = lines.stream().map(InvAuditDetail::getItemId).filter(Objects::nonNull).collect(Collectors.toSet());
        Map<Long, LotMaster> lotMap;
        Map<Long, Item> itemMap;
        try (var stream = lots.findByCompanyIdAndIdIn(context.getCompanyId(), lotIds)) {
            lotMap = stream.collect(Collectors.toMap(LotMaster::getId, Function.identity()));
        }
        try (var stream = items.findByCompanyIdAndIds(context.getCompanyId(), itemIds)) {
            itemMap = stream.collect(Collectors.toMap(Item::getId, Function.identity()));
        }
        Snapshot s = new Snapshot(lines, lotMap, itemMap);
        for (InvTransactionRepo.AuditAdjustmentUsage usage : transactions.findAuditAdjustmentUsage(context.getCompanyId(), audit.getCode(), excludeId)) {
            InvAuditDetail detail = find(s, usage.getDetailId(), usage.getItemId(), null, usage.getLotCode());
            // Khong doan nguon cua giao dich lich su: du lieu mo ho phai duoc sua truoc khi nhan them.
            if (detail == null) throw new BusinessException(inv_audit_validate_row, audit.getCode(), usage.getHeaderCode());
            BigDecimal qty = convert(context, detail, usage.getUnit(), usage.getQuantity());
            s.used.computeIfAbsent(detail.getId(), ignored -> new Used()).add(usage.getStatus(), qty, usage.getHeaderCode());
        }
        return s;
    }

    private void validateRows(RequestContext context, InvAudit audit, String direction, List<InvTransactionDTO> rows,
                              Snapshot s, boolean show, Map<Long, List<InfoMessageDTO>> errors,
                              TransCoaDTO coa, Set<String> postable, Set<InvTransactionDTO> normalizeRows) {
        Map<Long, BigDecimal> requested = new HashMap<>();
        Map<Long, List<InvTransactionDTO>> grouped = new LinkedHashMap<>();
        for (InvTransactionDTO row : rows) {
            if (!present(row.getLotCode()) && row.getLotId() != null && s.lots.containsKey(row.getLotId()))
                row.setLotCode(s.lots.get(row.getLotId()).getCode());
            InvAuditDetail d = find(s, row.getAuditDetailId() != null ? row.getAuditDetailId() : row.getRefId(),
                    row.getItemId(), row.getItemCode(), row.getLotCode());
            LotMaster lot = d == null ? null : s.lots.get(d.getLotId());
            Item item = d == null ? null : s.items.get(d.getItemId());
            if (d == null || lot == null || item == null || d.getDiscrepancy() == null
                    || d.getDiscrepancy().signum() == 0 || d.getUnitCost() == null || d.getUnitCost().signum() < 0
                    || !Objects.equals(audit.getSiteId(), lot.getSiteId())
                    || !Objects.equals(audit.getWarehouseId(), lot.getWarehouseId())
                    || !Objects.equals(d.getItemId(), lot.getItemId())
                    || ("ADJ-IN".equals(direction) != (d.getDiscrepancy().signum() > 0))) {
                error(show, errors, row, "auditDetailId", inv_audit_validate_row, audit.getCode(), row.getAuditDetailId());
                continue;
            }
            // ID tham chieu va ma gui kem phai dong nhat, khong am tham doi hang/lo cua UI.
            if ((row.getItemId() != null && !row.getItemId().equals(d.getItemId()))
                    || (present(row.getItemCode()) && !row.getItemCode().equals(item.getCode()))
                    || (present(row.getLotCode()) && !row.getLotCode().equals(lot.getCode()))
                    || (row.getSiteId() != null && !row.getSiteId().equals(lot.getSiteId()))
                    || (row.getWarehouseId() != null && !row.getWarehouseId().equals(lot.getWarehouseId()))
                    || (row.getLocationId() != null && !row.getLocationId().equals(lot.getLocationId()))) {
                error(show, errors, row, "auditDetailId", inv_audit_validate_row, audit.getCode(), d.getId());
                continue;
            }
            BigDecimal qty;
            try {
                qty = convert(context, d, row.getUnit(), row.getQuantity());
            } catch (BusinessException ex) {
                error(show, errors, row, "quantity", inv_audit_validate_row, audit.getCode(), d.getId());
                continue;
            }
            if (qty.signum() <= 0) {
                error(show, errors, row, "quantity", transaction_validate_not_blank_quantity);
                continue;
            }
            BigDecimal amount = qty.multiply(d.getUnitCost());
            if (normalizeRows.contains(row)) {
                row.setAuditDetailId(d.getId());
                row.setRefId(d.getId());
                row.setRefHeaderCode(audit.getCode());
                row.setItemId(d.getItemId());
                row.setItemCode(item.getCode());
                row.setLotId(lot.getId());
                row.setLotCode(lot.getCode());
                row.setSiteCode(null);
                row.setWarehouseCode(null);
                row.setLocationCode(null);
                row.setSiteId(lot.getSiteId());
                row.setWarehouseId(lot.getWarehouseId());
                row.setLocationId(lot.getLocationId());
                row.setUnit(d.getUnit());
                row.setQuantity(qty);
                row.setUnitCost(d.getUnitCost());
                row.setTotalAmount(amount);
                // Catalog/gia dich danh do UI gui khong duoc thay doi snapshot kiem ke.
                row.setLotMasterDTOs(new ArrayList<>());
                applyAccounts(direction, row, item, coa);
            } else if (row.getUnitCost() == null || row.getUnitCost().compareTo(d.getUnitCost()) != 0
                    || row.getTotalAmount() == null || row.getTotalAmount().compareTo(amount) != 0
                    || (present(row.getRefHeaderCode()) && !Objects.equals(row.getRefHeaderCode(), audit.getCode()))) {
                error(show, errors, row, "totalAmount", inv_audit_validate_snapshot, audit.getCode(), d.getId());
                continue;
            }
            if (!present(row.getDebit()) || !present(row.getCredit())
                    || !accounts.findInvalidCodes(Arrays.asList(row.getDebit(), row.getCredit()), postable).isEmpty()) {
                error(show, errors, row, "accounting", inv_audit_validate_snapshot, audit.getCode(), d.getId());
                continue;
            }
            requested.merge(d.getId(), qty, BigDecimal::add);
            grouped.computeIfAbsent(d.getId(), ignored -> new ArrayList<>()).add(row);
        }
        // Kiem tong mot lan moi dong nguon; tat ca movement trung nguon deu nhan loi row.
        for (var entry : grouped.entrySet()) {
            InvAuditDetail d = s.byId.get(entry.getKey());
            Used used = s.used.getOrDefault(d.getId(), new Used());
            BigDecimal remaining = d.getDiscrepancy().abs().subtract(used.approved).subtract(used.pending);
            if (requested.get(d.getId()).compareTo(remaining) > 0) {
                for (InvTransactionDTO row : entry.getValue()) {
                    error(show, errors, row, "quantity", inv_audit_validate_limit,
                            audit.getCode(), d.getId(), row.getLotCode(), d.getDiscrepancy().abs(), used.approved,
                            used.pending, remaining, requested.get(d.getId()), d.getUnit(), used.documents);
                }
            }
        }
    }

    private void applyAccounts(String direction, InvTransactionDTO row, Item item, TransCoaDTO coa) {
        boolean increase = "ADJ-IN".equals(direction);
        int side = increase ? ApplicationConstants.AccountType.CREDIT.getValue() : ApplicationConstants.AccountType.DEBIT.getValue();
        List<String> codes = coa == null || coa.getItems() == null ? List.of() : coa.getItems().stream()
                .filter(a -> Objects.equals(a.getAccountRefType(), side)).map(a -> a.getAccountCode())
                .filter(AuditAdjustmentService::present).distinct().toList();
        // Cau hinh nhieu tai khoan cung chieu khong du thong tin de tu chon nen tra loi, khong lay dong dau.
        String adjustAccount = codes.size() == 1 ? codes.getFirst() : null;
        row.setDebit(increase ? item.getAccountId() : adjustAccount);
        row.setCredit(increase ? adjustAccount : item.getAccountId());
        row.setCoaId(coa == null ? null : coa.getCoaId());
        row.setSobId(coa == null ? null : coa.getSetOfBooksId());
    }

    private BigDecimal convert(RequestContext context, InvAuditDetail d, String unit, BigDecimal qty) {
        if (qty == null || qty.signum() <= 0 || (unit != null && unit.isBlank()))
            throw new BusinessException(transaction_validate_not_blank_quantity);
        if (unit == null || unit.equals(d.getUnit())) return qty;
        return exchanges.convertQuantity(context, d.getItemId(), unit, d.getUnit(), qty);
    }

    private static boolean present(String value) {
        return value != null && !value.isBlank();
    }

    private static InvAuditDetail find(Snapshot s, Long id, Long itemId, String itemCode, String lotCode) {
        if (id != null) return s.byId.get(id);
        List<InvAuditDetail> matches = s.byKey.getOrDefault(itemId != null ? itemId + ":" + lotCode : itemCode + ":" + lotCode, List.of());
        return matches.size() == 1 ? matches.getFirst() : null;
    }

    private static void error(boolean show, Map<Long, List<InfoMessageDTO>> errors, InvTransactionDTO row,
                              String field, ApplicationConstants.ValidationCode code, Object... args) {
        ValidateUtils.handleInfoMessages(show, errors, row.getCheckId() != null ? row.getCheckId() : row.getId(), field, code, args);
    }

    private static InvTransactionDTO toDTO(InvTransaction t) {
        return InvTransactionDTO.builder().id(t.getId()).checkId(t.getId()).refId(t.getRefId())
                .refHeaderCode(t.getRefHeaderCode()).itemId(t.getItemId()).lotId(t.getLotId())
                .siteId(t.getSiteId()).warehouseId(t.getWarehouseId()).locationId(t.getLocationId())
                .quantity(t.getQuantity()).unit(t.getUnit()).unitCost(t.getUnitCost()).totalAmount(t.getTotalAmount())
                .debit(t.getDebit()).credit(t.getCredit()).build();
    }

    /** Han muc da su dung: phieu da duyet va phieu dang cho duyet. */
    static class Used {
        BigDecimal approved = BigDecimal.ZERO, pending = BigDecimal.ZERO;
        Set<String> documents = new LinkedHashSet<>();
        void add(Integer status, BigDecimal qty, String code) {
            if (Integer.valueOf(1).equals(status)) {
                approved = approved.add(qty);
            } else {
                pending = pending.add(qty);
            }
            documents.add(code);
        }
    }

    /** Du lieu nguon tai thoi diem validate; tai mot lan de tranh query trong vong lap. */
    private static class Snapshot {
        final Map<Long, InvAuditDetail> byId = new HashMap<>();
        final Map<String, List<InvAuditDetail>> byKey = new HashMap<>();
        final Map<Long, LotMaster> lots;
        final Map<Long, Item> items;
        final Map<Long, Used> used = new HashMap<>();
        Snapshot(List<InvAuditDetail> lines, Map<Long, LotMaster> lots, Map<Long, Item> items) {
            this.lots = lots;
            this.items = items;
            for (InvAuditDetail d : lines) {
                byId.put(d.getId(), d);
                LotMaster lot = lots.get(d.getLotId());
                Item item = items.get(d.getItemId());
                if (lot != null && item != null) {
                    byKey.computeIfAbsent(d.getItemId() + ":" + lot.getCode(), ignored -> new ArrayList<>()).add(d);
                    byKey.computeIfAbsent(item.getCode() + ":" + lot.getCode(), ignored -> new ArrayList<>()).add(d);
                }
            }
        }
    }
}
