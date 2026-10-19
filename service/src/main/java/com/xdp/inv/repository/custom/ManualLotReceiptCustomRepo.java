package com.xdp.inv.repository.custom;

import com.xdp.inv.model.LotBinding;
import com.xdp.inv.model.LotCatalog;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.LotMasterDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ValidationCode;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * Đọc snapshot lô thủ công theo chunk và ghi catalog ở batch cuối GR.
 * Các thao tác ghi dùng connection của caller để rollback cùng binding, tồn và lịch sử.
 */
@Repository
@RequiredArgsConstructor
public class ManualLotReceiptCustomRepo extends AbstractSqlProvider {

    private final NamedParameterJdbcTemplate namedParameterJdbcTemplate;

    @Override
    public String getName() {
        return ManualLotReceiptCustomRepo.class.getSimpleName();
    }

    @Override
    public StringBuilder getInsertSql() {
        return null;
    }

    @Override
    public StringBuilder getUpdateSql() {
        // Chỉ catalog chưa từng bind được fill ngày thiếu. Version bảo vệ writer
        // không giữ cùng Redis lock; không thay ngày đã khai báo hoặc danh tính lô.
        return new StringBuilder(withSchema("""
                UPDATE {{schema}}.lot_catalog c
                SET manufactured_at = COALESCE(c.manufactured_at, ?),
                    expired_at = COALESCE(c.expired_at, ?),
                    update_by = ?, modified_date = ?, version = c.version + 1
                WHERE c.company_id = ? AND c.id = ? AND c.version = ? AND c.status = 1
                  AND NOT EXISTS (SELECT 1 FROM {{schema}}.lot_binding b
                      WHERE b.company_id = c.company_id AND b.lot_catalog_id = c.id)
                """));
    }

    @Override
    public StringBuilder getDeleteSql() {
        return null;
    }

    @Override
    public StringBuilder getDeleteOtherSql() {
        return null;
    }

    public List<ReceiptCatalog> findReceiptCatalogs(RequestContext context, Set<Long> catalogIds) {
        return findReceiptCatalogs(context, catalogIds.stream().sorted().toList(), "c.id");
    }

    public List<ReceiptCatalog> findReceiptCatalogsByCodes(RequestContext context, Set<String> codes) {
        return findReceiptCatalogs(context, codes.stream().sorted().toList(), "c.normalized_code");
    }

    private List<ReceiptCatalog> findReceiptCatalogs(RequestContext context, List<?> keys, String keyColumn) {
        if (keys.isEmpty()) {
            return List.of();
        }
        // Giữ cả binding inactive để không coi nhầm catalog đã dùng thành catalog mới.
        String sql = withSchema("""
                SELECT c.id, c.company_id, c.code, c.normalized_code, c.status, c.version,
                       c.valid_from, c.valid_to, c.manufactured_at, c.expired_at,
                       b.id AS binding_id, b.item_id, b.site_id, b.warehouse_id,
                       b.location_id, b.binding_level, b.state AS binding_state,
                       b.status AS binding_status, b.version AS binding_version,
                       b.first_source_type, b.first_header_id, b.first_transaction_id,
                       b.first_used_at, b.last_used_at, b.create_by, b.create_date,
                       b.update_by, b.modified_date, lm.id AS lot_id
                FROM {{schema}}.lot_catalog c
                LEFT JOIN {{schema}}.lot_binding b
                    ON b.company_id = c.company_id AND b.lot_catalog_id = c.id
                LEFT JOIN {{schema}}.lot_master lm
                    ON lm.company_id = c.company_id AND lm.lot_binding_id = b.id
                WHERE c.company_id = :companyId AND %s IN (:ids)
                ORDER BY c.id
                """.formatted(keyColumn));
        List<ReceiptCatalog> result = new ArrayList<>();
        for (int offset = 0; offset < keys.size(); offset += getBatchSize()) {
            MapSqlParameterSource parameters = new MapSqlParameterSource("companyId", context.getCompanyId())
                    .addValue("ids", keys.subList(offset, Math.min(offset + getBatchSize(), keys.size())));
            result.addAll(namedParameterJdbcTemplate.query(sql, parameters, (row, index) -> receiptCatalog(row)));
        }
        return result;
    }

    public List<LotMasterDTO> findReceiptMasters(RequestContext context, Set<Long> lotIds) {
        if (lotIds.isEmpty()) {
            return List.of();
        }
        // Caller đã khóa lot; đọc snapshot số dư bằng JDBC, không dùng entity JPA cũ.
        String sql = withSchema("""
                SELECT id, company_id, code, trans_code, trans_type, type,
                       inv_header_id, inv_transaction_id, lot_catalog_id, lot_binding_id,
                       index, item_id, site_id, warehouse_id, location_id, location_type,
                       receiver_date, manufactured_at, expired_date, quantity, available,
                       unit, unit_cost, total_amount, description, status, version,
                       create_by, create_date, update_by, modified_date
                FROM {{schema}}.lot_master
                WHERE company_id = :companyId AND id IN (:ids)
                ORDER BY id
                """);
        List<Long> ids = lotIds.stream().sorted().toList();
        List<LotMasterDTO> result = new ArrayList<>();
        for (int offset = 0; offset < ids.size(); offset += getBatchSize()) {
            MapSqlParameterSource parameters = parameters(context,
                    ids.subList(offset, Math.min(offset + getBatchSize(), ids.size())));
            result.addAll(namedParameterJdbcTemplate.query(sql, parameters, (row, index) -> LotMasterDTO.builder()
                    .id(row.getObject("id", Long.class)).companyId(context.getCompanyId())
                    .code(row.getString("code")).transCode(row.getString("trans_code"))
                    .transType(row.getString("trans_type")).type(row.getString("type"))
                    .invHeaderId(row.getObject("inv_header_id", Long.class))
                    .invTransactionId(row.getObject("inv_transaction_id", Long.class))
                    .lotCatalogId(row.getObject("lot_catalog_id", Long.class))
                    .lotBindingId(row.getObject("lot_binding_id", Long.class))
                    .index(row.getObject("index", Long.class)).itemId(row.getObject("item_id", Long.class))
                    .siteId(row.getObject("site_id", Long.class))
                    .warehouseId(row.getObject("warehouse_id", Long.class))
                    .locationId(row.getObject("location_id", Long.class))
                    .locationType(row.getString("location_type"))
                    .receiverDate(instant(row, "receiver_date")).manufacturedAt(instant(row, "manufactured_at"))
                    .expiredDate(instant(row, "expired_date")).quantity(row.getBigDecimal("quantity"))
                    .available(row.getBigDecimal("available")).unit(row.getString("unit"))
                    .unitCost(row.getBigDecimal("unit_cost")).totalAmount(row.getBigDecimal("total_amount"))
                    .description(row.getString("description")).status(row.getObject("status", Integer.class))
                    .version(row.getObject("version", Long.class))
                    .createBy(row.getString("create_by")).createDate(instant(row, "create_date"))
                    .updateBy(row.getString("update_by")).modifiedDate(instant(row, "modified_date"))
                    .isNew(false).build()));
        }
        return result;
    }

    public void processUpdateReceiptDates(Connection connection, RequestContext context, List<LotCatalog> catalogs) {
        if (catalogs == null || catalogs.isEmpty()) {
            return;
        }
        // Connection thuộc transaction GR; SQL kiểm tra company/version và catalog chưa bind.
        try (PreparedStatement statement = connection.prepareStatement(getUpdateSql().toString())) {
            int count = 0;
            for (LotCatalog catalog : catalogs) {
                if (!context.getCompanyId().equals(catalog.getCompanyId())) {
                    throw new BusinessException(ValidationCode.lot_policy_catalog_not_eligible);
                }
                JdbcParameterBinder.bind(statement, timestamp(catalog.getManufacturedAt()),
                        timestamp(catalog.getExpiredAt()), context.getRequester(), timestamp(catalog.getModifiedDate()),
                        context.getCompanyId(), catalog.getId(), catalog.getVersion() == null ? 0L : catalog.getVersion());
                statement.addBatch();
                if (++count % getBatchSize() == 0) {
                    checkCounts(statement.executeBatch());
                    statement.clearBatch();
                }
            }
            if (count % getBatchSize() != 0) {
                checkCounts(statement.executeBatch());
            }
        } catch (SQLException error) {
            BusinessException failure = new BusinessException(ValidationCode.inv_header_validate_persistence_failed);
            failure.initCause(error);
            throw failure;
        }
    }

    public void processInsertCatalogs(Connection connection, RequestContext context, List<LotCatalog> catalogs) {
        if (catalogs == null || catalogs.isEmpty()) {
            return;
        }
        // Ghi catalog trước binding/master, cùng connection và không commit riêng.
        String sql = withSchema("""
                INSERT INTO {{schema}}.lot_catalog (
                    company_id, id, code, normalized_code, name, description,
                    valid_from, valid_to, manufactured_at, expired_at, status, version,
                    create_by, create_date, update_by, modified_date
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """);
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            int count = 0;
            for (LotCatalog catalog : catalogs) {
                if (!context.getCompanyId().equals(catalog.getCompanyId())) {
                    throw new BusinessException(ValidationCode.lot_policy_catalog_not_eligible);
                }
                JdbcParameterBinder.bind(statement, context.getCompanyId(), catalog.getId(), catalog.getCode(),
                        catalog.getNormalizedCode(), catalog.getName(), catalog.getDescription(),
                        timestamp(catalog.getValidFrom()), timestamp(catalog.getValidTo()),
                        timestamp(catalog.getManufacturedAt()), timestamp(catalog.getExpiredAt()),
                        catalog.getStatus(), 0L, context.getRequester(), timestamp(catalog.getCreateDate()),
                        context.getRequester(), timestamp(catalog.getModifiedDate()));
                statement.addBatch();
                if (++count % getBatchSize() == 0) {
                    checkCounts(statement.executeBatch());
                    statement.clearBatch();
                }
            }
            if (count % getBatchSize() != 0) {
                checkCounts(statement.executeBatch());
            }
        } catch (SQLException error) {
            BusinessException failure = new BusinessException(ValidationCode.inv_header_validate_persistence_failed);
            failure.initCause(error);
            throw failure;
        }
    }

    private static ReceiptCatalog receiptCatalog(ResultSet row) throws SQLException {
        // Map tách khỏi JPA; binding/lotId null phản ánh chưa có liên kết/master.
        LotCatalog catalog = LotCatalog.builder().id(row.getObject("id", Long.class))
                .companyId(row.getObject("company_id", Long.class)).code(row.getString("code"))
                .normalizedCode(row.getString("normalized_code"))
                .status(row.getObject("status", Integer.class)).version(row.getObject("version", Long.class))
                .validFrom(instant(row, "valid_from")).validTo(instant(row, "valid_to"))
                .manufacturedAt(instant(row, "manufactured_at")).expiredAt(instant(row, "expired_at")).build();
        Long bindingId = row.getObject("binding_id", Long.class);
        LotBinding binding = bindingId == null ? null : LotBinding.builder().id(bindingId)
                .companyId(catalog.getCompanyId()).lotCatalogId(catalog.getId())
                .itemId(row.getObject("item_id", Long.class)).siteId(row.getObject("site_id", Long.class))
                .warehouseId(row.getObject("warehouse_id", Long.class))
                .locationId(row.getObject("location_id", Long.class)).bindingLevel(row.getString("binding_level"))
                .state(row.getString("binding_state")).status(row.getObject("binding_status", Integer.class))
                .version(row.getObject("binding_version", Long.class)).firstSourceType(row.getString("first_source_type"))
                .firstHeaderId(row.getObject("first_header_id", Long.class))
                .firstTransactionId(row.getObject("first_transaction_id", Long.class))
                .firstUsedAt(instant(row, "first_used_at")).lastUsedAt(instant(row, "last_used_at"))
                .createBy(row.getString("create_by")).createDate(instant(row, "create_date"))
                .updateBy(row.getString("update_by")).modifiedDate(instant(row, "modified_date")).build();
        return new ReceiptCatalog(catalog, binding, row.getObject("lot_id", Long.class));
    }

    private static MapSqlParameterSource parameters(RequestContext context, List<Long> ids) {
        return new MapSqlParameterSource("companyId", context.getCompanyId()).addValue("ids", ids);
    }

    private static Instant instant(ResultSet row, String column) throws SQLException {
        Timestamp value = row.getTimestamp(column);
        return value == null ? null : value.toInstant();
    }

    private static Timestamp timestamp(Instant value) {
        return value == null ? null : Timestamp.from(value);
    }

    private static void checkCounts(int[] counts) {
        for (int count : counts) {
            // Không bỏ qua bản ghi mất version/đã bind; lỗi phải rollback toàn bộ GR.
            if (count != 1 && count != Statement.SUCCESS_NO_INFO) {
                throw new BusinessException(ValidationCode.lot_policy_catalog_not_eligible);
            }
        }
    }

    /**
     * Snapshot catalog và dấu vết sử dụng đọc cùng query, chưa chứa số dư master.
     *
     * @param catalog danh mục lô cùng tenant
     * @param binding liên kết đã có, kể cả inactive để không coi nhầm là catalog chưa dùng
     * @param lotId master cần khóa và đọc lại; null khi chưa có master
     */
    public record ReceiptCatalog(
            LotCatalog catalog,

            LotBinding binding,

            Long lotId) {
    }
}
