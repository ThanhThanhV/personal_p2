package com.xdp.inv.service;

import com.xdp.inv.model.InvHeader;
import com.xdp.inv.service.support.MdUnitConverter;
import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.scm_inv.sdk.utils.CodeValidator;
import com.xdp.inv.model.LogSyncData;
import com.xdp.inv.repository.LogSyncDataRepo;
import com.xdp.inv.dto.response.GrPoLineResponse.ProgressLine;
import com.xdp.inv.dto.response.GrPoLineResponse.ProgressAttempt;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.data.domain.PageRequest;

import java.time.Instant;
import java.math.BigDecimal;
import java.math.RoundingMode;

import com.xdp.inv.repository.custom.InvTransactionCustomRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_po.sdk.api.SharedGrHeaderAPI;
import com.xdp.scm_po.sdk.api.SharedGrTransactionAPI;
import com.xdp.scm_po.sdk.api.SharedRefUsagePoAPI;
import com.xdp.scm_po.sdk.dto.GrHeaderDTO;
import com.xdp.scm_po.sdk.dto.GrTransactionDTO;
import com.xdp.scm_po.sdk.dto.RefUsagePoDTO;
import io.vertx.core.json.JsonObject;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.jdbc.datasource.DataSourceUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.*;
import java.util.stream.Collectors;

import static com.xdp.scm_inv.sdk.utils.ApplicationConstants.*;

/**
 * Kiem tra chung luc luu va gui duyet; nhap chi doc inv_transaction, khong ghi ledger moi.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class GrPoRefService {

    static final String LOCK_SQL = "SELECT pg_advisory_xact_lock(hashtextextended('"
            + GR_PO_LOCK_NAMESPACE + "' || CAST(? AS text), 0))";

    private final SharedGrHeaderAPI headers;
    private final SharedGrTransactionAPI transactions;
    private final SharedRefUsagePoAPI usages;
    private final InvTransactionCustomRepo localTransactions;
    private final DataSource dataSource;
    private final LogSyncDataService progressLogService;
    private final LogSyncDataRepo progressLogs;

    public void lock(RequestContext context) {
        if (!TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException("GR-PO requires a Spring transaction");
        }

        Connection connection = DataSourceUtils.getConnection(dataSource);
        try {
            // Khoa transaction cung tenant, bao gom luu nhap/import/sync/gui duyet.
            // Khong can bang khoa rieng va khoa chi nha sau commit/rollback.
            try (PreparedStatement statement = connection.prepareStatement(LOCK_SQL)) {
                // PostgreSQL bam namespace va day du companyId thanh khoa bigint.
                // Khong ep ID ve int; cac instance phai cung dung cong thuc khoa nay.
                statement.setLong(1, context.getCompanyId());
                statement.execute();
            }
        } catch (SQLException e) {
            throw new DataAccessResourceFailureException("GR-PO reference lock failed", e);
        } finally {
            DataSourceUtils.releaseConnection(connection, dataSource);
        }
    }

    public void submit(RequestContext context, InvHeader header) {
        withConnection(context, header, true);
    }

    public Map<Long, GrTransactionDTO> validate(RequestContext context, InvHeader header,
                                                List<InvTransactionDTO> lines) {
        Connection connection = DataSourceUtils.getConnection(dataSource);
        try {
            return validate(connection, context, header, lines);
        } catch (SQLException e) {
            throw new DataAccessResourceFailureException("GR-PO reference query failed", e);
        } finally {
            DataSourceUtils.releaseConnection(connection, dataSource);
        }
    }

    public void release(RequestContext context, InvHeader header) {
        withConnection(context, header, false);
    }

    public void reportApprovalResult(RequestContext context, InvHeader header) {
        if (!supports(header)) {
            return;
        }

        Connection connection = DataSourceUtils.getConnection(dataSource);
        try {
            Set<String> codes = receiptLines(connection, context, header.getId()).stream()
                    .map(InvTransactionDTO::getRefHeaderCode).collect(Collectors.toSet());
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCompletion(int status) {
                    // Thu callback tat ca nguon, mot GR loi khong bo qua cac GR con lai.
                    for (String code : codes) {
                        try {
                            headers.updateInventorySync(context, code, status == STATUS_COMMITTED);
                        } catch (RuntimeException error) {
                            log.error("GR-PO inventory sync callback failed for {}", code, error);
                        }
                    }
                }
            });
        } catch (SQLException e) {
            throw new DataAccessResourceFailureException("GR-PO callback source query failed", e);
        } finally {
            DataSourceUtils.releaseConnection(connection, dataSource);
        }
    }

    private void withConnection(RequestContext context, InvHeader header, boolean submit) {
        if (!supports(header)) {
            return;
        }

        lock(context);
        Connection connection = DataSourceUtils.getConnection(dataSource);
        try {
            if (submit) {
                submit(connection, context, header);
            } else {
                release(connection, context, header);
            }
        } catch (SQLException e) {
            throw new DataAccessResourceFailureException("GR-PO reference query failed", e);
        } finally {
            DataSourceUtils.releaseConnection(connection, dataSource);
        }
    }

    public boolean supports(InvHeader header) {
        return TransactionType.GR_PO.getValue().equals(header.getTransType())
                && !RefType.DOCUMENT_CANCEL.getValue().equals(header.getRefType());
    }

    public String sourceCode(InvHeader header) {
        Object source = header.getData() == null ? null : header.getData().get(GR_PO_SOURCE_CODE);
        if (source instanceof String code && !code.isBlank()) {
            return code;
        }
        if (header.getData() != null && Boolean.TRUE.equals(header.getData().get(GR_PO_MANUAL))) {
            return null;
        }
        // Phieu dong bo cu giu cung ma GR, chua co metadata scope.
        if (Application.scm_po_service.getValue().equals(header.getApplication()) && header.getCode() != null) {
            return header.getCode();
        }
        return null;
    }

    /**
     * Tính theo dòng GR, không lấy usage PENDING làm lượng đã nhập. Caller đã nạp nguồn/Item theo batch.
     * Lưu nháp lấy số tạm; ghi sổ tính lại trong transaction hiện hữu rồi giữ nguyên khi đọc phiếu cũ.
     */
    public Map<Long, BigDecimal> receiptOrderQuantities(RequestContext context, Long ownHeaderId,
                                                        Map<Long, GrTransactionDTO> sources, Map<Long, ItemDTO> items) {
        Map<Long, Map<String, BigDecimal>> rates = new HashMap<>();
        Map<Long, BigDecimal> result = remainingGrBaseQuantities(context, ownHeaderId, sources, items, rates);
        for (GrTransactionDTO source : sources.values()) {
            result.computeIfPresent(source.getId(), (id, quantity) -> quantity
                    .divide(receiptUnitRate(items.get(source.getItemId()), source.getUnit(), rates), 8,
                            RoundingMode.HALF_UP));
        }
        return result;
    }

    @Transactional(readOnly = true)
    public Map<String, List<ProgressLine>> approvedProgressSnapshot(RequestContext context, Set<String> codes) {
        if (codes == null || codes.isEmpty() || codes.size() > 200
                || codes.stream().anyMatch(code -> code == null || code.isBlank() || code.length() > 50
                || !code.equals(code.trim()) || "#".equals(code))) {
            throw new BusinessException(ValidationCode.invalid_request);
        }
        Map<String, List<ProgressLine>> result = localTransactions.grPoApprovedProgress(context, codes);
        for (String code : codes) {
            result.computeIfAbsent(code, ignored -> List.of());
        }
        return result;
    }

    private Map<Long, BigDecimal> remainingGrBaseQuantities(RequestContext context, Long ownHeaderId,
                                                            Map<Long, GrTransactionDTO> sources,
                                                            Map<Long, ItemDTO> items,
                                                            Map<Long, Map<String, BigDecimal>> rates) {
        Map<Long, String> keys = new HashMap<>();
        Map<Long, BigDecimal> result = new HashMap<>();
        for (GrTransactionDTO source : sources.values()) {
            keys.put(source.getId(), source.getHeaderCode());
            result.put(source.getId(), source.getQuantity()
                    .multiply(receiptUnitRate(items.get(source.getItemId()), source.getUnit(), rates)));
        }
        for (ProgressLine row : localTransactions.grPoApprovedQuantities(context, ownHeaderId, keys)) {
            GrTransactionDTO source = sources.get(row.sourceTransId());
            BigDecimal base = row.quantity()
                    .multiply(receiptUnitRate(items.get(source.getItemId()), row.unit(), rates));
            result.computeIfPresent(source.getId(), (id, quantity) -> quantity.subtract(base));
        }
        return result;
    }

    public void captureReceiptOrderQuantities(RequestContext context, InvHeader header,
                                              Collection<InvTransactionDTO> lines, Map<Long, GrTransactionDTO> sources,
                                              Map<Long, ItemDTO> items) {
        if (!supports(header) || lines.isEmpty()) {
            return;
        }
        // GR cũ có thể thiếu headerCode; dòng Kho vẫn giữ mã nguồn đã được validate bằng headerId.
        Map<Long, BigDecimal> requested = new HashMap<>();
        Map<Long, GrTransactionDTO> requestedSources = new HashMap<>();
        Map<Long, Map<String, BigDecimal>> rates = new HashMap<>();
        for (InvTransactionDTO line : lines) {
            GrTransactionDTO source = sources.get(line.getRefId());
            if (source == null || !Objects.equals(source.getItemId(), line.getItemId())
                    || line.getQuantity() == null || line.getQuantity().signum() <= 0) {
                throw new BusinessException(ValidationCode.gr_po_reference_invalid);
            }
            requested.merge(source.getId(), line.getQuantity()
                    .multiply(receiptUnitRate(items.get(source.getItemId()), line.getUnit(), rates)), BigDecimal::add);
            if (source.getHeaderCode() == null || source.getHeaderCode().isBlank()) {
                source.setHeaderCode(line.getRefHeaderCode());
            }
            if (!Objects.equals(source.getHeaderCode(), line.getRefHeaderCode())) {
                throw new BusinessException(ValidationCode.gr_po_reference_invalid);
            }
            requestedSources.put(source.getId(), source);
        }
        Map<Long, BigDecimal> remaining =
                remainingGrBaseQuantities(context, header.getId(), requestedSources, items, rates);
        for (InvTransactionDTO line : lines) {
            GrTransactionDTO source = sources.get(line.getRefId());
            BigDecimal total = requested.remove(source.getId());
            if (total != null && total.compareTo(remaining.get(source.getId())) > 0) {
                throw new BusinessException(ValidationCode.transaction_validate_check_value_gr_quantity_exceed);
            }
            ItemDTO item = items.get(source.getItemId());
            BigDecimal quantity = remaining.get(source.getId())
                    .divide(receiptUnitRate(item, line.getUnit(), rates), 8, RoundingMode.HALF_UP);
            line.setReceiptOrderQuantity(quantity);
        }
    }

    private BigDecimal receiptUnitRate(ItemDTO item, String unit, Map<Long, Map<String, BigDecimal>> rates) {
        if (item == null || item.getUnit() == null || unit == null) {
            throw new BusinessException(ValidationCode.transaction_validate_not_found_quantity_exchange);
        }
        String baseUnit = CodeValidator.validateAndNormalizeUnit(item.getUnit());
        String normalized = CodeValidator.validateAndNormalizeUnit(unit);
        Map<String, BigDecimal> itemRates = rates.computeIfAbsent(item.getId(), id -> new HashMap<>());
        BigDecimal cached = itemRates.get(normalized);
        if (cached != null) {
            return cached;
        }
        BigDecimal rate = baseUnit.equals(normalized) ? BigDecimal.ONE
                : MdUnitConverter.convertAll(item, normalized, BigDecimal.ONE).get(baseUnit);
        if (rate == null || rate.signum() <= 0) {
            throw new BusinessException(ValidationCode.transaction_validate_not_found_quantity_exchange);
        }
        itemRates.put(normalized, rate);
        return rate;
    }

    public void captureReceiptOrderQuantities(RequestContext context, InvHeader header,
                                              List<InvTransactionDTO> lines, Map<Long, ItemDTO> items) {
        if (!supports(header) || lines.isEmpty()) {
            return;
        }
        // Duyệt tay dùng lại khóa ghi GR-PO của lưu/submit/sync; snapshot và ghi sổ cùng commit/rollback.
        lock(context);
        Set<String> codes = new HashSet<>();
        Set<Long> ids = new HashSet<>();
        for (InvTransactionDTO line : lines) {
            codes.add(line.getRefHeaderCode());
            ids.add(line.getRefId());
        }
        Map<Long, GrTransactionDTO> sources = transactions.inventoryLines(context, codes).stream()
                .filter(source -> ids.contains(source.getId()))
                .collect(Collectors.toMap(GrTransactionDTO::getId, source -> source));
        captureReceiptOrderQuantities(context, header, lines, sources, items);
    }

    public void preserveOrigin(InvHeader header) {
        if (!supports(header)) {
            return;
        }

        String source = sourceCode(header);
        if (source != null) {
            Map<String, Object> metadata = header.getData() == null
                    ? new HashMap<>() : new HashMap<>(header.getData());
            metadata.put(GR_PO_SOURCE_CODE, source);
            header.setData(metadata);
        }
    }

    public List<InvTransactionDTO> receiptLines(
            Connection connection, RequestContext context, InvHeader header
    ) throws SQLException {
        if (!Objects.equals(context.getCompanyId(), header.getCompanyId())) {
            throw new BusinessException(ValidationCode.gr_po_reference_invalid);
        }
        // Header mới chưa INSERT: mã chuẩn đã có trong snapshot, không JOIN đầu phiếu tạm.
        String sql = "SELECT t.*, ? AS header_code FROM " + localTransactions.getDBSchema()
                + ".inv_transaction t WHERE t.company_id=? AND t.inv_header_id=? AND t.status<>?";
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, header.getCode());
            statement.setLong(2, context.getCompanyId());
            statement.setLong(3, header.getId());
            statement.setInt(4, STATUS_INACTIVE);
            try (ResultSet rows = statement.executeQuery()) {
                List<InvTransactionDTO> lines = new ArrayList<>();
                while (rows.next()) {
                    lines.add(readLine(rows));
                }
                return lines;
            }
        }
    }

    public List<InvTransactionDTO> receiptLines(
            Connection connection,
            RequestContext context,
            Long headerId
    ) throws SQLException {
        String sql = "SELECT t.*, h.code AS header_code FROM " + localTransactions.getDBSchema()
                + ".inv_transaction t JOIN " + localTransactions.getDBSchema()
                + ".inv_header h ON h.id=t.inv_header_id AND h.company_id=t.company_id"
                + " WHERE t.company_id=? AND t.inv_header_id=? AND t.status<>?";
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setLong(1, context.getCompanyId());
            statement.setLong(2, headerId);
            statement.setInt(3, STATUS_INACTIVE);
            try (ResultSet rs = statement.executeQuery()) {
                List<InvTransactionDTO> lines = new ArrayList<>();
                while (rs.next()) {
                    lines.add(readLine(rs));
                }
                return lines;
            }
        }
    }

    public Map<Long, GrTransactionDTO> validate(
            Connection connection,
            RequestContext context,
            InvHeader header,
            List<InvTransactionDTO> lines
    ) throws SQLException {
        if (!supports(header)) {
            return Map.of();
        }
        if (lines.isEmpty()) {
            throw new BusinessException(ValidationCode.inv_header_validate_required_transaction);
        }

        String bound = sourceCode(header);
        Set<Long> ids = new HashSet<>();
        Set<String> codes = new HashSet<>();
        for (InvTransactionDTO line : lines) {
            if (line.getRefId() == null || line.getRefHeaderCode() == null || line.getRefHeaderCode().isBlank()
                    || line.getQuantity() == null || line.getQuantity().signum() <= 0) {
                throw new BusinessException(ValidationCode.gr_po_reference_invalid);
            }
            if (bound != null && !bound.equals(line.getRefHeaderCode())) {
                throw new BusinessException(ValidationCode.gr_po_reference_scope, bound);
            }
            ids.add(line.getRefId());
            codes.add(line.getRefHeaderCode());
        }

        // Doc theo batch qua SDK PO; ID/code/item/tenant phai khop truoc khi kiem tra so luong.
        Map<Long, GrTransactionDTO> sources = transactions.inventoryLines(context, codes).stream()
                .filter(source -> ids.contains(source.getId()))
                .collect(Collectors.toMap(GrTransactionDTO::getId, t -> t));
        Map<String, GrHeaderDTO> sourceHeaders = headers.getByCodes(context, codes, true).stream()
                .collect(Collectors.toMap(GrHeaderDTO::getCode, h -> h));
        for (InvTransactionDTO line : lines) {
            GrTransactionDTO source = sources.get(line.getRefId());
            GrHeaderDTO sourceHeader = sourceHeaders.get(line.getRefHeaderCode());
            if (source == null || sourceHeader == null || !Objects.equals(sourceHeader.getStatus(), STATUS_APPROVED)
                    || !matchesHeader(source, sourceHeader, line.getRefHeaderCode())
                    || !Objects.equals(source.getItemId(), line.getItemId())
                    || !Objects.equals(source.getSiteId(), line.getSiteId())
                    || !Objects.equals(source.getWarehouseId(), line.getWarehouseId())
                    || (source.getRefId() == null)
                    != (source.getRefHeaderCode() == null || source.getRefHeaderCode().isBlank())) {
                throw new BusinessException(ValidationCode.gr_po_reference_invalid);
            }
        }

        List<RefUsagePoDTO> request = new ArrayList<>(toUsages(lines));
        request.addAll(otherDrafts(connection, context, header.getId(), codes, new HashSet<>(), true));
        // PO quy doi don vi va cong theo dong nguon, bao gom nhap khac va usage chinh thuc.
        usages.validateOther(context, request);
        return sources;
    }

    private boolean matchesHeader(GrTransactionDTO source, GrHeaderDTO header, String code) {
        if (Objects.equals(source.getHeaderCode(), code)) {
            return true;
        }
        // Dong cu thieu header_code van xac minh duoc bang FK header_id va header PO qua API.
        return (source.getHeaderCode() == null || source.getHeaderCode().isBlank())
                && header.getId() != null && Objects.equals(source.getHeaderId(), header.getId());
    }

    public List<RefUsagePoDTO> otherDrafts(
            Connection connection,
            RequestContext context,
            Long ownHeaderId,
            Set<String> codes,
            Set<String> reserved,
            boolean rejectReserved
    ) throws SQLException {
        if (codes != null && codes.isEmpty()) {
            return List.of();
        }

        // null doc snapshot nhap theo tenant cho PO query; set rong van la khong co nguon.
        String sourceFilter = codes == null
                ? " AND t.ref_id IS NOT NULL AND t.ref_header_code IS NOT NULL"
                : " AND t.ref_header_code IN (" + String.join(",", Collections.nCopies(codes.size(), "?")) + ")";
        String sql = "SELECT t.*, h.code AS header_code, h.application AS header_application,"
                + " h.data AS header_data, h.status AS header_status FROM " + localTransactions.getDBSchema()
                + ".inv_transaction t JOIN " + localTransactions.getDBSchema()
                + ".inv_header h ON h.id=t.inv_header_id AND h.company_id=t.company_id"
                + " WHERE t.company_id=? AND h.id<>? AND h.trans_type=? AND h.status IN (?,?,?)"
                + " AND t.status<>?" + sourceFilter;
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            int index = 1;
            statement.setLong(index++, context.getCompanyId());
            statement.setLong(index++, ownHeaderId == null ? -1L : ownHeaderId);
            statement.setString(index++, TransactionType.GR_PO.getValue());
            statement.setInt(index++, STATUS_NEW);
            statement.setInt(index++, STATUS_REJECTED);
            statement.setInt(index++, STATUS_PENDING);
            statement.setInt(index++, STATUS_INACTIVE);
            if (codes != null) {
                for (String code : codes) {
                    statement.setString(index++, code);
                }
            }
            try (ResultSet rs = statement.executeQuery()) {
                List<InvTransactionDTO> lines = new ArrayList<>();
                while (rs.next()) {
                    String metadata = rs.getString("header_data");
                    JsonObject data = metadata == null ? new JsonObject() : new JsonObject(metadata);
                    boolean legacyPushed =
                            Application.scm_po_service.getValue().equals(rs.getString("header_application"))
                                    && rs.getString("header_code").equals(rs.getString("ref_header_code"))
                                    && !Boolean.TRUE.equals(data.getBoolean(GR_PO_MANUAL));
                    if (data.containsKey(GR_PO_SOURCE_CODE) || legacyPushed) {
                        reserved.add(rs.getString("ref_header_code"));
                        if (rejectReserved) {
                            throw new BusinessException(
                                    ValidationCode.gr_po_reference_reserved, rs.getString("ref_header_code"));
                        }
                    }
                    // Pending da nam trong usage PO; chi dung de giu scope cua phieu PO day.
                    if (rs.getInt("header_status") != STATUS_PENDING) {
                        lines.add(readLine(rs));
                    }
                }
                return toUsages(lines);
            }
        }
    }

    private InvTransactionDTO readLine(ResultSet rs) throws SQLException {
        return InvTransactionDTO.builder()
                .id(rs.getLong("id"))
                .headerCode(rs.getString("header_code"))
                .refId(rs.getObject("ref_id", Long.class))
                .refHeaderCode(rs.getString("ref_header_code"))
                .itemId(rs.getObject("item_id", Long.class))
                .siteId(rs.getObject("site_id", Long.class))
                .warehouseId(rs.getObject("warehouse_id", Long.class))
                .quantity(rs.getBigDecimal("quantity"))
                .unit(rs.getString("unit"))
                .build();
    }

    public List<RefUsagePoDTO> toUsages(List<InvTransactionDTO> lines) {
        // refId/refHeaderCode cua INV tro toi dong GR, khong tro toi PO cua GR.
        return lines.stream().<RefUsagePoDTO>map(line -> RefUsagePoDTO.builder()
                .sourceType(TransactionType.GR.getValue())
                .sourceCode(line.getRefHeaderCode())
                .sourceTransId(line.getRefId())
                .targetType(TransactionType.INV_GR.getValue())
                .targetCode(line.getHeaderCode())
                .targetTransId(line.getId())
                .targetItemId(line.getItemId())
                .quantity(line.getQuantity())
                .unit(line.getUnit())
                .build()).toList();
    }

    public void submit(Connection connection, RequestContext context, InvHeader header) throws SQLException {
        List<InvTransactionDTO> lines = receiptLines(connection, context, header.getId());
        validate(connection, context, header, lines);

        List<RefUsagePoDTO> refs = toUsages(lines);
        // Dang ky API bu truoc khi ghi PO; rollback DB kho khong tu rollback PO.
        compensateOnRollback(() -> usages.releaseOther(context, refs));
        usages.processSaveOther(context, refs);
    }

    public void release(Connection connection, RequestContext context, InvHeader header) throws SQLException {
        List<RefUsagePoDTO> refs = toUsages(receiptLines(connection, context, header.getId()));
        if (refs.isEmpty()) {
            return;
        }

        // Neu transaction kho rollback, phuc hoi usage qua API PO theo gia tri tuyet doi.
        compensateOnRollback(() -> usages.processSaveOther(context, refs));
        usages.releaseOther(context, refs);
    }

    private void compensateOnRollback(Runnable compensation) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            throw new IllegalStateException("GR-PO usage requires a Spring transaction");
        }

        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCompletion(int status) {
                if (status == STATUS_ROLLED_BACK) {
                    compensation.run();
                }
            }
        });
    }

    @Transactional(readOnly = true)
    public List<ProgressAttempt> progressAttempts(RequestContext context, String grCode) {
        return progressLogs.findByCompanyIdAndCodeAndTypeOrderByStartDateDescIdDesc(context.getCompanyId(), grCode,
                        ApplicationConstants.TransactionType.GR_PO.getValue(), PageRequest.of(0, 20))
                .map(entry -> new ProgressAttempt(entry.getId(), entry.getStartDate(), "GR_WAREHOUSE_PROCESS",
                        entry.getState(), ApplicationConstants.LogSyncDataStatus.ERROR.name().equals(entry.getState())
                        ? entry.getMessageError() : null)).getContent();
    }

    @Transactional(readOnly = true)
    public List<ProgressLine> progressSnapshot(RequestContext context, String code) {
        return localTransactions.grPoProgress(context, code);
    }

    public void captureProgress(RequestContext context, List<Long> headerIds) {
        collect(context, headerIds, false);
    }

    public void registerProgress(RequestContext context, List<Long> headerIds) {
        collect(context, headerIds, true);
    }

    private void collect(RequestContext context, List<Long> headerIds, boolean changed) {
        if (headerIds.isEmpty() || !TransactionSynchronizationManager.isSynchronizationActive()) {
            return;
        }
        // Một query cho cả batch, giữ cả mã nguồn trước khi dòng bị xóa/đổi tham chiếu.
        Set<String> codes = localTransactions.grPoProgressSources(context, headerIds);
        for (TransactionSynchronization synchronization : TransactionSynchronizationManager.getSynchronizations()) {
            if (synchronization instanceof ProgressNotification notification
                    && notification.context.getCompanyId().equals(context.getCompanyId())) {
                // Capture có thể mang audit cũ; callback phải dùng người thực hiện lần ghi hiện tại.
                if (changed) {
                    notification.context = context;
                }
                notification.add(headerIds, codes, changed, progressVersions(context, headerIds));
                return;
            }
        }
        ProgressNotification notification = new ProgressNotification(context);
        notification.add(headerIds, codes, changed, progressVersions(context, headerIds));
        TransactionSynchronizationManager.registerSynchronization(notification);
    }

    private Map<Long, Long> progressVersions(RequestContext context, List<Long> ids) {
        return localTransactions.grPoProgressVersions(context, ids);
    }

    private record CapturedSources(Set<Long> ids, Set<String> codes) {
    }

    private class ProgressNotification implements TransactionSynchronization {
        private RequestContext context;
        private final List<CapturedSources> captures = new ArrayList<>();
        private final Set<Long> changedHeaders = new HashSet<>();
        private final Map<Long, Long> beforeVersions = new HashMap<>();

        ProgressNotification(RequestContext context) {
            this.context = context;
        }

        void add(List<Long> ids, Set<String> codes, boolean changed, Map<Long, Long> versions) {
            for (Long id : ids) {
                if (!beforeVersions.containsKey(id)) {
                    beforeVersions.put(id, versions.get(id));
                }
            }
            captures.add(new CapturedSources(Set.copyOf(ids), Set.copyOf(codes)));
            if (changed) {
                changedHeaders.addAll(ids);
            }
        }

        @Override
        public void afterCommit() {
            if (changedHeaders.isEmpty()) {
                return;
            }
            // Preview dùng savepoint JDBC không thông báo Spring. Đọc version đã commit để loại cả
            // lần ghi thử đã rollback savepoint, thay vì chỉ dựa vào việc writer từng được gọi.
            Map<Long, Long> afterVersions;
            try {
                afterVersions = progressVersions(context, List.copyOf(changedHeaders));
            } catch (RuntimeException failure) {
                log.error("Cannot verify committed GR versions before callback", failure);
                return;
            }
            Set<Long> committedHeaders = changedHeaders.stream()
                    .filter(id -> !Objects.equals(beforeVersions.get(id), afterVersions.get(id)))
                    .collect(Collectors.toSet());
            Set<String> codes = captures.stream()
                    .filter(capture -> !Collections.disjoint(capture.ids(), committedHeaders))
                    .flatMap(capture -> capture.codes().stream()).collect(Collectors.toSet());
            // SDK hiện hành chỉ có callback từng GR; giữ từng nguồn độc lập khi một callback lỗi.
            for (String code : codes) {
                try {
                    headers.updateInventorySync(context, code, false);
                } catch (RuntimeException failure) {
                    LogSyncData entry = LogSyncData.of(context, code, "GR_INVENTORY_CALLBACK",
                            ApplicationConstants.TransactionType.GR_PO.getValue(),
                            ApplicationConstants.LogSyncDataStatus.ERROR.name());
                    entry.setEndDate(Instant.now());
                    entry.setMessageError(failure.getMessage());
                    try {
                        progressLogService.saveLog(entry);
                    } catch (RuntimeException logFailure) {
                        log.error("Cannot persist GR callback failure: {}", code, logFailure);
                    }
                    log.error("GR inventory progress callback failed: {}", code, failure);
                }
            }
        }
    }
}
