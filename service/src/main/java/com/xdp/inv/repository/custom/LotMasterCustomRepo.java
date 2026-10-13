package com.xdp.inv.repository.custom;

import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.dto.LotMasterDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.DateUtils;
import com.xdp.scm_inv.sdk.utils.DbSanitizer;
import com.xdp.scm_inv.sdk.utils.StringUtils;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.sql.*;
import java.util.List;
import java.util.Optional;

@Service
@RequiredArgsConstructor
@Slf4j
@FieldDefaults(level = AccessLevel.PRIVATE)
public class LotMasterCustomRepo extends AbstractSqlProvider {

    private static final List<String> INSERT_COLUMNS = List.of(
            "company_id", "create_by", "create_date", "modified_date", "status", "update_by", "version",
            "id", "code", "trans_code", "trans_type", "type", "inv_header_id", "inv_transaction_id",
            "lot_catalog_id", "lot_binding_id", "index", "item_id", "site_id", "warehouse_id", "receiver_date",
            "expired_date", "manufactured_at", "location_id", "location_type", "quantity",
            "available", "unit", "unit_cost",
            "total_amount", "description"
    );

    public String getName() {
        return LotMasterCustomRepo.class.getSimpleName();
    }

    @Override
    public StringBuilder getInsertSql() {
        StringBuilder sql = new StringBuilder();
        String textSymbol = "(" + StringUtils.generateSymbolByQuantity(INSERT_COLUMNS.size(), "?") + ")";
        sql.append("INSERT INTO {db_schema}.lot_master( \n");
        sql.append(String.join(", ", INSERT_COLUMNS)).append(") \n");
        sql.append("VALUES ").append(textSymbol).append(" \n");

        return new StringBuilder(sql.toString().replace("{db_schema}", getDBSchema()));
    }

    /**
     * Cập nhật lượng/giá không ghi lại ngày lô từ DTO có thể đã cũ.
     * NSX/HSD được xác định khi tạo; đổi HSD phải qua nghiệp vụ amendment có khóa.
     */
    @Override
    public StringBuilder getUpdateSql() {
        String sql = """
                UPDATE {db_schema}.lot_master SET \s
                update_by = ?, modified_date = ?, version = ?, status = ?, code = ?, trans_code = ?, trans_type = ?, \s
                type = ?, inv_header_id = ?, inv_transaction_id = ?, lot_catalog_id = ?, lot_binding_id = ?, index = ?, item_id = ?, \s
                site_id = ?, warehouse_id = ?, \s
                location_id = ?, location_type = ?, quantity = ?, available = ?,
                unit = ?, unit_cost = ?, total_amount = ?, description = ? \s
                WHERE company_id = ? AND id = ? \s
                """;

        return new StringBuilder(sql.replace("{db_schema}", getDBSchema()));
    }

    @Override
    public StringBuilder getDeleteSql() {
        String sql = "DELETE FROM {db_schema}.lot_master WHERE company_id = ? AND id = ?";
        return new StringBuilder(sql.replace("{db_schema}", getDBSchema()));
    }

    @Override
    public StringBuilder getDeleteOtherSql() {
        return null;
    }

    public void processSaveAll(Connection connection, RequestContext context, List<LotMasterDTO> records) {
        XDPBaseBatchSaver.processSaveAll(
                connection,
                context,
                records,
                getName(),
                this,
                this::insertPrePared,
                this::updatePrePared,
                LotMasterDTO::isNew, // Kiem tra dieu kien tao moi
                record -> record.setId(Optional.ofNullable(record.getId()).orElse(snowflakeId.nextId()))  // Bo sung them cua Insert neu chua co ID tu tao ID
        );
    }

    void insertPrePared(PreparedStatement preparedStatement, RequestContext context, LotMasterDTO dto) throws SQLException {
        Timestamp createdAt = new Timestamp(System.currentTimeMillis());
        Timestamp updatedAt = new Timestamp(createdAt.getTime() + 1);

        JdbcParameterBinder.bind(preparedStatement,
                context.getCompanyId(),
                Optional.ofNullable(dto.getCreateBy()).orElse(context.getRequester()),
                JdbcParameterBinder.typed(createdAt, Types.TIMESTAMP),
                JdbcParameterBinder.typed(updatedAt, Types.TIMESTAMP),
                Optional.ofNullable(dto.getStatus()).orElse(ApplicationConstants.STATE_ACTIVE),
                Optional.ofNullable(dto.getUpdateBy()).orElse(context.getRequester()),
                0,
                dto.getId(),
                DbSanitizer.clean(dto.getCode()),
                DbSanitizer.clean(dto.getTransCode()),
                DbSanitizer.clean(dto.getTransType()),
                DbSanitizer.clean(dto.getType()),
                dto.getInvHeaderId(),
                dto.getInvTransactionId(),
                dto.getLotCatalogId(),
                dto.getLotBindingId(),
                dto.getIndex(),
                dto.getItemId(),
                dto.getSiteId(),
                dto.getWarehouseId(),
                DateUtils.toTimestamp(dto.getReceiverDate()),
                DateUtils.toTimestamp(dto.getExpiredDate()),
                DateUtils.toTimestamp(dto.getManufacturedAt()),
                dto.getLocationId(),
                DbSanitizer.clean(dto.getLocationType()),
                dto.getQuantity(),
                dto.getAvailable(),
                DbSanitizer.clean(dto.getUnit()),
                dto.getUnitCost(),
                dto.getTotalAmount(),
                DbSanitizer.clean(dto.getDescription()));
    }

    void updatePrePared(PreparedStatement preparedStatement, RequestContext context, LotMasterDTO dto) throws SQLException {
        Timestamp now = new Timestamp(System.currentTimeMillis());

        JdbcParameterBinder.bind(preparedStatement,
                context.getRequester(),
                JdbcParameterBinder.typed(now, Types.TIMESTAMP),
                Optional.ofNullable(dto.getVersion()).orElse(0L) + 1,
                dto.getStatus(),
                DbSanitizer.clean(dto.getCode()),
                DbSanitizer.clean(dto.getTransCode()),
                DbSanitizer.clean(dto.getTransType()),
                DbSanitizer.clean(dto.getType()),
                dto.getInvHeaderId(),
                dto.getInvTransactionId(),
                dto.getLotCatalogId(),
                dto.getLotBindingId(),
                dto.getIndex(),
                dto.getItemId(),
                dto.getSiteId(),
                dto.getWarehouseId(),
                dto.getLocationId(),
                DbSanitizer.clean(dto.getLocationType()),
                dto.getQuantity(),
                dto.getAvailable(),
                DbSanitizer.clean(dto.getUnit()),
                dto.getUnitCost(),
                dto.getTotalAmount(),
                DbSanitizer.clean(dto.getDescription()),
                context.getCompanyId(),
                dto.getId());
    }

}
