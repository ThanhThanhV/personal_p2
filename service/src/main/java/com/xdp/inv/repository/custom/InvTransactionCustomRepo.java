package com.xdp.inv.repository.custom;

import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.DbSanitizer;
import com.xdp.scm_inv.sdk.utils.StringUtils;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.utils.MessageContext;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.ObjectUtils;
import org.springframework.stereotype.Service;

import java.sql.*;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

@Service
@RequiredArgsConstructor
@Slf4j
@FieldDefaults(level = AccessLevel.PRIVATE)
public class InvTransactionCustomRepo extends AbstractSqlProvider {

    private static final List<String> INSERT_COLUMNS = List.of(
            "company_id", "create_by", "create_date", "modified_date", "status", "update_by", "version",
            "id", "code", "inv_header_id", "lot_id", "item_id", "pricing_method", "site_id", "warehouse_id",
            "credit", "debit", "coa_id", "sob_id", "location_id", "location_path", "location_type",
            "ref_id", "ref_code", "ref_header_code", "quantity", "unit", "item_packaging_id",
            "packaging_code", "packaging_barcode", "packaging_selection_source", "unit_cost", "standard_cost", "total_amount",
            "adjust_diff_amount", "state", "description"
    );

    public String getName() {
        return InvTransactionCustomRepo.class.getSimpleName();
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
                update_by = ?, modified_date = ?, version = ?, status = ?, lot_id = ?, item_id = ?,
                pricing_method = COALESCE(?, pricing_method), \s
                site_id = ?, warehouse_id = ?, credit = ?, debit = ?, coa_id = ?, sob_id = ?, \s
                location_id = ?, location_path = ?, location_type = ?, \s
                ref_id = ?, ref_code = ?, ref_header_code = ?, quantity = ?, unit = ?,
                item_packaging_id = ?, packaging_code = ?, packaging_barcode = ?, packaging_selection_source = ?, unit_cost = ?,
                standard_cost = COALESCE(?, standard_cost), total_amount = ?, adjust_diff_amount = ?, state = ?, description = ? \s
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
        validatePricingMethodSnapshots(records);
        XDPBaseBatchSaver.processSaveAll(
                connection,
                context,
                records,
                getName(),
                this,
                this::insertPrePared,
                this::updatePrePared,
                InvTransactionDTO::isNew, // Kiem tra dieu kien tao moi
                record -> record.setId(Optional.ofNullable(record.getId()).orElse(snowflakeId.nextId()))  // Bo sung them cua Insert neu chua co ID tu tao ID
        );
    }

    /**
     * Giao dịch mới bắt buộc phải lưu snapshot phương pháp tính giá của Item.
     * Dữ liệu cũ khi update vẫn được phép thiếu để bảo đảm tương thích; SQL update sẽ không xóa snapshot hiện có.
     */
    static void validatePricingMethodSnapshots(List<InvTransactionDTO> records) {
        if (ObjectUtils.isEmpty(records)) {
            return;
        }
        // Giao dịch mới chỉ chấp nhận mã phương pháp tính giá chính thức.
        records.stream()
                .filter(InvTransactionDTO::isNew)
                .filter(dto -> ObjectUtils.isNotEmpty(dto.getPricingMethod()))
                .forEach(dto -> dto.setPricingMethod(
                        com.xdp.scm_inv.sdk.utils.CodeValidator.validateAndNormalizePricingMethod(
                                dto.getPricingMethod())));

        records.stream()
                .filter(InvTransactionDTO::isNew)
                .filter(dto -> ObjectUtils.isEmpty(dto.getPricingMethod()))
                .findFirst()
                .ifPresent(dto -> {
                    throw new BusinessException(
                            ApplicationConstants.ValidationCode.item_validate_not_found_pricing_method
                    );
                });

        records.stream()
                .filter(InvTransactionDTO::isNew)
                .filter(dto -> ApplicationConstants.PricingMethod.isStandardCost(dto.getPricingMethod()))
                .filter(dto -> dto.getStandardCost() == null
                        || dto.getStandardCost().compareTo(java.math.BigDecimal.ZERO) <= 0)
                .findFirst()
                .ifPresent(dto -> {
                    throw new BusinessException(
                            ApplicationConstants.ValidationCode.item_validate_required_standard_cost);
                });
    }

    private void insertPrePared(PreparedStatement ps, RequestContext context, InvTransactionDTO dto) throws SQLException {
        Timestamp createdAt = new Timestamp(System.currentTimeMillis());
        Timestamp updatedAt = new Timestamp(createdAt.getTime() + 1);
        int index = 1;

        ps.setObject(index++, context.getCompanyId());
        ps.setObject(index++, DbSanitizer.clean(Optional.ofNullable(dto.getCreateBy()).orElse(context.getRequester())));
        ps.setObject(index++, createdAt, Types.TIMESTAMP);
        ps.setObject(index++, updatedAt, Types.TIMESTAMP);
        ps.setObject(index++, Optional.ofNullable(dto.getStatus()).orElse(ApplicationConstants.STATE_ACTIVE));
        ps.setObject(index++, DbSanitizer.clean(Optional.ofNullable(dto.getUpdateBy()).orElse(context.getRequester())));
        ps.setObject(index++, 0);
        ps.setObject(index++, dto.getId());
        ps.setObject(index++, DbSanitizer.clean(dto.getCode()));
        ps.setObject(index++, dto.getInvHeaderId());
        ps.setObject(index++, dto.getLotId());
        ps.setObject(index++, dto.getItemId());
        ps.setObject(index++, DbSanitizer.clean(dto.getPricingMethod()));
        ps.setObject(index++, dto.getSiteId());
        ps.setObject(index++, dto.getWarehouseId());
        ps.setObject(index++, DbSanitizer.clean(dto.getCredit()));
        ps.setObject(index++, DbSanitizer.clean(dto.getDebit()));
        ps.setObject(index++, dto.getCoaId());
        ps.setObject(index++, dto.getSobId());
        ps.setObject(index++, dto.getLocationId());
        ps.setObject(index++, DbSanitizer.clean(dto.getLocationPath()));
        ps.setObject(index++, DbSanitizer.clean(dto.getLocationType()));
        ps.setObject(index++, dto.getRefId());
        ps.setObject(index++, DbSanitizer.clean(dto.getRefCode()));
        ps.setObject(index++, DbSanitizer.clean(dto.getRefHeaderCode()));
        ps.setObject(index++, dto.getQuantity());
        ps.setObject(index++, DbSanitizer.clean(dto.getUnit()));
        ps.setObject(index++, dto.getItemPackagingId());
        ps.setObject(index++, DbSanitizer.clean(dto.getPackagingCode()));
        ps.setObject(index++, DbSanitizer.clean(dto.getPackagingBarcode()));
        ps.setObject(index++, DbSanitizer.clean(dto.getPackagingSelectionSource()));
        ps.setObject(index++, dto.getUnitCost());
        ps.setObject(index++, dto.getStandardCost());
        ps.setObject(index++, dto.getTotalAmount());
        ps.setObject(index++, dto.getAdjustDiffAmount());
        ps.setObject(index++, DbSanitizer.clean(dto.getState()));
        ps.setObject(index, DbSanitizer.clean(dto.getDescription()));
    }

    private void updatePrePared(PreparedStatement ps, RequestContext context, InvTransactionDTO dto) throws SQLException {
        Timestamp now = new Timestamp(System.currentTimeMillis());
        int index = 1;

        ps.setObject(index++, DbSanitizer.clean(context.getRequester()));
        ps.setObject(index++, now, Types.TIMESTAMP);
        ps.setObject(index++, Optional.ofNullable(dto.getVersion()).orElse(0L) + 1);
        ps.setObject(index++, dto.getStatus());
        ps.setObject(index++, dto.getLotId());
        ps.setObject(index++, dto.getItemId());
        ps.setObject(index++, DbSanitizer.clean(dto.getPricingMethod()));
        ps.setObject(index++, dto.getSiteId());
        ps.setObject(index++, dto.getWarehouseId());
        ps.setObject(index++, DbSanitizer.clean(dto.getCredit()));
        ps.setObject(index++, DbSanitizer.clean(dto.getDebit()));
        ps.setObject(index++, dto.getCoaId());
        ps.setObject(index++, dto.getSobId());
        ps.setObject(index++, dto.getLocationId());
        ps.setObject(index++, DbSanitizer.clean(dto.getLocationPath()));
        ps.setObject(index++, DbSanitizer.clean(dto.getLocationType()));
        ps.setObject(index++, dto.getRefId());
        ps.setObject(index++, DbSanitizer.clean(dto.getRefCode()));
        ps.setObject(index++, DbSanitizer.clean(dto.getRefHeaderCode()));
        ps.setObject(index++, dto.getQuantity());
        ps.setObject(index++, DbSanitizer.clean(dto.getUnit()));
        ps.setObject(index++, dto.getItemPackagingId());
        ps.setObject(index++, DbSanitizer.clean(dto.getPackagingCode()));
        ps.setObject(index++, DbSanitizer.clean(dto.getPackagingBarcode()));
        ps.setObject(index++, DbSanitizer.clean(dto.getPackagingSelectionSource()));
        ps.setObject(index++, dto.getUnitCost());
        ps.setObject(index++, dto.getStandardCost());
        ps.setObject(index++, dto.getTotalAmount());
        ps.setObject(index++, dto.getAdjustDiffAmount());
        ps.setObject(index++, DbSanitizer.clean(dto.getState()));
        ps.setObject(index++, DbSanitizer.clean(dto.getDescription()));
        ps.setObject(index++, context.getCompanyId());
        ps.setObject(index, dto.getId());
    }

    public StringBuilder getUpdateSqlByLot() {
        String sql = """
                UPDATE {db_schema}.inv_transaction SET \s
                update_by = ?, modified_date = ?, version = ?, status = ?, lot_id = ? \s
                WHERE company_id = ? AND id = ? \s
                """;

        return new StringBuilder(sql.replace("{db_schema}", getDBSchema()));
    }

    public void processUpdateByLot(Connection connection, RequestContext context, List<InvTransactionDTO> records) {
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
            String messageDetail = MessageContext.getMessage(ApplicationConstants.ValidationCode.data_save_error_when_save.getMsg(), new Object[]{message});
            log.error("---> InvTransactionCustomRepo.updateLotByIds() ---> Error: {}", messageDetail);
            throw new BusinessException("1997", messageDetail, e.getMessage());
        } finally {
            // DataSourceUtils.releaseConnection(connection, dataSource);
        }
    }

    private void updateLotPrePared(PreparedStatement preparedStatement, RequestContext context, InvTransactionDTO dto) throws SQLException {
        Timestamp now = new Timestamp(System.currentTimeMillis());

        preparedStatement.setObject(1, context.getRequester());
        preparedStatement.setObject(2, now, Types.TIMESTAMP);
        preparedStatement.setObject(3, Optional.ofNullable(dto.getVersion()).orElse(0L) + 1);
        preparedStatement.setObject(4, dto.getStatus());
        preparedStatement.setObject(5, dto.getLotId());
        preparedStatement.setObject(6, context.getCompanyId());
        preparedStatement.setObject(7, dto.getId());
    }

}
