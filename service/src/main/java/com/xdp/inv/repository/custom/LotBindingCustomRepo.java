package com.xdp.inv.repository.custom;

import com.xdp.inv.model.LotBinding;
import com.xdp.inv.service.ManualLotReceiptResolver.PendingBinding;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import org.springframework.stereotype.Service;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;

/** Ghi binding theo batch trên connection duyệt GR; không tự commit/đổi datasource. */
@Service
public class LotBindingCustomRepo extends AbstractSqlProvider {
    @Override public String getName() { return LotBindingCustomRepo.class.getSimpleName(); }

    @Override public StringBuilder getInsertSql() {
        return new StringBuilder(withSchema("""
                INSERT INTO {{schema}}.lot_binding
                (id, company_id, lot_catalog_id, item_id, site_id, warehouse_id,
                 binding_level, location_id, first_source_type, first_header_id,
                 first_transaction_id, first_used_at, last_used_at, state, status,
                 version, create_by, create_date, update_by, modified_date)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """));
    }

    @Override public StringBuilder getUpdateSql() {
        // Version chặn lost update nếu writer khác không giữ cùng Redis lock.
        // Không thay danh tính hoặc thông tin lần sử dụng đầu tiên của binding.
        return new StringBuilder(withSchema("""
                UPDATE {{schema}}.lot_binding
                SET last_used_at = ?, update_by = ?, modified_date = ?, version = version + 1
                WHERE company_id = ? AND id = ? AND version = ?
                """));
    }

    @Override public StringBuilder getDeleteSql() { return null; }
    @Override public StringBuilder getDeleteOtherSql() { return null; }

    public void processSaveAll(Connection connection, RequestContext context, List<PendingBinding> records) {
        if (records == null || records.isEmpty()) return;
        try (PreparedStatement insert = connection.prepareStatement(getInsertSql().toString());
             PreparedStatement update = connection.prepareStatement(getUpdateSql().toString())) {
            int inserted = 0;
            int updated = 0;
            for (PendingBinding record : records) {
                LotBinding binding = record.binding();
                if (!context.getCompanyId().equals(binding.getCompanyId())) {
                    throw new BusinessException(ApplicationConstants.ValidationCode.lot_binding_company_mismatch);
                }
                if (record.insert()) {
                    bindInsert(insert, context, binding);
                    insert.addBatch();
                    if (++inserted % getBatchSize() == 0) {
                        checkCounts(insert.executeBatch());
                        insert.clearBatch();
                    }
                } else {
                    JdbcParameterBinder.bind(update, timestamp(binding.getLastUsedAt()),
                            context.getRequester(), timestamp(binding.getModifiedDate()),
                            context.getCompanyId(), binding.getId(),
                            binding.getVersion() == null ? 0L : binding.getVersion());
                    update.addBatch();
                    if (++updated % getBatchSize() == 0) {
                        checkCounts(update.executeBatch());
                        update.clearBatch();
                    }
                }
            }
            if (inserted % getBatchSize() != 0) checkCounts(insert.executeBatch());
            if (updated % getBatchSize() != 0) checkCounts(update.executeBatch());
        } catch (SQLException error) {
            // Giữ nguyên nguyên nhân SQL cho log nội bộ, trả message key cho API.
            BusinessException failure = new BusinessException(
                    ApplicationConstants.ValidationCode.lot_binding_save_failed);
            failure.initCause(error);
            throw failure;
        }
    }

    private void bindInsert(PreparedStatement statement, RequestContext context, LotBinding binding)
            throws SQLException {
        JdbcParameterBinder.bind(statement, binding.getId(), context.getCompanyId(),
                binding.getLotCatalogId(), binding.getItemId(), binding.getSiteId(), binding.getWarehouseId(),
                binding.getBindingLevel(), binding.getLocationId(), binding.getFirstSourceType(),
                binding.getFirstHeaderId(), binding.getFirstTransactionId(), timestamp(binding.getFirstUsedAt()),
                timestamp(binding.getLastUsedAt()), binding.getState(), binding.getStatus(), 0L,
                binding.getCreateBy(), timestamp(binding.getCreateDate()), context.getRequester(),
                timestamp(binding.getModifiedDate()));
    }

    private static Timestamp timestamp(Instant value) {
        return value == null ? null : Timestamp.from(value);
    }

    private static void checkCounts(int[] counts) {
        for (int count : counts) {
            if (count != 1 && count != Statement.SUCCESS_NO_INFO) {
                // Không bỏ qua binding mất hoặc version cũ; caller rollback toàn bộ GR.
                throw new BusinessException(count == 0
                        ? ApplicationConstants.ValidationCode.lot_binding_concurrent_update
                        : ApplicationConstants.ValidationCode.lot_binding_save_failed);
            }
        }
    }
}
