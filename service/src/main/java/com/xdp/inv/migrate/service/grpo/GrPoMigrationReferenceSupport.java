package com.xdp.inv.migrate.service.grpo;

import com.xdp.inv.handler.sync.gr.GrSyncHandler;
import com.xdp.inv.model.InvHeader;
import com.xdp.inv.service.GrPoRefService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.utils.MapperUtils;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_po.sdk.api.SharedGrHeaderAPI;
import com.xdp.scm_po.sdk.api.SharedGrTransactionAPI;
import com.xdp.scm_po.sdk.api.SharedRefUsagePoAPI;
import com.xdp.scm_po.sdk.dto.GrHeaderDTO;
import com.xdp.scm_po.sdk.dto.GrTransactionDTO;
import com.xdp.scm_po.sdk.dto.RefUsagePoDTO;
import io.vertx.core.json.JsonArray;
import io.vertx.core.json.JsonObject;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.BeanWrapper;
import org.springframework.beans.BeanWrapperImpl;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.beans.PropertyDescriptor;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.Date;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.IntConsumer;
import java.util.stream.Collectors;

import static com.xdp.scm_inv.sdk.utils.ApplicationConstants.*;

/** Cau noi migrate va runtime GR-PO; PO chi duoc doc/ghi qua SDK API. */
@Service
@Slf4j
@RequiredArgsConstructor
public class GrPoMigrationReferenceSupport {
    private final SharedGrHeaderAPI headers;
    private final SharedGrTransactionAPI transactions;
    private final SharedRefUsagePoAPI usages;
    private final GrPoRefService references;
    private final GrSyncHandler syncHandler;
    private final NamedParameterJdbcTemplate jdbc;

    /** Dung chung khoa tenant voi runtime de migrate khong tranh luong voi thao tac keo GR. */
    public void lock(RequestContext context) {
        references.lock(context);
    }

    /** Doc GR da duyet qua PO API; syncAuto va inventorySynced khong loai nguon con kha dung. */
    public List<Map<String, Object>> sourceHeaders(Long companyId, Collection<String> codes) {
        RequestContext context = RequestContext.of(companyId, "system");
        List<GrHeaderDTO> result = new ArrayList<>();
        if (codes != null && !codes.isEmpty()) {
            List<String> all = codes.stream().filter(Objects::nonNull).map(String::trim)
                    .filter(code -> !code.isEmpty()).distinct().toList();
            for (int start = 0; start < all.size(); start += 200) {
                result.addAll(headers.getByCodes(context,
                        new HashSet<>(all.subList(start, Math.min(start + 200, all.size())))));
            }
        } else {
            int page = 0;
            List<GrHeaderDTO> batch;
            do {
                batch = headers.inventoryReferences(context, null, null, page++, 200);
                result.addAll(batch);
            } while (batch.size() == 200);
        }
        return result.stream().filter(h -> Objects.equals(h.getStatus(), STATUS_APPROVED))
                .filter(h -> !TransactionType.GI_RET.getValue().equals(h.getTransType()))
                .filter(h -> !TransactionType.GI.getValue().equals(h.getTransaction()))
                .filter(h -> !h.getCode().toUpperCase(Locale.ROOT).startsWith("RTV"))
                .sorted(Comparator.comparing(GrHeaderDTO::getCode)).map(this::sourceRow).toList();
    }

    public List<Map<String, Object>> sourceLines(Long companyId, List<Long> headerIds) {
        if (headerIds == null || headerIds.isEmpty()) {
            return List.of();
        }
        RequestContext context = RequestContext.of(companyId, "system");
        Set<Long> ids = new HashSet<>(headerIds);
        List<String> codes = sourceHeaders(companyId, List.of()).stream()
                .filter(row -> ids.contains(row.get("id"))).map(row -> (String) row.get("code")).toList();
        List<GrTransactionDTO> result = new ArrayList<>();
        // Lay dong hieu luc theo batch, tranh API cu tra ca giao dich da huy.
        for (int start = 0; start < codes.size(); start += 200) {
            result.addAll(transactions.inventoryLines(context,
                    new HashSet<>(codes.subList(start, Math.min(start + 200, codes.size())))));
        }
        return result.stream().sorted(Comparator.comparing(GrTransactionDTO::getHeaderId)
                .thenComparing(GrTransactionDTO::getId)).map(this::sourceRow).toList();
    }

    /** Batch nguồn gốc cho báo cáo usage; vòng tính không gọi PO theo từng refId. */
    public Map<Long, Map<String, Object>> sourceLinesByIds(RequestContext context, Set<Long> ids) {
        List<Long> selected = new ArrayList<>(ids);
        Map<Long, Map<String, Object>> result = new LinkedHashMap<>();
        for (int start = 0; start < selected.size(); start += 200) {
            Set<Long> batch = new HashSet<>(selected.subList(start, Math.min(start + 200, selected.size())));
            List<GrTransactionDTO> rows = transactions.getByIds(context, batch);
            for (GrTransactionDTO row : rows) {
                result.put(row.getId(), sourceRow(row));
            }
        }
        return result;
    }

    public Map<String, Object> sourceLine(Long companyId, Long id) {
        return transactions.getByIds(RequestContext.of(companyId, "system"), Set.of(id)).stream()
                .findFirst().map(this::sourceRow).orElse(Map.of());
    }

    /** Giu BigDecimal va chuyen Instant sang Date de tai su dung thuat toan migrate cu. */
    private Map<String, Object> sourceRow(Object source) {
        Map<String, Object> row = new LinkedHashMap<>();
        BeanWrapper bean = new BeanWrapperImpl(source);
        for (PropertyDescriptor property : bean.getPropertyDescriptors()) {
            String key = property.getName();
            if ("class".equals(key) || !bean.isReadableProperty(key)) {
                continue;
            }
            Object value = bean.getPropertyValue(key);
            String column = key.replaceAll("([a-z0-9])([A-Z])", "$1_$2").toLowerCase(Locale.ROOT);
            if (value instanceof Instant instant) {
                value = Date.from(instant);
            }
            row.put(column, value);
        }
        return row;
    }

    /** Nhanh thu cong dung runtime de giu scope GR goc va khong sinh ton/usage cho nhap. */
    public void syncDraft(RequestContext context, String code) {
        GrHeaderDTO source = headers.getByCode(context, code);
        InvHeaderDTO header = MapperUtils.copy(source, new InvHeaderDTO());
        header.setSyncAuto(false);
        header.setTransType(TransactionType.GR_PO.getValue());
        List<GrTransactionDTO> lines = transactions.inventoryLines(context, Set.of(code));
        Map<String, Object> response = syncHandler.processSync(context, header, new JsonArray(lines));
        if (response == null || "error".equals(response.get("status"))) {
            throw new BusinessException("Không thể tạo phiếu kho nháp từ GR " + code
                    + ". Vui lòng kiểm tra dữ liệu nguồn và lỗi đồng bộ.");
        }
    }

    /** Chi bao sync thanh cong sau commit; rollback phai bao PO chua sync. */
    public void attempt(RequestContext context, Collection<String> codes) {
        onCompletion(status -> report(context, codes, status == TransactionSynchronization.STATUS_COMMITTED));
    }

    public void draftAttempt(RequestContext context, String code) {
        // Tao nhap khong phai phe duyet; ca thanh cong va loi deu chua sync hoan tat.
        onCompletion(status -> report(context, List.of(code), false));
    }

    public void reportAfterCommit(RequestContext context, Collection<String> codes, boolean synced) {
        onCompletion(status -> {
            if (status == TransactionSynchronization.STATUS_COMMITTED) {
                report(context, codes, synced);
            }
        });
    }

    private void report(RequestContext context, Collection<String> codes, boolean synced) {
        for (String code : new LinkedHashSet<>(codes)) {
            try {
                headers.updateInventorySync(context, code, synced);
            } catch (RuntimeException failure) {
                log.error("Migration GR-PO callback failed for {}", code, failure);
            }
        }
    }

    /** Ghi usage sau validation; neu INV rollback thi go dung lan ghi qua PO API. */
    public void writeUsage(List<MapSqlParameterSource> rows) {
        if (rows.isEmpty()) {
            return;
        }
        MapSqlParameterSource first = rows.getFirst();
        RequestContext context = RequestContext.of(
                (Long) first.getValue("companyId"), (String) first.getValue("updateBy"));
        List<RefUsagePoDTO> refs = rows.stream().<RefUsagePoDTO>map(row -> RefUsagePoDTO.builder()
                .sourceType((String) row.getValue("sourceType"))
                .sourceCode((String) row.getValue("sourceCode"))
                .sourceTransId((Long) row.getValue("sourceTransId"))
                .targetType((String) row.getValue("targetType"))
                .targetCode((String) row.getValue("targetCode"))
                .targetTransId((Long) row.getValue("targetTransId"))
                .targetItemId((Long) row.getValue("targetItemId"))
                .quantity((BigDecimal) row.getValue("quantity"))
                .unit((String) row.getValue("unit"))
                .build()).toList();
        // Kiem tra scope va nhap khac bang cung validator cua runtime truoc khi ghi usage.
        Map<Long, String> receiptIds = new LinkedHashMap<>();
        rows.forEach(row -> receiptIds.put(
                (Long) row.getValue("invHeaderId"), (String) row.getValue("sourceCode")));
        receiptIds.forEach((id, code) -> validateReceipt(context, id, code, receiptLines(context, id)));
        onCompletion(status -> {
            if (status == TransactionSynchronization.STATUS_ROLLED_BACK) {
                usages.releaseOther(context, refs);
            }
        });
        usages.processSaveOther(context, refs);
    }

    private List<InvTransactionDTO> receiptLines(RequestContext context, Long id) {
        // Doc JDBC cung transaction; cac dong vua insert chua commit van duoc kiem tra.
        return jdbc.getJdbcTemplate().execute((ConnectionCallback<List<InvTransactionDTO>>)
                connection -> references.receiptLines(connection, context, id));
    }

    private void validateReceipt(RequestContext context, Long id, String sourceCode, List<InvTransactionDTO> lines) {
        InvHeader header = InvHeader.builder()
                .id(id)
                .code(lines.isEmpty() ? sourceCode : lines.getFirst().getHeaderCode())
                .transType(TransactionType.GR_PO.getValue())
                .data(Map.of(GR_PO_SOURCE_CODE, sourceCode))
                .build();
        references.validate(context, header, lines);
    }

    public record Comparison(List<Map<String, Object>> rows, List<Map<String, Object>> extraRows,
                             List<String> skipped) { }

    /** Chi sua toan bo nguon cho phieu auto; luong thu cong duoc phep nhap mot phan. */
    public void requireAutomaticReceipt(Map<String, Object> source, Map<String, Object> receipt) {
        if (!automaticReceipt(source, receipt)) {
            throw new BusinessException("Chỉ đối soát toàn bộ nguồn bằng migrate cho phiếu GR-PO tự động. "
                    + "Phiếu thủ công hoặc nhập một phần phải xử lý qua luồng chứng từ kho.");
        }
    }

    // Metadata luu tren phieu kho la che do tai luc nhan; legacy moi fallback ve GR nguon.
    boolean automaticReceipt(Map<String, Object> source, Map<String, Object> receipt) {
        Object raw = receipt.get("data");
        JsonObject data = raw instanceof Map<?, ?> ? JsonObject.mapFrom(raw)
                : raw == null ? new JsonObject() : new JsonObject(raw.toString());
        return !Boolean.TRUE.equals(data.getBoolean(GR_PO_MANUAL))
                && Objects.equals(source.get("code"), receipt.get("code"))
                && !Boolean.FALSE.equals(data.containsKey(GR_PO_SYNC_AUTO)
                    ? data.getBoolean(GR_PO_SYNC_AUTO) : source.get("sync_auto"))
                && (!data.containsKey(GR_PO_SOURCE_CODE)
                    || Objects.equals(data.getString(GR_PO_SOURCE_CODE), source.get("code")));
    }

    /** Doi soat theo header va ref_id; phieu thu cong/nhap mot phan khong bi ep ve toan bo nguon. */
    public Comparison compare(RequestContext context, List<String> codes) {
        List<Map<String, Object>> sources = sourceHeaders(context.getCompanyId(), codes);
        List<Map<String, Object>> rows = new ArrayList<>();
        List<Map<String, Object>> extras = new ArrayList<>();
        List<String> skipped = new ArrayList<>();
        if (sources.isEmpty()) {
            return new Comparison(rows, extras, skipped);
        }
        List<String> sourceCodes = sources.stream().map(h -> (String) h.get("code")).toList();
        List<Map<String, Object>> receipts = jdbc.queryForList("""
                SELECT id, code, status, data, total_amount, trans_date, document_date, version
                FROM scm_inv_service.inv_header
                WHERE company_id=:cid AND application=:app AND code IN (:codes)
                  AND trans_type=:type AND status<>:inactive
                """, Map.of("cid", context.getCompanyId(), "app", Application.scm_po_service.getValue(),
                "codes", sourceCodes, "type", TransactionType.GR_PO.getValue(), "inactive", STATUS_INACTIVE));
        // Chi chon phieu auto da duyet; giu nguyen nhap, pending va luong keo tay.
        Map<String, Map<String, Object>> sourceByCode = sources.stream().collect(Collectors.toMap(
                h -> (String) h.get("code"), h -> h));
        List<Map<String, Object>> eligible = receipts.stream().filter(receipt -> {
            boolean allowed = Objects.equals(receipt.get("status"), STATUS_APPROVED)
                    && automaticReceipt(sourceByCode.get(receipt.get("code")), receipt);
            if (!allowed) {
                skipped.add((String) receipt.get("code"));
            }
            return allowed;
        }).toList();
        if (eligible.isEmpty()) {
            return new Comparison(rows, extras, skipped);
        }
        List<Map<String, Object>> localLines = jdbc.queryForList("""
                SELECT t.*, (NOT EXISTS (SELECT 1 FROM scm_inv_service.lot_transaction lt
                    WHERE lt.company_id=t.company_id AND lt.inv_transaction_id=t.id)
                  OR EXISTS (SELECT 1 FROM scm_inv_service.lot_transaction lt
                    WHERE lt.company_id=t.company_id AND lt.inv_transaction_id=t.id
                      AND (lt.inv_header_id IS NULL OR lt.item_id IS NULL OR lt.site_id IS NULL
                        OR lt.warehouse_id IS NULL OR lt.quantity IS NULL OR lt.unit IS NULL
                        OR lt.unit_cost IS NULL))) AS lot_transaction_needs_repair
                FROM scm_inv_service.inv_transaction t
                WHERE t.company_id=:cid AND t.inv_header_id IN (:ids) AND t.status=:active
                """, Map.of("cid", context.getCompanyId(), "active", STATUS_APPROVED,
                "ids", eligible.stream().map(h -> h.get("id")).toList()));
        List<Map<String, Object>> sourceLines = sourceLines(context.getCompanyId(), eligible.stream()
                .map(h -> (Long) sourceByCode.get(h.get("code")).get("id")).toList());
        // Lap chi muc mot lan de tranh quet toan bo giao dich cho tung phieu.
        Map<Object, List<Map<String, Object>>> localByHeader = localLines.stream()
                .collect(Collectors.groupingBy(t -> t.get("inv_header_id")));
        Map<Object, List<Map<String, Object>>> sourceByHeader = sourceLines.stream()
                .collect(Collectors.groupingBy(t -> t.get("header_id")));
        for (Map<String, Object> receipt : eligible) {
            Map<String, Object> source = sourceByCode.get(receipt.get("code"));
            List<Map<String, Object>> receiptLines = localByHeader.getOrDefault(receipt.get("id"), List.of());
            List<Map<String, Object>> lines = sourceByHeader.getOrDefault(source.get("id"), List.of());
            Set<Object> sourceIds = lines.stream().map(t -> t.get("id")).collect(Collectors.toSet());
            Map<Object, List<Map<String, Object>>> localBySourceId = receiptLines.stream()
                    .filter(t -> t.get("ref_id") != null && Objects.equals(t.get("ref_header_code"), source.get("code")))
                    .collect(Collectors.groupingBy(t -> t.get("ref_id")));
            for (Map<String, Object> line : lines) {
                List<Map<String, Object>> matches = localBySourceId.getOrDefault(line.get("id"), List.of());
                // Dong tham chieu trung khong duoc am tham ghi de bang dong dau tien.
                if (matches.size() > 1) {
                    matches.subList(1, matches.size()).forEach(t -> extras.add(extraRow(source, t)));
                }
                Map<String, Object> local = matches.isEmpty() ? Map.of() : matches.getFirst();
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("gr_code", source.get("code"));
                row.put("source_header_total", source.get("total_amount"));
                row.put("inventory_header_id", receipt.get("id"));
                row.put("inventory_header_total", receipt.get("total_amount"));
                row.put("source_receipt_date", source.get("document_date") == null
                        ? source.get("trans_date") : source.get("document_date"));
                row.put("inventory_trans_date", receipt.get("trans_date"));
                row.put("inventory_header_version", receipt.get("version"));
                row.put("gr_transaction_id", line.get("id"));
                for (String key : List.of("item_id", "site_id", "warehouse_id", "quantity", "unit",
                        "unit_cost", "final_unit_cost", "total_amount")) {
                    row.put("source_" + key, line.get(key));
                }
                if (row.get("source_site_id") == null) {
                    row.put("source_site_id", source.get("site_id"));
                }
                row.put("inv_transaction_id", local.get("id"));
                row.put("inv_header_id", receipt.get("id"));
                for (String key : List.of("item_id", "site_id", "warehouse_id", "quantity", "unit",
                        "unit_cost", "total_amount")) {
                    row.put("inv_" + key, local.get(key));
                }
                row.put("lot_id", local.get("lot_id"));
                row.put("inv_version", local.get("version"));
                row.put("lot_transaction_needs_repair", local.get("lot_transaction_needs_repair"));
                rows.add(row);
            }
            receiptLines.stream().filter(t -> Objects.equals(t.get("inv_header_id"), receipt.get("id"))
                    && (!sourceIds.contains(t.get("ref_id")) || !Objects.equals(t.get("ref_header_code"), source.get("code"))))
                    .forEach(t -> extras.add(extraRow(source, t)));
        }
        return new Comparison(rows, extras, skipped);
    }

    private Map<String, Object> extraRow(Map<String, Object> source, Map<String, Object> transaction) {
        Map<String, Object> extra = new LinkedHashMap<>();
        extra.put("gr_code", source.get("code"));
        extra.put("inv_transaction_id", transaction.get("id"));
        extra.put("gr_transaction_id", transaction.get("ref_id"));
        return extra;
    }

    /** API PO tu quy doi base quantity, migrate khong tu gan base=quantity. */
    public void refreshUsage(RequestContext context, Set<Long> headerIds) {
        if (headerIds.isEmpty()) {
            return;
        }
        List<InvTransactionDTO> lines = new ArrayList<>();
        // Resync cung phai tinh ca nhap cua phieu khac, khong chi usage da gui duyet.
        for (Long id : headerIds) {
            List<InvTransactionDTO> receipt = receiptLines(context, id);
            if (!receipt.isEmpty()) {
                validateReceipt(context, id, receipt.getFirst().getRefHeaderCode(), receipt);
            }
            lines.addAll(receipt);
        }
        List<RefUsagePoDTO> updated = references.toUsages(lines);
        if (updated.isEmpty()) {
            return;
        }
        Set<String> codes = updated.stream().map(RefUsagePoDTO::getSourceCode).collect(Collectors.toSet());
        Set<Long> targetIds = updated.stream().map(RefUsagePoDTO::getTargetTransId).collect(Collectors.toSet());
        // Lay usage cu truoc khi thay the, khong dung so luong moi de bu lai khi rollback.
        List<RefUsagePoDTO> previous = readUsages(context, codes).stream()
                .filter(ref -> TransactionType.INV_GR.getValue().equals(ref.getTargetType())
                        && targetIds.contains(ref.getTargetTransId())).toList();
        // Go ban ghi moi va khoi phuc dung snapshot cu neu phan cap nhat kho bi rollback.
        onCompletion(status -> {
            if (status == TransactionSynchronization.STATUS_ROLLED_BACK) {
                usages.releaseOther(context, updated);
                if (!previous.isEmpty()) {
                    usages.processSaveOther(context, previous);
                }
            }
        });
        usages.processSaveOther(context, updated);
    }

    /** Go dung usage cua receipt, giu snapshot de khoi phuc neu transaction INV that bai. */
    public Set<String> releaseReceipts(RequestContext context, List<Long> headerIds) {
        if (headerIds.isEmpty()) {
            return Set.of();
        }
        List<Map<String, Object>> local = jdbc.queryForList("""
                SELECT h.code, t.id AS target_trans_id, t.ref_header_code FROM scm_inv_service.inv_header h
                JOIN scm_inv_service.inv_transaction t ON t.inv_header_id=h.id AND t.company_id=h.company_id
                WHERE h.company_id=:cid AND h.id IN (:ids) AND t.ref_header_code IS NOT NULL
                """, Map.of("cid", context.getCompanyId(), "ids", headerIds));
        Set<String> receipts = local.stream().map(row -> (String) row.get("code")).collect(Collectors.toSet());
        Set<Long> targetIds = local.stream().map(row -> ((Number) row.get("target_trans_id")).longValue())
                .collect(Collectors.toSet());
        List<String> sources = local.stream().map(row -> (String) row.get("ref_header_code")).distinct().toList();
        // Ket hop loai, ma receipt va ID dong de khong go usage cua phieu khac.
        List<RefUsagePoDTO> refs = readUsages(context, sources).stream()
                .filter(ref -> TransactionType.INV_GR.getValue().equals(ref.getTargetType())
                        && TransactionType.GR.getValue().equals(ref.getSourceType())
                        && targetIds.contains(ref.getTargetTransId()) && receipts.contains(ref.getTargetCode())).toList();
        if (!refs.isEmpty()) {
            onCompletion(status -> {
                if (status == TransactionSynchronization.STATUS_ROLLED_BACK) {
                    usages.processSaveOther(context, refs);
                }
            });
            usages.releaseOther(context, refs);
        }
        reportAfterCommit(context, sources, false);
        return new LinkedHashSet<>(sources);
    }

    private List<RefUsagePoDTO> readUsages(RequestContext context, Collection<String> sourceCodes) {
        List<String> codes = sourceCodes.stream().distinct().toList();
        List<RefUsagePoDTO> result = new ArrayList<>();
        // API PO gioi han 200 ma moi lan; rollback va resync dung chung cach chia batch.
        for (int start = 0; start < codes.size(); start += 200) {
            result.addAll(usages.inventoryUsages(context,
                    new HashSet<>(codes.subList(start, Math.min(start + 200, codes.size())))));
        }
        return result;
    }

    // API PO va DB INV khong chung transaction; callback nay phu trach bao ket qua va bu usage.
    private void onCompletion(IntConsumer action) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            throw new IllegalStateException("Migrate GR-PO phải chạy trong transaction.");
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCompletion(int status) {
                action.accept(status);
            }
        });
    }
}
