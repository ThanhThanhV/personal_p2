package com.xdp.inv.service.header;

import com.xdp.inv.model.InvHeader;
import com.xdp.inv.repository.custom.JdbcParameterBinder;
import com.xdp.inv.service.backdate.BackdatedInventoryQueue;
import com.xdp.inv.service.GrPoRefService;
import com.xdp.inv.service.stock.HistoricalStockValidator;
import com.xdp.inv.service.stock.InventoryDocumentValidator;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.DbSanitizer;
import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.BeanUtils;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.datasource.DataSourceUtils;
import org.springframework.stereotype.Service;

import javax.sql.DataSource;
import java.math.BigDecimal;
import java.sql.Array;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.sql.Types;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Cổng JDBC chốt InvHeader cho CRUD, workflow, sync/import, POS/BOM và nghiệp vụ đảo chứng từ.
 * <p><b>Cách dùng:</b> caller hoàn tất validation, dòng chi tiết, calculation và tổng tiền trước;
 * giữ đầu phiếu detached trong lúc xử lý, sau đó chọn insert/update/post hoặc batch phù hợp để ghi cuối.</p>
 * <p><b>Audit và đồng thời:</b> lấy company/người thao tác/thời gian từ RequestContext truyền tường minh;
 * không phụ thuộc ThreadLocal JPA. UPDATE kiểm company/id/version và tăng version cùng lần ghi;
 * context không hợp lệ hoặc số row không đúng phải báo lỗi để caller rollback.</p>
 * <p><b>Phạm vi cột:</b> update entity lưu các trường nghiệp vụ của entity; post chỉ chốt
 * status/tổng tiền/metadata từ DTO để không xóa cột không có trong projection. Patch nhận danh sách
 * cột nội bộ được cho phép. Batch phân INSERT/UPDATE, execute theo chunk 500 và giữ kiểm tra version.</p>
 * <p>Writer dùng connection thuộc transaction Spring của caller, không mở transaction riêng hay commit.
 * Tính tổng chỉ cập nhật đối tượng trong RAM; đọc tổng không phải một lần lưu đầu phiếu.
 * Phiếu đảo và phiếu gốc là các header khác nhau, mỗi header có điểm chốt riêng trong cùng transaction.</p>
 */
@Service
@RequiredArgsConstructor
public class InvHeaderWriter {

    private static final int BATCH_SIZE = 500;
    private final DataSource dataSource;
    private final EntityManager entityManager;
    private final HistoricalStockValidator historicalStockValidator;
    private final InventoryDocumentValidator inventoryDocumentValidator;

    @Value("${DB_SCHEMA:scm_inv_service}")
    private String schema;

    private BackdatedInventoryQueue backdatedQueue;
    private GrPoRefService grPoReferences;

    @Autowired
    public void setGrPoReferences(GrPoRefService service) {
        this.grPoReferences = service;
    }

    private void notifyGrPo(RequestContext context, List<InvHeaderDTO> headers) {
        if (grPoReferences != null) {
            List<Long> ids = headers.stream()
                    .filter(header -> ApplicationConstants.TransactionType.GR_PO.getValue()
                            .equals(header.getTransType()))
                    .map(InvHeaderDTO::getId).distinct().toList();
            grPoReferences.registerProgress(context, ids);
        }
    }

    @Autowired
    public void setBackdatedQueue(BackdatedInventoryQueue queue) {
        this.backdatedQueue = queue;
    }

    /**
     * Tách riêng đầu phiếu để query giữa luồng không tự flush trạng thái chưa chốt.
     */
    public void snapshot(InvHeader header) {
        if (grPoReferences != null &&
                ApplicationConstants.TransactionType.GR_PO.getValue().equals(header.getTransType())) {
            grPoReferences.captureProgress(RequestContext.of(header.getCompanyId(), header.getUpdateBy()),
                    List.of(header.getId()));
        }
        if (entityManager.contains(header)) {
            entityManager.detach(header);
        }
        if (header.getData() != null) {
            header.setData(new LinkedHashMap<>(header.getData()));
        }
    }

    public static InvHeaderDTO toDTO(InvHeader header, boolean newHeader) {
        InvHeaderDTO dto = new InvHeaderDTO();
        BeanUtils.copyProperties(header, dto);
        dto.setNew(newHeader);
        if (header.getData() != null) {
            dto.setData(new LinkedHashMap<>(header.getData()));
        }
        return dto;
    }

    public InvHeader insert(RequestContext context, InvHeader header) {
        return writeEntity(context, header, true);
    }

    /**
     * Ghi đầy đủ trường nghiệp vụ từ entity đã chốt, kèm company/version/audit; không dùng DTO projection thiếu cột thay entity.
     */
    public InvHeader update(RequestContext context, InvHeader header) {
        return writeEntity(context, header, false);
    }

    private InvHeader writeEntity(RequestContext context, InvHeader header, boolean insert) {
        validate(context, header.getId(), header.getCompanyId());
        snapshot(header);
        Instant now = auditTime(context);
        Connection connection = DataSourceUtils.getConnection(dataSource);
        try {
            requireTransaction(connection);
            // Kiểm ảnh cuối gồm cả dòng cũ không nằm trong payload update. Lỗi rollback toàn phiếu;
            // chặn cấu hình thiếu/đổi cấp và trùng bucket trước điểm ghi header cuối.
            entityManager.flush();
            inventoryDocumentValidator.validate(context,
                    List.of(InventoryDocumentValidator.Document.of(header)));
            HistoricalStockValidator.Document document = HistoricalStockValidator.Document.of(header);
            if (document.consumesStock() && (ApplicationConstants.STATUS_NEW.equals(header.getStatus())
                    || ApplicationConstants.STATUS_APPROVED.equals(header.getStatus()))) {
                // Chi tiết đã ghi batch trong cùng transaction; kiểm ảnh cuối trước khi chốt header một lần.
                historicalStockValidator.validate(connection, context, List.of(document));
            }
            Map<String, Object> fields = businessFields(header);
            if (insert) {
                fields.put("id", header.getId());
                fields.put("company_id", context.getCompanyId());
                fields.put("create_by", header.getCreateBy() == null ? context.getRequester() : header.getCreateBy());
                fields.put("create_date", timestamp(header.getCreateDate() == null ? now : header.getCreateDate()));
            }
            queuePostings(context, List.of(toDTO(header, insert)));
            write(connection, context, header.getId(), header.getVersion(), fields, insert, now);
            stamp(header, context, now, insert);
            return header;
        } catch (SQLException failure) {
            throw persistenceFailure(failure);
        } finally {
            DataSourceUtils.releaseConnection(connection, dataSource);
        }
    }

    /**
     * Chốt status/tổng tiền/metadata của approval, giữ các cột ngoài projection; DTO mới được chuyển sang đường INSERT batch.
     */
    public void post(RequestContext context, InvHeaderDTO header) {
        validate(context, header.getId(), header.getCompanyId());
        if (header.isNew()) {
            saveAll(context, List.of(header));
            return;
        }
        HistoricalStockValidator.Document document = HistoricalStockValidator.Document.of(header);
        entityManager.flush();
        inventoryDocumentValidator.validate(context, InventoryDocumentValidator.Document.of(header));
        if (ApplicationConstants.STATUS_APPROVED.equals(header.getStatus()) && document.consumesStock()) {
            // Guard cuối dùng nguồn/phân bổ vừa tính, không dùng snapshot available của master.
            historicalStockValidator.validate(context, document);
        }
        Map<String, Object> fields = new LinkedHashMap<>();
        fields.put("status", header.getStatus());
        fields.put("data", DbSanitizer.toSafeJson(header.getData()));
        if (header.getTotalAmount() != null) {
            fields.put("total_amount", header.getTotalAmount());
        }
        queuePostings(context, List.of(header));
        Instant now = patchWithAudit(context, header.getId(), header.getVersion(), fields);
        header.setVersion(Optional.ofNullable(header.getVersion()).orElse(0L) + 1);
        header.setUpdateBy(context.getRequester());
        header.setModifiedDate(now);
    }

    public void patch(RequestContext context, Long id, Long version, Map<String, Object> fields) {
        patchWithAudit(context, id, version, fields);
    }

    private Instant patchWithAudit(RequestContext context, Long id, Long version, Map<String, Object> fields) {
        if (grPoReferences != null) {
            grPoReferences.registerProgress(context, List.of(id));
        }
        validate(context, id, null);
        // Chỉ nhận tên cột nội bộ; không cho payload thay tenant, khóa chính hay audit.
        if (!PATCH_FIELDS.containsAll(fields.keySet()) || fields.isEmpty()) {
            throw new BusinessException(ApplicationConstants.ValidationCode.inv_header_validate_update_invalid);
        }
        Connection connection = DataSourceUtils.getConnection(dataSource);
        try {
            requireTransaction(connection);
            Instant now = auditTime(context);
            write(connection, context, id, version, fields, false, now);
            return now;
        } catch (SQLException failure) {
            throw persistenceFailure(failure);
        } finally {
            DataSourceUtils.releaseConnection(connection, dataSource);
        }
    }

    public void patch(Connection connection, RequestContext context, Long id, Long version,
                      Map<String, Object> fields) {
        if (grPoReferences != null) {
            grPoReferences.registerProgress(context, List.of(id));
        }
        validate(context, id, null);
        if (fields.isEmpty() || !PATCH_FIELDS.containsAll(fields.keySet())) {
            throw new BusinessException(ApplicationConstants.ValidationCode.inv_header_validate_update_invalid);
        }
        requireTransaction(connection);
        try {
            write(connection, context, id, version, fields, false, auditTime(context));
        } catch (SQLException failure) {
            throw persistenceFailure(failure);
        }
    }

    /**
     * Ghi batch trên connection transaction của caller, chia nhóm INSERT/UPDATE và chunk 500; không commit hay execute từng phiếu.
     */
    public void saveAll(RequestContext context, List<InvHeaderDTO> headers) {
        if (headers == null || headers.isEmpty()) {
            return;
        }
        Connection connection = DataSourceUtils.getConnection(dataSource);
        try {
            requireTransaction(connection);
            saveAll(connection, context, headers);
        } finally {
            DataSourceUtils.releaseConnection(connection, dataSource);
        }
    }

    /**
     * Ghi batch trên connection transaction của caller, chia nhóm INSERT/UPDATE và chunk 500; không commit hay execute từng phiếu.
     */
    public void saveAll(Connection connection, RequestContext context, List<InvHeaderDTO> headers) {
        if (headers == null || headers.isEmpty()) {
            return;
        }
        List<InventoryDocumentValidator.Document> inventoryDocuments = new ArrayList<>();
        List<HistoricalStockValidator.Document> stockDocuments = validateHeaders(context, headers, inventoryDocuments);
        requireTransaction(connection);
        entityManager.flush();
        inventoryDocumentValidator.validate(context, inventoryDocuments);
        if (!stockDocuments.isEmpty()) {
            historicalStockValidator.validate(connection, context, stockDocuments);
        }
        Instant now = auditTime(context);
        queuePostings(context, headers);
        for (boolean insert : List.of(true, false)) {
            List<InvHeaderDTO> group = headers.stream().filter(h -> h.isNew() == insert).toList();
            if (group.isEmpty()) {
                continue;
            }
            try (PreparedStatement statement = connection.prepareStatement(
                    sql(dtoFields(context, group.getFirst(), insert, now), insert))) {
                for (int offset = 0; offset < group.size(); offset += BATCH_SIZE) {
                    List<InvHeaderDTO> chunk = group.subList(offset, Math.min(offset + BATCH_SIZE, group.size()));
                    for (InvHeaderDTO header : chunk) {
                        bind(statement, context, header.getId(), header.getVersion(),
                                dtoFields(context, header, insert, now), insert, now);
                        statement.addBatch();
                    }
                    int[] counts = statement.executeBatch();
                    // PostgreSQL có thể trả SUCCESS_NO_INFO khi gộp batch INSERT.
                    // UPDATE vẫn phải xác nhận đúng một row để giữ kiểm tra version.
                    if (counts.length != chunk.size() || Arrays.stream(counts).anyMatch(count -> count != 1
                            && !(insert && count == Statement.SUCCESS_NO_INFO))) {
                        throw new BusinessException(
                                ApplicationConstants.ValidationCode.inv_header_validate_update_failed,
                                chunk.getFirst().getId());
                    }
                    statement.clearBatch();
                }
            } catch (SQLException failure) {
                throw persistenceFailure(failure);
            }
        }
        headers.forEach(header -> {
            header.setVersion(header.isNew() ? 0L : Optional.ofNullable(header.getVersion()).orElse(0L) + 1);
            header.setModifiedDate(now);
            header.setUpdateBy(context.getRequester());
            header.setNew(false);
        });
    }

    private List<HistoricalStockValidator.Document> validateHeaders(RequestContext context, List<InvHeaderDTO> headers,
                                                                    List<InventoryDocumentValidator.Document> inventoryDocuments) {
        List<HistoricalStockValidator.Document> stockDocuments = new ArrayList<>();
        if (headers == null || headers.isEmpty()) {
            return stockDocuments;
        }
        Set<Long> ids = new HashSet<>();
        for (InvHeaderDTO header : headers) {
            validate(context, header.getId(), header.getCompanyId());
            if (!ids.add(header.getId())) {
                throw new BusinessException(ApplicationConstants.ValidationCode.inv_header_validate_update_invalid);
            }
            // Tận dụng vòng validate có sẵn: import nhiều phiếu chỉ kiểm một batch sau flush chi tiết.
            inventoryDocuments.add(InventoryDocumentValidator.Document.of(header));
            // Gom ngay trong lượt validate sẵn có; toàn batch import chỉ chạy một SELECT lịch sử.
            HistoricalStockValidator.Document document = HistoricalStockValidator.Document.of(header);
            if (document.consumesStock() && (ApplicationConstants.STATUS_NEW.equals(header.getStatus())
                    || ApplicationConstants.STATUS_APPROVED.equals(header.getStatus()))) {
                stockDocuments.add(document);
            }
        }
        return stockDocuments;
    }

    /**
     * Đọc tổng sau batch chi tiết; phiếu xóa hết dòng có tổng bằng 0.
     */
    public Map<Long, BigDecimal> totals(Connection connection, RequestContext context, Set<Long> ids) {
        if (ids == null || ids.isEmpty()) {
            return Map.of();
        }
        Map<Long, BigDecimal> totals = new HashMap<>();
        ids.forEach(id -> totals.put(id, BigDecimal.ZERO));
        String query = "SELECT inv_header_id, COALESCE(SUM(total_amount),0) FROM " + schema
                + ".inv_transaction WHERE company_id=? AND inv_header_id = ANY(?) GROUP BY inv_header_id";
        Array array = null;
        try (PreparedStatement statement = connection.prepareStatement(query)) {
            array = connection.createArrayOf("bigint", ids.toArray(Long[]::new));
            statement.setLong(1, context.getCompanyId());
            statement.setArray(2, array);
            try (ResultSet rows = statement.executeQuery()) {
                while (rows.next()) {
                    totals.put(rows.getLong(1), rows.getBigDecimal(2));
                }
            }
            return totals;
        } catch (SQLException failure) {
            throw persistenceFailure(failure);
        } finally {
            if (array != null) {
                try {
                    array.free();
                } catch (SQLException ignored) { /* Connection sẽ giải phóng tài nguyên còn lại. */ }
            }
        }
    }

    /**
     * Đọc tổng từ các dòng hiện tại và đặt lên entity trong RAM; caller vẫn phải gọi writer cuối sau các bước còn lại.
     */
    public void calculateTotal(Connection connection, RequestContext context, InvHeader header) {
        header.setTotalAmount(totals(connection, context, Set.of(header.getId())).get(header.getId()));
    }

    /**
     * Đọc tổng từ các dòng hiện tại và đặt lên entity trong RAM; caller vẫn phải gọi writer cuối sau các bước còn lại.
     */
    public void calculateTotal(RequestContext context, InvHeader header) {
        Connection connection = DataSourceUtils.getConnection(dataSource);
        try {
            calculateTotal(connection, context, header);
        } finally {
            DataSourceUtils.releaseConnection(connection, dataSource);
        }
    }

    /**
     * Giữ công thức ABS(quantity) và bộ lọc SOURCE/ignoreIds của API lô cũ.
     */
    public BigDecimal lotTotal(RequestContext context, Long headerId, String refType, Set<Long> ignoreIds) {
        validate(context, headerId, null);
        Connection connection = DataSourceUtils.getConnection(dataSource);
        Array ignored = null;
        String query = "SELECT COALESCE(SUM(unit_cost * ABS(quantity)),0) FROM " + schema
                + ".lot_transaction WHERE company_id=? AND inv_header_id=? AND (?='#' OR ref_type=?)"
                + " AND (? OR id<>ALL(?))";
        Set<Long> ids = ignoreIds == null ? Set.of() : ignoreIds;
        try (PreparedStatement statement = connection.prepareStatement(query)) {
            ignored = connection.createArrayOf("bigint", ids.toArray(Long[]::new));
            JdbcParameterBinder.bind(statement, context.getCompanyId(), headerId, refType, refType, ids.contains(-1L),
                    ignored);
            try (ResultSet result = statement.executeQuery()) {
                if (!result.next()) {
                    throw new BusinessException(ApplicationConstants.ValidationCode.inv_header_validate_not_found);
                }
                return result.getBigDecimal(1);
            }
        } catch (SQLException failure) {
            throw persistenceFailure(failure);
        } finally {
            if (ignored != null) {
                try {
                    ignored.free();
                } catch (SQLException ignoredFailure) { /* Đóng cùng connection. */ }
            }
            DataSourceUtils.releaseConnection(connection, dataSource);
        }
    }

    public record Patch(Long id, Long version, Map<String, Object> fields) {
    }

    public void patchAll(Connection connection, RequestContext context, List<Patch> patches) {
        if (patches.isEmpty()) {
            return;
        }
        Map<String, Object> shape = patches.getFirst().fields();
        if (shape.isEmpty()) {
            throw new BusinessException(ApplicationConstants.ValidationCode.inv_header_validate_update_invalid);
        }
        Set<Long> ids = new HashSet<>();
        for (Patch patch : patches) {
            validate(context, patch.id(), null);
            if (!ids.add(patch.id()) || !patch.fields().keySet().equals(shape.keySet())
                    || !PATCH_FIELDS.containsAll(patch.fields().keySet())) {
                throw new BusinessException(ApplicationConstants.ValidationCode.inv_header_validate_update_invalid);
            }
        }
        requireTransaction(connection);
        if (grPoReferences != null) {
            grPoReferences.registerProgress(context, List.copyOf(ids));
        }
        Instant now = auditTime(context);
        try (PreparedStatement statement = connection.prepareStatement(sql(shape, false))) {
            for (int offset = 0; offset < patches.size(); offset += BATCH_SIZE) {
                List<Patch> chunk = patches.subList(offset, Math.min(offset + BATCH_SIZE, patches.size()));
                for (Patch patch : chunk) {
                    Map<String, Object> ordered = new LinkedHashMap<>();
                    shape.keySet().forEach(key -> ordered.put(key, patch.fields().get(key)));
                    bind(statement, context, patch.id(), patch.version(), ordered, false, now);
                    statement.addBatch();
                }
                int[] counts = statement.executeBatch();
                if (counts.length != chunk.size() || Arrays.stream(counts).anyMatch(count -> count != 1)) {
                    throw new BusinessException(ApplicationConstants.ValidationCode.inv_header_validate_update_failed,
                            chunk.getFirst().id());
                }
                statement.clearBatch();
            }
        } catch (SQLException failure) {
            throw persistenceFailure(failure);
        }
    }

    /**
     * Chốt phiếu đảo và đánh dấu phiếu gốc theo batch; đây là các header khác nhau, không post lại cùng header ở caller.
     */
    public void completeCancellation(Connection connection, RequestContext context, List<InvHeaderDTO> headers) {
        if (headers.isEmpty()) {
            return;
        }
        validateHeaders(context, headers, new ArrayList<>());
        requireTransaction(connection);
        boolean createdAndPosted = headers.stream().allMatch(InvHeaderDTO::isNew);
        if (!createdAndPosted && headers.stream().anyMatch(InvHeaderDTO::isNew)) {
            throw new BusinessException(ApplicationConstants.ValidationCode.inv_header_validate_update_invalid);
        }
        Set<String> sourceCodes = new HashSet<>();
        headers.forEach(header -> sourceCodes.add(header.getRefCode()));
        List<Patch> sources = new ArrayList<>();
        String query = "SELECT id,version FROM " + schema + ".inv_header WHERE company_id=? AND code=ANY(?)";
        Array array = null;
        try (PreparedStatement statement = connection.prepareStatement(query)) {
            array = connection.createArrayOf("varchar", sourceCodes.toArray(String[]::new));
            statement.setLong(1, context.getCompanyId());
            statement.setArray(2, array);
            try (ResultSet rows = statement.executeQuery()) {
                while (rows.next()) {
                    Map<String, Object> fields = new LinkedHashMap<>();
                    fields.put("canceled", true);
                    if (createdAndPosted) {
                        fields.put("status", ApplicationConstants.STATUS_CANCELLED);
                    }
                    sources.add(new Patch(rows.getLong(1), rows.getObject(2, Long.class), fields));
                }
            }
        } catch (SQLException failure) {
            throw persistenceFailure(failure);
        } finally {
            if (array != null) {
                try {
                    array.free();
                } catch (SQLException ignored) { /* Đóng cùng connection. */ }
            }
        }
        if (sources.size() != sourceCodes.size()) {
            throw new BusinessException(ApplicationConstants.ValidationCode.inv_header_validate_not_found);
        }
        headers.forEach(header -> header.setStatus(ApplicationConstants.STATUS_APPROVED));
        if (createdAndPosted) {
            saveAll(connection, context, headers);
        } else {
            // Đăng ký trước khi đổi PENDING sang APPROVED: queue cần thấy trạng thái chưa ghi sổ.
            // Cùng transaction với hủy; rollback hủy cũng phải rollback yêu cầu tính WAC/tổng hợp tháng.
            queuePostings(context, headers);
            patchAll(connection, context, headers.stream().map(header -> new Patch(header.getId(), header.getVersion(),
                    Map.<String, Object>of("status", ApplicationConstants.STATUS_APPROVED))).toList());
        }
        patchAll(connection, context, sources);
    }

    private Map<String, Object> dtoFields(RequestContext context, InvHeaderDTO dto, boolean insert, Instant now) {
        InvHeader header = new InvHeader();
        BeanUtils.copyProperties(dto, header);
        if (header.getRequestSourceType() == null) {
            header.setRequestSourceType(ApplicationConstants.InventoryRequestSource.DIRECT.getCode());
        }
        Map<String, Object> fields = businessFields(header);
        fields.replaceAll((key, value) -> value instanceof String text ? DbSanitizer.clean(text) : value);
        // Batch DTO cũ chỉ sở hữu các cột chỉnh sửa dưới đây. Không xóa billId,
        // coaId/sobId, nguồn chứng từ hay syncStatus khi projection không có chúng.
        if (!insert) {
            fields.keySet().retainAll(Set.of("status", "trans_date", "period", "currency", "exchange_rate",
                    "exchange_type", "exchange_effect_date", "document_date", "expired_date", "total_amount",
                    "description", "data", "vendor_id", "customer_id"));
        } else {
            fields.put("status", Optional.ofNullable(dto.getStatus()).orElse(ApplicationConstants.STATE_ACTIVE));
            fields.put("id", dto.getId());
            fields.put("company_id", context.getCompanyId());
            fields.put("create_by", dto.getCreateBy() == null ? context.getRequester() : dto.getCreateBy());
            fields.put("create_date", timestamp(dto.getCreateDate() == null ? now : dto.getCreateDate()));
        }
        return fields;
    }

    private Map<String, Object> businessFields(InvHeader h) {
        Map<String, Object> fields = new LinkedHashMap<>();
        fields.put("application", h.getApplication());
        fields.put("ref_type", h.getRefType());
        fields.put("ref_code", h.getRefCode());
        fields.put("production_order_id", h.getProductionOrderId());
        fields.put("production_order_code", h.getProductionOrderCode());
        fields.put("code", h.getCode());
        fields.put("trans_code", h.getTransCode());
        fields.put("trans_type", h.getTransType());
        fields.put("transaction", h.getTransaction());
        fields.put("type", h.getType());
        fields.put("request_source_type", h.getRequestSourceType());
        fields.put("period", h.getPeriod());
        fields.put("trans_date", timestamp(h.getTransDate()));
        fields.put("currency", h.getCurrency());
        fields.put("coa_id", h.getCoaId());
        fields.put("sob_id", h.getSobId());
        fields.put("exchange_rate", h.getExchangeRate());
        fields.put("exchange_type", h.getExchangeType());
        fields.put("exchange_effect_date", timestamp(h.getExchangeEffectDate()));
        fields.put("invoice_no", h.getInvoiceNo());
        fields.put("bill_id", h.getBillId());
        fields.put("document_no", h.getDocumentNo());
        fields.put("document_date", timestamp(h.getDocumentDate()));
        fields.put("total_amount", h.getTotalAmount());
        fields.put("expired_date", timestamp(h.getExpiredDate()));
        fields.put("canceled", h.getCanceled());
        fields.put("description", h.getDescription());
        fields.put("vendor_id", h.getVendorId());
        fields.put("customer_id", h.getCustomerId());
        fields.put("sync_status", h.getSyncStatus());
        fields.put("data", DbSanitizer.toSafeJson(h.getData()));
        fields.put("status", h.getStatus());
        return fields;
    }

    private static final Set<String> PATCH_FIELDS =
            Set.of("status", "total_amount", "data", "canceled", "invoice_no", "sync_status", "vendor_id",
                    "customer_id");

    private String sql(Map<String, Object> fields, boolean insert) {
        if (insert) {
            return "INSERT INTO " + schema + ".inv_header (" + String.join(",", fields.keySet())
                    + ",update_by,modified_date,version) VALUES (" +
                    String.join(",", Collections.nCopies(fields.size() + 3, "?")) + ")";
        }
        return "UPDATE " + schema + ".inv_header SET " +
                String.join(",", fields.keySet().stream().map(key -> key + "=?").toList())
                +
                ",update_by=?,modified_date=?,version=COALESCE(version,0)+1 WHERE company_id=? AND id=? AND COALESCE(version,0)=?";
    }

    private void write(Connection connection, RequestContext context, Long id, Long version, Map<String, Object> fields,
                       boolean insert, Instant now) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(sql(fields, insert))) {
            bind(statement, context, id, version, fields, insert, now);
            if (statement.executeUpdate() != 1) {
                throw new BusinessException(ApplicationConstants.ValidationCode.inv_header_validate_update_failed, id);
            }
        }
    }

    private void bind(PreparedStatement statement, RequestContext context, Long id, Long version,
                      Map<String, Object> fields, boolean insert, Instant now) throws SQLException {
        JdbcParameterBinder.Cursor cursor = JdbcParameterBinder.cursor(statement);
        for (Object value : fields.values()) {
            cursor.bind(value);
        }
        cursor.bind(context.getRequester()).bind(timestamp(now), Types.TIMESTAMP);
        if (insert) {
            cursor.bind(0L);
        } else {
            cursor.bind(context.getCompanyId()).bind(id).bind(Optional.ofNullable(version).orElse(0L));
        }
    }

    private void requireTransaction(Connection connection) {
        if (!DataSourceUtils.isConnectionTransactional(connection, dataSource)) {
            throw new BusinessException(ApplicationConstants.ValidationCode.inv_header_validate_transaction_required);
        }
    }

    private static void validate(RequestContext context, Long id, Long companyId) {
        if (context == null || context.getCompanyId() == null || context.getRequester() == null ||
                context.getRequester().isBlank()
                || id == null || (companyId != null && !companyId.equals(context.getCompanyId()))) {
            throw new BusinessException(ApplicationConstants.ValidationCode.inv_header_validate_update_invalid);
        }
    }

    private static Instant auditTime(RequestContext context) {
        return context.getRequestTime() == null ? Instant.now() : context.getRequestTime();
    }

    private static Timestamp timestamp(Instant value) {
        return value == null ? null : Timestamp.from(value);
    }

    private void queuePostings(RequestContext context, List<InvHeaderDTO> headers) {
        notifyGrPo(context, headers);
        if (backdatedQueue == null) {
            return;
        }
        List<BackdatedInventoryQueue.Posting> postings = headers.stream().map(header -> {
            String type = Optional.ofNullable(header.getTransaction()).orElse("");
            Map<String, Object> data = header.getData() == null ? Map.of() : header.getData();
            boolean physical = ApplicationConstants.STATUS_APPROVED.equals(header.getStatus())
                    && (type.startsWith("GR") || type.startsWith("GI") || type.startsWith("ADJ")
                    || ApplicationConstants.TransactionType.TRANSFER.getValue().equals(type))
                    && !"RELEASED".equals(data.get("wmsGiExecutionState"))
                    && !"RELEASED".equals(data.get("wmsTransferExecutionState"));
            return new BackdatedInventoryQueue.Posting(header.getId(), header.getCode(), header.getVersion(),
                    header.getNullableTransDate(), physical);
        }).toList();
        Connection connection = DataSourceUtils.getConnection(dataSource);
        try {
            backdatedQueue.record(connection, context, postings);
        } finally {
            DataSourceUtils.releaseConnection(connection, dataSource);
        }
    }

    private static void stamp(InvHeader header, RequestContext context, Instant now, boolean insert) {
        header.setUpdateBy(context.getRequester());
        header.setModifiedDate(now);
        header.setVersion(insert ? 0L : Optional.ofNullable(header.getVersion()).orElse(0L) + 1);
        if (insert) {
            header.setCompanyId(context.getCompanyId());
            if (header.getCreateBy() == null) {
                header.setCreateBy(context.getRequester());
            }
            if (header.getCreateDate() == null) {
                header.setCreateDate(now);
            }
        }
    }

    private static BusinessException persistenceFailure(SQLException cause) {
        BusinessException failure =
                new BusinessException(ApplicationConstants.ValidationCode.inv_header_validate_persistence_failed);
        failure.initCause(cause);
        return failure;
    }
}
