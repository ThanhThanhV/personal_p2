package com.xdp.inv.service.stock;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.xdp.inv.model.InvHeader;
import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.md.sdk.dto.ItemDTO;
import java.util.LinkedHashSet;
import java.util.Set;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ValidationCode;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.aot.hint.annotation.RegisterReflectionForBinding;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceUtils;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.springframework.stereotype.Service;

import javax.sql.DataSource;
import java.math.BigDecimal;
import java.sql.Connection;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/** Kiểm lượng vật lý theo Instant transDate và mọi mốc phía sau; một SELECT cho toàn phiếu/batch, không ghi dữ liệu. */
@Service
@Slf4j
@RequiredArgsConstructor
@RegisterReflectionForBinding(HistoricalStockValidator.Document.class)
public class HistoricalStockValidator {
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm:ss 'GMT+7'")
            .withZone(ZoneId.of("Asia/Ho_Chi_Minh"));
    private final DataSource dataSource;
    private final ObjectMapper objectMapper;
    private final MdInventoryCatalog mdCatalog;

    @Value("${DB_SCHEMA:scm_inv_service}")
    private String schema = "scm_inv_service";

    public record Document(Long id, String code, String transaction,
                           @JsonProperty("trans_type") String transType,
                           @JsonProperty("ref_type") String refType,
                           @JsonProperty("trans_date") @JsonFormat(shape = JsonFormat.Shape.STRING) Instant transDate) {
        public static Document of(InvHeader header) {
            return new Document(header.getId(), header.getCode(), header.getTransaction(), header.getTransType(),
                    header.getRefType(), header.getTransDate());
        }

        public static Document of(InvHeaderDTO header) {
            return new Document(header.getId(), header.getCode(), header.getTransaction(), header.getTransType(),
                    header.getRefType(), header.getNullableTransDate());
        }

        public boolean consumesStock() {
            return !ApplicationConstants.RefType.DOCUMENT_CANCEL.getValue().equals(refType)
                    && (ApplicationConstants.TransactionType.GI.getValue().equals(transaction)
                    || ApplicationConstants.TransactionType.TRANSFER.getValue().equals(transaction)
                    || ApplicationConstants.TransactionType.ADJ_OUT.getValue().equals(transaction)
                    || ApplicationConstants.TransactionType.ADJ_OUT.getValue().equals(transType));
        }
    }

    public void validate(RequestContext context, Document document) {
        if (!document.consumesStock()) {
            return;
        }
        Connection connection = DataSourceUtils.getConnection(dataSource);
        try {
            validate(connection, context, List.of(document));
        } finally {
            DataSourceUtils.releaseConnection(connection, dataSource);
        }
    }

    /** Caller truyền đúng ảnh cuối đã resolve/saved chi tiết trong cùng transaction, trước lần chốt header. */
    public void validate(Connection connection, RequestContext context, List<Document> documents) {
        validate(connection, context, documents, null);
    }

    /** Migrate chỉ kiểm các hàng bị thay đổi, không kéo lỗi cũ của hàng khác cùng phiếu vào phạm vi sửa. */
    public void validate(Connection connection, RequestContext context, List<Document> documents, List<Long> itemIds) {
        if (documents.isEmpty() || documents.stream().allMatch(document ->
                ApplicationConstants.RefType.DOCUMENT_REPOST.getValue()
                        .equals(document.refType))) {
            return;
        }
        if (documents.stream().anyMatch(document -> document.id() == null || document.transDate() == null)) {
            throw new BusinessException(ValidationCode.inv_header_validate_required_trans_date);
        }
        if (!schema.matches("[a-zA-Z_][a-zA-Z0-9_]*")) {
            throw new IllegalStateException("Invalid Inventory schema configuration");
        }
        if (itemIds != null && (itemIds.isEmpty() || itemIds.stream().anyMatch(id -> id == null || id <= 0))) {
            throw new IllegalArgumentException("Affected item IDs are required");
        }
        String payload;
        try {
            payload = objectMapper.writeValueAsString(documents);
        } catch (JsonProcessingException failure) {
            throw new IllegalStateException("Cannot prepare historical stock validation", failure);
        }
        NamedParameterJdbcTemplate jdbc = new NamedParameterJdbcTemplate(
                new SingleConnectionDataSource(connection, true));
        List<Map<String, Object>> errors;
        Map<Long, ItemDTO> items;
        try {
            Set<Long> requestedItemIds = new LinkedHashSet<>(jdbc.queryForList(
                    HistoricalStockSql.ITEM_IDS.replace("scm_inv_service.", schema + "."),
                    Map.of("companyId", context.getCompanyId(), "documents", payload), Long.class));
            if (itemIds != null) {
                requestedItemIds.retainAll(itemIds);
            }
            items = mdCatalog.itemsWithExchangesByIds(context, requestedItemIds);
            String catalog = objectMapper.writeValueAsString(mdCatalog.itemConfigurations(items.values()));
            String sql = HistoricalStockSql.VALIDATE;
            Map<String, Object> params = new LinkedHashMap<>();
            params.put("companyId", context.getCompanyId());
            params.put("documents", payload);
            params.put("catalog", catalog);
            if (itemIds != null) {
                sql = sql.replace("candidate AS (", "candidate_unfiltered AS (")
                        .replace("), buckets AS (", "), candidate AS (SELECT * FROM candidate_unfiltered"
                                + " WHERE item_id = ANY(CAST(:itemIds AS bigint[]))), buckets AS (");
                params.put("itemIds", itemIds.stream().map(String::valueOf).collect(Collectors.joining(",", "{", "}")));
            }
            errors = jdbc.queryForList(sql.replace("scm_inv_service.", schema + "."), params);
        } catch (JsonProcessingException failure) {
            throw new IllegalStateException("Cannot prepare historical stock catalog configuration", failure);
        } catch (DataAccessException cause) {
            BusinessException failure = new BusinessException(ValidationCode.inv_header_validate_datasource_unavailable);
            failure.initCause(cause);
            throw failure;
        }
        if (errors.isEmpty()) {
            return;
        }
        Map<String, Object> error = mdCatalog.enrichCatalogMaps(context, errors, items).getFirst();
        String source = "LOT".equals(error.get("kind"))
                ? "inv_transaction / lot_transaction → lot_history / lot_master"
                : "inv_transaction / lot_transaction → item_warehouse_history / item_warehouse";
        ValidationCode code = switch (String.valueOf(error.get("reason"))) {
            case "LOT" -> ValidationCode.inv_header_historical_stock_lot_required;
            case "SOURCE" -> ValidationCode.inv_header_historical_stock_source_invalid;
            default -> ValidationCode.inv_header_historical_stock_insufficient;
        };
        String detail = switch (code) {
            case inv_header_historical_stock_lot_required ->
                    "Chưa có phân bổ lô hợp lệ cho giao dịch giảm tồn. "
                            + "Vui lòng chọn đúng lô đã nhập trước khi tiếp tục.";
            case inv_header_historical_stock_source_invalid ->
                    "Chứng từ nguồn thiếu ngày giao dịch hoặc sai số lượng/quy đổi đơn vị. "
                            + "Vui lòng đối soát chứng từ nguồn trước.";
            default -> "Không đủ tồn tại thời điểm giao dịch. "
                    + "Vui lòng đối soát ngày nhập/xuất, số lượng và phân bổ lô, bao gồm các phiếu phía sau.";
        };
        // Giữ chẩn đoán đầy đủ trong log; thông báo i18n chỉ hiển thị phiếu, mã hàng và thời điểm lỗi.
        log.warn("Kiểm tra tồn lịch sử thất bại: key={}, mã lỗi={}, công ty={}, lỗi={}, nguyên nhân={}, loại tồn={}, "
                        + "nguồn={}, phiếu đang xử lý={}, phiếu phát sinh lỗi={}, mã hàng={}, tên hàng={}, nhà máy={}, "
                        + "kho={}, vị trí={}, lô={}, thời điểm={}, biến động={}, tồn trước={}, tồn sau={}, đơn vị={}",
                code.getMsg(), code.getCode(), context.getCompanyId(), detail, error.get("reason"), error.get("kind"),
                source, text(error.get("requested_codes")), text(error.get("code")), text(error.get("item_code")),
                text(error.get("item_name")), text(error.get("site_code")), text(error.get("warehouse_code")),
                text(error.get("location_code")), text(error.get("lot_code")), text(error.get("trans_date")),
                text(error.get("delta")), text(error.get("balance_before")), text(error.get("balance_after")),
                text(error.get("stock_unit")));
        throw new BusinessException(code, source, text(error.get("requested_codes")),
                text(error.get("item_code")), text(error.get("item_name")), text(error.get("site_code")),
                text(error.get("warehouse_code")), text(error.get("location_code")), text(error.get("lot_code")),
                text(error.get("trans_date")), text(error.get("code")), text(error.get("delta")),
                text(error.get("balance_before")), text(error.get("balance_after")), text(error.get("stock_unit")));
    }

    private static String text(Object value) {
        if (value instanceof BigDecimal number) {
            return number.stripTrailingZeros().toPlainString();
        }
        if (value instanceof Date date) {
            return DATE.format(date.toInstant());
        }
        return value == null ? "-" : value.toString();
    }
}
