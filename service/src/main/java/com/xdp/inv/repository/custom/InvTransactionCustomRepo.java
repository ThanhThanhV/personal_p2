package com.xdp.inv.repository.custom;

import com.xdp.inv.model.InvTransaction;
import com.xdp.inv.dto.response.GrPoLineResponse.ProgressLine;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

import java.util.Map;
import java.util.Set;
import java.util.StringJoiner;
import java.util.HashMap;
import java.util.HashSet;

import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.utils.MessageContext;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.utils.*;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.ObjectUtils;
import org.springframework.jdbc.datasource.DataSourceUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import javax.sql.DataSource;
import java.math.BigDecimal;
import java.sql.*;
import java.util.Arrays;
import java.util.List;
import java.util.ArrayList;
import java.util.Objects;
import java.util.Optional;

@Service
@RequiredArgsConstructor
@Slf4j
@FieldDefaults(level = AccessLevel.PRIVATE)
public class InvTransactionCustomRepo extends AbstractSqlProvider {

    /**
     * Native query theo tenant; đường đối soát không khóa các dòng giao dịch.
     */
    public List<ProgressLine> grPoProgress(RequestContext context, String code) {
        String sql = """
                SELECT t.ref_id, t.unit, h.status, SUM(t.quantity) AS quantity
                FROM %s.inv_transaction t
                JOIN %s.inv_header h ON h.company_id=t.company_id AND h.id=t.inv_header_id
                WHERE t.company_id=:cid AND t.ref_header_code=:code AND h.trans_type=:type
                  AND COALESCE(h.canceled, false)=false AND COALESCE(h.ref_type, '')<>:cancel
                  AND h.status IN (:states) AND t.status=h.status
                GROUP BY t.ref_id, t.unit, h.status
                """.formatted(getDBSchema(), getDBSchema());
        return new NamedParameterJdbcTemplate(getDataSource(context)).query(sql,
                Map.of("cid", context.getCompanyId(), "code", code,
                        "type", ApplicationConstants.TransactionType.GR_PO.getValue(),
                        "cancel", ApplicationConstants.RefType.DOCUMENT_CANCEL.getValue(),
                        "states", List.of(ApplicationConstants.STATUS_NEW, ApplicationConstants.STATUS_PENDING,
                                ApplicationConstants.STATUS_APPROVED)),
                (row, index) -> new ProgressLine(row.getLong("ref_id"), row.getString("unit"),
                        row.getInt("status"), row.getBigDecimal("quantity")));
    }

    /** Một batch cho màn theo dõi GR bên PO; không lấy usage PENDING làm thực nhập. */
    public Map<String, List<ProgressLine>> grPoApprovedProgress(RequestContext context, Set<String> codes) {
        if (codes.isEmpty()) {
            return Map.of();
        }
        String sql = """
                SELECT t.ref_header_code, t.ref_id, t.unit, SUM(t.quantity) AS quantity
                FROM %s.inv_transaction t
                JOIN %s.inv_header h ON h.company_id=t.company_id AND h.id=t.inv_header_id
                WHERE t.company_id=:cid AND t.ref_header_code IN (:codes) AND h.trans_type=:type
                  AND h.status=:approved AND t.status=h.status
                  AND COALESCE(h.canceled, false)=false AND COALESCE(h.ref_type, '')<>:cancel
                GROUP BY t.ref_header_code, t.ref_id, t.unit
                """.formatted(getDBSchema(), getDBSchema());
        Map<String, List<ProgressLine>> result = new HashMap<>();
        new NamedParameterJdbcTemplate(getDataSource(context)).query(sql,
                Map.of("cid", context.getCompanyId(), "codes", codes,
                        "type", ApplicationConstants.TransactionType.GR_PO.getValue(),
                        "approved", ApplicationConstants.STATUS_APPROVED,
                        "cancel", ApplicationConstants.RefType.DOCUMENT_CANCEL.getValue()), row -> {
                    result.computeIfAbsent(row.getString("ref_header_code"), code -> new ArrayList<>())
                            .add(new ProgressLine(row.getLong("ref_id"), row.getString("unit"),
                                    ApplicationConstants.STATUS_APPROVED, row.getBigDecimal("quantity")));
                });
        return result;
    }

    public Set<String> grPoProgressSources(RequestContext context, List<Long> ids) {
        if (ids.isEmpty()) {
            return Set.of();
        }
        String sql = """
                SELECT DISTINCT t.ref_header_code FROM %s.inv_transaction t
                LEFT JOIN %s.inv_header h ON h.company_id=t.company_id AND h.id=t.inv_header_id
                WHERE t.company_id=:cid AND t.inv_header_id IN (:ids) AND t.ref_header_code IS NOT NULL
                  AND (h.id IS NULL OR h.trans_type=:type)
                """.formatted(getDBSchema(), getDBSchema());
        return new HashSet<>(new NamedParameterJdbcTemplate(getDataSource(context)).queryForList(sql,
                Map.of("cid", context.getCompanyId(), "ids", ids,
                        "type", ApplicationConstants.TransactionType.GR_PO.getValue()), String.class));
    }

    /**
     * Chỉ lượng đã ghi sổ của phiếu khác; usage PO còn bao gồm cả PENDING nên không dùng ở đây.
     */
    public List<ProgressLine> grPoApprovedQuantities(RequestContext context, Long ownHeaderId,
                                                     Map<Long, String> sources) {
        if (sources.isEmpty()) {
            return List.of();
        }
        Map<String, Object> parameters = new HashMap<>();
        parameters.put("cid", context.getCompanyId());
        parameters.put("own", ownHeaderId == null ? -1L : ownHeaderId);
        parameters.put("type", ApplicationConstants.TransactionType.GR_PO.getValue());
        parameters.put("approved", ApplicationConstants.STATUS_APPROVED);
        parameters.put("cancel", ApplicationConstants.RefType.DOCUMENT_CANCEL.getValue());
        StringJoiner keys = new StringJoiner(", ");
        int index = 0;
        for (Map.Entry<Long, String> source : sources.entrySet()) {
            keys.add("(:id" + index + ", :code" + index + ")");
            parameters.put("id" + index, source.getKey());
            parameters.put("code" + index, source.getValue());
            index++;
        }
        String sql = """
                SELECT t.ref_id, t.unit, SUM(t.quantity) AS quantity
                FROM %s.inv_transaction t
                JOIN %s.inv_header h ON h.company_id=t.company_id AND h.id=t.inv_header_id
                WHERE t.company_id=:cid AND (t.ref_id, t.ref_header_code) IN (%s) AND h.id<>:own
                  AND h.trans_type=:type AND h.status=:approved AND t.status=h.status
                  AND COALESCE(h.canceled, false)=false AND COALESCE(h.ref_type, '')<>:cancel
                GROUP BY t.ref_id, t.unit
                """.formatted(getDBSchema(), getDBSchema(), keys);
        return new NamedParameterJdbcTemplate(getDataSource(context)).query(sql,
                parameters,
                (row, rowIndex) -> new ProgressLine(row.getLong("ref_id"), row.getString("unit"),
                        ApplicationConstants.STATUS_APPROVED, row.getBigDecimal("quantity")));
    }

    public Map<Long, Long> grPoProgressVersions(RequestContext context, List<Long> ids) {
        if (ids.isEmpty()) {
            return Map.of();
        }
        String sql = "SELECT id, version FROM " + getDBSchema()
                + ".inv_header WHERE company_id=:cid AND id IN (:ids)";
        Map<Long, Long> result = new HashMap<>();
        new NamedParameterJdbcTemplate(getDataSource(context)).query(sql,
                Map.of("cid", context.getCompanyId(), "ids", ids), row -> {
                    Number version = (Number) row.getObject("version");
                    result.put(row.getLong("id"), version == null ? null : version.longValue());
                });
        return result;
    }

    private static final List<String> INSERT_COLUMNS = List.of(
            "company_id", "create_by", "create_date", "modified_date", "status", "update_by", "version",
            "id", "code", "inv_header_id", "lot_id", "use_manual_lot", "selected_lot_catalog_id",
            "item_id", "pricing_method", "site_id", "warehouse_id",
            "credit", "debit", "coa_id", "sob_id", "location_id", "to_site_id", "to_warehouse_id", "to_location_id",
            "location_path", "location_type",
            "ref_id", "ref_code", "ref_header_code", "ref_type", "prd_ord_id", "prd_ord_code",
            "quantity", "unit", "base_quantity", "base_unit", "item_packaging_id",
            "packaging_code", "packaging_barcode", "packaging_selection_source", "unit_cost", "standard_cost",
            "total_amount", "cost_variance_amount",
            "adjust_diff_amount", "state", "description", "manufactured_at", "expired_at", "data",
            "picking_execution_id", "receipt_order_quantity", "is_discount_item"
    );

    public String getName() {
        return InvTransactionCustomRepo.class.getSimpleName();
    }

    /**
     * Ghi batch ngày và snapshot HSD sau khi lưu chi tiết nhập kho.
     * Dùng connection của Spring để cùng commit/rollback với phiếu, giữ tenant scope.
     * Caller chỉ gửi dòng đã thay đổi để tránh tăng version khi lưu lại nháp không đổi.
     */
    public void updateExpirySnapshots(RequestContext context, List<InvTransactionDTO> lines) {
        if (lines.isEmpty()) {
            return;
        }
        if (!TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new BusinessException(ApplicationConstants.ValidationCode.inv_header_validate_transaction_required);
        }
        DataSource source = getDataSource(context);
        Connection connection = DataSourceUtils.getConnection(source);
        String sql = "UPDATE " + getDBSchema() + ".inv_transaction SET manufactured_at = ?, expired_at = ?, data = ?, "
                + "update_by = ?, modified_date = ?, version = version + 1 WHERE company_id = ? AND id = ?";
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            for (InvTransactionDTO line : lines) {
                JdbcParameterBinder.bind(statement,
                        DateUtils.toTimestamp(line.getManufacturedAt()),
                        DateUtils.toTimestamp(line.getExpiredAt()), toJson(line.getData()),
                        DbSanitizer.clean(context.getRequester()), Timestamp.from(context.getRequestTime()),
                        context.getCompanyId(), line.getId());
                statement.addBatch();
            }
            int[] counts = statement.executeBatch();
            if (counts.length != lines.size()
                    || Arrays.stream(counts).anyMatch(count -> count != 1 && count != Statement.SUCCESS_NO_INFO)) {
                throw new BusinessException(ApplicationConstants.ValidationCode.inv_header_validate_persistence_failed);
            }
        } catch (SQLException exception) {
            BusinessException failure = new BusinessException(
                    ApplicationConstants.ValidationCode.inv_header_validate_persistence_failed);
            failure.initCause(exception);
            throw failure;
        } finally {
            DataSourceUtils.releaseConnection(connection, source);
        }
    }

    @Override
    public StringBuilder getInsertSql() {
        StringBuilder sql = new StringBuilder();
        String textSymbol = "(" + StringUtils.generateSymbolByQuantity(INSERT_COLUMNS.size(), "?") + ")";
        sql.append("INSERT INTO {db_schema}.inv_transaction(")
                .append(String.join(", ", INSERT_COLUMNS))
                .append(") \n");
        sql.append("VALUES ").append(textSymbol).append(" \n");

        return new StringBuilder(sql.toString().replace("{db_schema}", getDBSchema()));
    }

    @Override
    public StringBuilder getUpdateSql() {
        String sql = """
                UPDATE {db_schema}.inv_transaction SET \s
                update_by = ?, modified_date = ?, version = ?, status = ?, lot_id = ?,
                use_manual_lot = ?, selected_lot_catalog_id = ?, item_id = ?,
                pricing_method = COALESCE(?, pricing_method), \s
                site_id = ?, warehouse_id = ?, credit = ?, debit = ?, coa_id = ?, sob_id = ?, \s
                location_id = ?, to_site_id = ?, to_warehouse_id = ?, to_location_id = ?, location_path = ?, location_type = ?, \s
                ref_id = ?, ref_code = ?, ref_header_code = ?, ref_type = ?, prd_ord_id = ?, prd_ord_code = ?,
                quantity = ?, unit = ?, base_quantity = ?, base_unit = ?,
                item_packaging_id = ?, packaging_code = ?, packaging_barcode = ?, packaging_selection_source = ?, unit_cost = ?,
                standard_cost = COALESCE(?, standard_cost), total_amount = ?, cost_variance_amount = ?, adjust_diff_amount = ?, state = ?, description = ?,
                manufactured_at = ?, expired_at = ?, data = COALESCE(?, data),
                picking_execution_id = COALESCE(?, picking_execution_id),
                receipt_order_quantity = COALESCE(?, receipt_order_quantity), is_discount_item = ?
                WHERE company_id = ? AND id = ? \s
                """;

        return new StringBuilder(sql.replace("{db_schema}", getDBSchema()));
    }

    @Override
    public StringBuilder getDeleteSql() {
        String sql = "DELETE FROM {db_schema}.inv_transaction WHERE company_id = ? AND id = ?";
        return new StringBuilder(sql.replace("{db_schema}", getDBSchema()));
    }

    @Override
    public StringBuilder getDeleteOtherSql() {
        return null;
    }

    public void processSaveAll(Connection connection, RequestContext context, List<InvTransactionDTO> records) {
        processSaveAll(connection, context, records, null);
    }

    /**
     * Gán lifecycle ngay trong lượt bind batch hiện có, không duyệt riêng danh sách.
     */
    public void processSaveAll(Connection connection, RequestContext context, List<InvTransactionDTO> records,
                               Integer workflowStatus) {
        validatePricingMethodSnapshots(records);
        XDPBaseBatchSaver.processSaveAll(
                connection,
                context,
                records,
                getName(),
                this,
                (statement, requestContext, record) -> {
                    applyWorkflowStatus(record, workflowStatus);
                    insertPrePared(statement, requestContext, record);
                },
                (statement, requestContext, record) -> {
                    applyWorkflowStatus(record, workflowStatus);
                    updatePrePared(statement, requestContext, record);
                },
                InvTransactionDTO::isNew, // Kiem tra dieu kien tao moi
                record -> record.setId(Optional.ofNullable(record.getId())
                        .orElseGet(snowflakeId::nextId))  // Chỉ sinh ID khi dòng chưa có ID
        );
    }

    /**
     * Luu snapshot cau hinh serial cua cac transaction bang mot JDBC batch.
     * Method bat buoc tham gia transaction hien tai de snapshot va reservation
     * cung commit hoac cung rollback.
     */
    public int updateSerialPolicySnapshots(
            RequestContext context,
            List<InvTransaction> transactions
    ) {
        if (ObjectUtils.isEmpty(transactions)) {
            return 0;
        }
        if (!TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new BusinessException(ApplicationConstants.ValidationCode.inv_header_validate_transaction_required);
        }
        DataSource dataSource = getDataSource(context);
        Connection connection = DataSourceUtils.getConnection(dataSource);
        // Chỉ merge serialPolicy; không ghi đè expiryPolicy đã chụp khi lưu/gửi duyệt.
        String sql = """
                UPDATE %s.inv_transaction
                SET data = (COALESCE(NULLIF(data, '')::jsonb, '{}'::jsonb)
                || jsonb_build_object('serialPolicy', CAST(? AS jsonb)->'serialPolicy'))::text,
                    update_by = ?, modified_date = NOW(), version = version + 1
                WHERE company_id = ? AND id = ?
                """.formatted(getDBSchema());
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            for (InvTransaction transaction : transactions) {
                JdbcParameterBinder.bind(
                        statement,
                        toJson(transaction.getData()),
                        DbSanitizer.clean(context.getRequester()),
                        context.getCompanyId(),
                        transaction.getId());
                statement.addBatch();
            }
            int affected = 0;
            for (int count : statement.executeBatch()) {
                if (count == Statement.SUCCESS_NO_INFO) {
                    affected++;
                } else if (count > 0) {
                    affected += count;
                }
            }
            return affected;
        } catch (SQLException exception) {
            BusinessException failure =
                    new BusinessException(ApplicationConstants.ValidationCode.inv_header_validate_persistence_failed);
            failure.initCause(exception);
            throw failure;
        } finally {
            DataSourceUtils.releaseConnection(connection, dataSource);
        }
    }

    /**
     * Giao dịch mới bắt buộc phải lưu snapshot phương pháp tính giá của Item.
     * Dữ liệu cũ khi update vẫn được phép thiếu để bảo đảm tương thích; SQL update sẽ không xóa snapshot hiện có.
     */
    static void validatePricingMethodSnapshots(List<InvTransactionDTO> records) {
        if (ObjectUtils.isEmpty(records)) {
            return;
        }
        // Một lượt kiểm tra cho toàn bộ snapshot, trước khi bắt đầu ghi JDBC.
        boolean missingPricingMethod = false;
        boolean missingStandardCost = false;
        for (InvTransactionDTO dto : records) {
            if (!dto.isNew()) {
                continue;
            }
            if (ObjectUtils.isEmpty(dto.getPricingMethod())) {
                missingPricingMethod = true;
                continue;
            }
            dto.setPricingMethod(CodeValidator.validateAndNormalizePricingMethod(dto.getPricingMethod()));
            if (ApplicationConstants.PricingMethod.isStandardCost(dto.getPricingMethod())
                    && (dto.getStandardCost() == null
                    || dto.getStandardCost().compareTo(BigDecimal.ZERO) <= 0)) {
                missingStandardCost = true;
            }
        }
        // Giữ thứ tự ưu tiên lỗi cũ: mã không hợp lệ, thiếu phương pháp, thiếu giá chuẩn.
        if (missingPricingMethod) {
            throw new BusinessException(ApplicationConstants.ValidationCode.item_validate_not_found_pricing_method);
        }
        if (missingStandardCost) {
            throw new BusinessException(ApplicationConstants.ValidationCode.item_validate_required_standard_cost);
        }
    }

    private static void applyWorkflowStatus(InvTransactionDTO record, Integer workflowStatus) {
        if (workflowStatus != null && !Objects.equals(record.getStatus(), ApplicationConstants.STATUS_INACTIVE)) {
            record.setStatus(workflowStatus);
        }
    }

    void insertPrePared(PreparedStatement ps, RequestContext context, InvTransactionDTO dto) throws SQLException {
        Timestamp createdAt = new Timestamp(System.currentTimeMillis());
        Timestamp updatedAt = new Timestamp(createdAt.getTime() + 1);

        JdbcParameterBinder.bind(ps,
                context.getCompanyId(),
                DbSanitizer.clean(Optional.ofNullable(dto.getCreateBy()).orElse(context.getRequester())),
                JdbcParameterBinder.typed(createdAt, Types.TIMESTAMP),
                JdbcParameterBinder.typed(updatedAt, Types.TIMESTAMP),
                Optional.ofNullable(dto.getStatus()).orElse(ApplicationConstants.STATE_ACTIVE),
                DbSanitizer.clean(Optional.ofNullable(dto.getUpdateBy()).orElse(context.getRequester())),
                0,
                dto.getId(),
                DbSanitizer.clean(dto.getCode()),
                dto.getInvHeaderId(),
                dto.getLotId(),
                Boolean.TRUE.equals(dto.getUseManualLot()),
                dto.getSelectedLotCatalogId(),
                dto.getItemId(),
                DbSanitizer.clean(dto.getPricingMethod()),
                dto.getSiteId(),
                dto.getWarehouseId(),
                DbSanitizer.clean(dto.getCredit()),
                DbSanitizer.clean(dto.getDebit()),
                dto.getCoaId(),
                dto.getSobId(),
                dto.getLocationId(),
                dto.getToSiteId(),
                dto.getToWarehouseId(),
                dto.getToLocationId(),
                DbSanitizer.clean(dto.getLocationPath()),
                DbSanitizer.clean(dto.getLocationType()),
                dto.getRefId(),
                DbSanitizer.clean(dto.getRefCode()),
                DbSanitizer.clean(dto.getRefHeaderCode()),
                DbSanitizer.clean(dto.getRefType()),
                dto.getPrdOrdId(),
                DbSanitizer.clean(dto.getPrdOrdCode()),
                dto.getQuantity(),
                DbSanitizer.clean(dto.getUnit()),
                dto.getBaseQuantity(),
                DbSanitizer.clean(dto.getUnitBase()),
                dto.getItemPackagingId(),
                DbSanitizer.clean(dto.getPackagingCode()),
                DbSanitizer.clean(dto.getPackagingBarcode()),
                DbSanitizer.clean(dto.getPackagingSelectionSource()),
                dto.getUnitCost(),
                dto.getStandardCost(),
                dto.getTotalAmount(),
                dto.getCostVarianceAmount(),
                dto.getAdjustDiffAmount(),
                DbSanitizer.clean(dto.getState()),
                DbSanitizer.clean(dto.getDescription()),
                DateUtils.toTimestamp(dto.getManufacturedAt()),
                DateUtils.toTimestamp(dto.getExpiredAt()),
                toJson(dto.getData()),
                dto.getPickingExecutionId(),
                dto.getReceiptOrderQuantity(),
                dto.getIsDiscountItem());
    }

    void updatePrePared(PreparedStatement ps, RequestContext context, InvTransactionDTO dto) throws SQLException {
        Timestamp now = new Timestamp(System.currentTimeMillis());
        JdbcParameterBinder.bind(ps,
                DbSanitizer.clean(context.getRequester()),
                JdbcParameterBinder.typed(now, Types.TIMESTAMP),
                Optional.ofNullable(dto.getVersion()).orElse(0L) + 1,
                dto.getStatus(),
                dto.getLotId(),
                Boolean.TRUE.equals(dto.getUseManualLot()),
                dto.getSelectedLotCatalogId(),
                dto.getItemId(),
                DbSanitizer.clean(dto.getPricingMethod()),
                dto.getSiteId(),
                dto.getWarehouseId(),
                DbSanitizer.clean(dto.getCredit()),
                DbSanitizer.clean(dto.getDebit()),
                dto.getCoaId(),
                dto.getSobId(),
                dto.getLocationId(),
                dto.getToSiteId(),
                dto.getToWarehouseId(),
                dto.getToLocationId(),
                DbSanitizer.clean(dto.getLocationPath()),
                DbSanitizer.clean(dto.getLocationType()),
                dto.getRefId(),
                DbSanitizer.clean(dto.getRefCode()),
                DbSanitizer.clean(dto.getRefHeaderCode()),
                DbSanitizer.clean(dto.getRefType()),
                dto.getPrdOrdId(),
                DbSanitizer.clean(dto.getPrdOrdCode()),
                dto.getQuantity(),
                DbSanitizer.clean(dto.getUnit()),
                dto.getBaseQuantity(),
                DbSanitizer.clean(dto.getUnitBase()),
                dto.getItemPackagingId(),
                DbSanitizer.clean(dto.getPackagingCode()),
                DbSanitizer.clean(dto.getPackagingBarcode()),
                DbSanitizer.clean(dto.getPackagingSelectionSource()),
                dto.getUnitCost(),
                dto.getStandardCost(),
                dto.getTotalAmount(),
                dto.getCostVarianceAmount(),
                dto.getAdjustDiffAmount(),
                DbSanitizer.clean(dto.getState()),
                DbSanitizer.clean(dto.getDescription()),
                DateUtils.toTimestamp(dto.getManufacturedAt()),
                DateUtils.toTimestamp(dto.getExpiredAt()),
                toJson(dto.getData()),
                dto.getPickingExecutionId(),
                dto.getReceiptOrderQuantity(),
                dto.getIsDiscountItem(),
                context.getCompanyId(),
                dto.getId());
    }

    public StringBuilder getUpdateSqlByLot() {
        String sql = """
                UPDATE {db_schema}.inv_transaction SET \s
                update_by = ?, modified_date = ?, version = ?, status = ?, lot_id = ?, manufactured_at = ?, expired_at = ?,
                receipt_order_quantity = COALESCE(?, receipt_order_quantity)
                WHERE company_id = ? AND id = ? \s
                """;

        return new StringBuilder(sql.replace("{db_schema}", getDBSchema()));
    }

    public void processUpdateByLot(Connection connection, RequestContext context, List<InvTransactionDTO> records) {
        processUpdateByLot(connection, context, records, null);
    }

    /**
     * Duyệt GR-PO: đổi trạng thái cùng lượt cập nhật lot, giữ nguyên batch size.
     */
    public void processUpdateByLot(Connection connection, RequestContext context, List<InvTransactionDTO> records,
                                   Integer workflowStatus) {
        if (ObjectUtils.isEmpty(records)) {
            throw new BusinessException(ApplicationConstants.ValidationCode.not_found_data_save);
        }

        // Connection connection = null;
        try {
            // connection = DataSourceUtils.getConnection(dataSource);
            try (PreparedStatement psUpdate = connection.prepareStatement(getUpdateSqlByLot().toString())) {
                int count = 0;
                int batchSize = 3500;

                for (InvTransactionDTO dto : records) {
                    applyWorkflowStatus(dto, workflowStatus);
                    updateLotPrePared(psUpdate, context, dto);
                    psUpdate.addBatch();
                    count++;

                    if (count % batchSize == 0) {
                        psUpdate.executeBatch();
                    }
                }

                psUpdate.executeBatch();
                log.info("---> InvTransactionCustomRepo.updateLotByIds() ---> Count: {}", count);
            }

        } catch (SQLException e) {
            String message = Optional.ofNullable(e.getNextException())
                    .map(SQLException::getMessage)
                    .orElse(e.getMessage());
            String messageDetail =
                    MessageContext.getMessage(ApplicationConstants.ValidationCode.data_save_error_when_save.getMsg(),
                            new Object[]{message});
            log.error("---> InvTransactionCustomRepo.updateLotByIds() ---> Error: {}", messageDetail);
            throw new BusinessException("1997", messageDetail, e.getMessage());
        } finally {
            // DataSourceUtils.releaseConnection(connection, dataSource);
        }
    }

    void updateLotPrePared(PreparedStatement preparedStatement, RequestContext context, InvTransactionDTO dto)
            throws SQLException {
        Timestamp now = new Timestamp(System.currentTimeMillis());

        JdbcParameterBinder.bind(preparedStatement,
                context.getRequester(),
                JdbcParameterBinder.typed(now, Types.TIMESTAMP),
                Optional.ofNullable(dto.getVersion()).orElse(0L) + 1,
                dto.getStatus(),
                dto.getLotId(),
                DateUtils.toTimestamp(dto.getManufacturedAt()),
                DateUtils.toTimestamp(dto.getExpiredAt()),
                dto.getReceiptOrderQuantity(),
                context.getCompanyId(),
                dto.getId());
    }

}
