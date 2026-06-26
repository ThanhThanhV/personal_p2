package com.xdp.inv.repository.custom;

import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.dto.ItemWarehouseDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.StringUtils;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.sql.*;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

@Service
@RequiredArgsConstructor
@Slf4j
@FieldDefaults(level = AccessLevel.PRIVATE)
public class ItemWarehouseCustomRepo extends AbstractSqlProvider {

    public String getName() {
        return ItemWarehouseCustomRepo.class.getSimpleName();
    }

    @Override
    public StringBuilder getInsertSql() {
        StringBuilder sql = new StringBuilder();
        String textSymbol = "(" + StringUtils.generateSymbolByQuantity(25, "?") + ")";
        sql.append("INSERT INTO {db_schema}.item_warehouse( \n");
        sql.append("company_id, create_by, create_date, modified_date, status, update_by, version, \n");
        sql.append("id, warehouse_id, warehouse_code, location_id, location_code, location_type, site_id, site_code, item_id, item_code, unit, available, on_hand, \n");
        sql.append("allocated, allocated_so, allocated_gi, quantity_po, quantity_pp) \n");
        sql.append("VALUES ").append(textSymbol).append(" \n");

        return new StringBuilder(sql.toString().replace("{db_schema}", getDBSchema()));
    }

    @Override
    public StringBuilder getUpdateSql() {
        String sql = """
                UPDATE {db_schema}.item_warehouse SET \s
                update_by = ?, modified_date = ?, version = ?, status = ?, \s
                warehouse_id = ?, warehouse_code = ?, location_id = ?, location_code = ?, location_type = ?, site_id = ?, site_code = ?, item_id = ?, item_code = ?, unit = ?, \s
                available = ?, on_hand = ?, allocated = ?, allocated_so = ?, allocated_gi = ?, \s
                quantity_po = ?, quantity_pp = ? \s
                WHERE company_id = ? AND id = ? \s
                """;

        return new StringBuilder(sql.replace("{db_schema}", getDBSchema()));
    }

    @Override
    public StringBuilder getDeleteSql() {
        String sql = "DELETE FROM {db_schema}.item_warehouse WHERE company_id = ? AND id = ?";
        return new StringBuilder(sql.replace("{db_schema}", getDBSchema()));
    }

    @Override
    public StringBuilder getDeleteOtherSql() {
        return null;
    }

    public void processSaveAll(Connection connection, RequestContext context, List<ItemWarehouseDTO> records) {
        XDPBaseBatchSaver.processSaveAll(
                connection,
                context,
                records,
                getName(),
                this,
                this::insertPrePared,
                this::updatePrePared,
                ItemWarehouseDTO::isNew, // Kiem tra dieu kien tao moi
                record -> record.setId(Optional.ofNullable(record.getId()).orElse(snowflakeId.nextId())) // Bo sung them cua Insert neu chua co ID tu tao ID
        );
    }

    private void insertPrePared(PreparedStatement preparedStatement, RequestContext context, ItemWarehouseDTO dto) throws SQLException {
        Timestamp createdAt = new Timestamp(System.currentTimeMillis());
        Timestamp updatedAt = new Timestamp(createdAt.getTime() + 1);

        preparedStatement.setObject(1, context.getCompanyId());
        preparedStatement.setObject(2, Optional.ofNullable(dto.getCreateBy()).orElse(context.getRequester()));
        preparedStatement.setObject(3, createdAt, Types.TIMESTAMP);
        preparedStatement.setObject(4, updatedAt, Types.TIMESTAMP);
        preparedStatement.setObject(5, Optional.ofNullable(dto.getStatus()).orElse(ApplicationConstants.STATE_ACTIVE));
        preparedStatement.setObject(6, Optional.ofNullable(dto.getUpdateBy()).orElse(context.getRequester()));
        preparedStatement.setObject(7, 0);
        preparedStatement.setObject(8, dto.getId());
        preparedStatement.setObject(9, dto.getWarehouseCode());
        preparedStatement.setObject(10, dto.getWarehouseCode());
        preparedStatement.setObject(11, dto.getLocationCode());
        preparedStatement.setObject(12, dto.getLocationCode());
        preparedStatement.setObject(13, dto.getLocationType());
        preparedStatement.setObject(14, dto.getSiteCode());
        preparedStatement.setObject(15, dto.getSiteCode());
        preparedStatement.setObject(16, dto.getItemCode());
        preparedStatement.setObject(17, dto.getItemCode());
        preparedStatement.setObject(18, dto.getUnit());
        preparedStatement.setObject(19, dto.getAvailable());
        preparedStatement.setObject(20, dto.getOnHand());
        preparedStatement.setObject(21, dto.getAllocated());
        preparedStatement.setObject(22, dto.getAllocatedSo());
        preparedStatement.setObject(23, dto.getAllocatedGi());
        preparedStatement.setObject(24, dto.getQuantityPo());
        preparedStatement.setObject(25, dto.getQuantityPp());
    }

    private void updatePrePared(PreparedStatement preparedStatement, RequestContext context, ItemWarehouseDTO dto) throws SQLException {
        Timestamp now = new Timestamp(System.currentTimeMillis());

        preparedStatement.setObject(1, context.getRequester());
        preparedStatement.setObject(2, now, Types.TIMESTAMP);
        preparedStatement.setObject(3, Optional.ofNullable(dto.getVersion()).orElse(0L) + 1);
        preparedStatement.setObject(4, dto.getStatus());
        preparedStatement.setObject(5, dto.getWarehouseCode());
        preparedStatement.setObject(6, dto.getWarehouseCode());
        preparedStatement.setObject(7, dto.getLocationCode());
        preparedStatement.setObject(8, dto.getLocationCode());
        preparedStatement.setObject(9, dto.getLocationType());
        preparedStatement.setObject(10, dto.getSiteCode());
        preparedStatement.setObject(11, dto.getSiteCode());
        preparedStatement.setObject(12, dto.getItemCode());
        preparedStatement.setObject(13, dto.getItemCode());
        preparedStatement.setObject(14, dto.getUnit());
        preparedStatement.setObject(15, dto.getAvailable());
        preparedStatement.setObject(16, dto.getOnHand());
        preparedStatement.setObject(17, dto.getAllocated());
        preparedStatement.setObject(18, dto.getAllocatedSo());
        preparedStatement.setObject(19, dto.getAllocatedGi());
        preparedStatement.setObject(20, dto.getQuantityPo());
        preparedStatement.setObject(21, dto.getQuantityPp());
        preparedStatement.setObject(22, context.getCompanyId());
        preparedStatement.setObject(23, dto.getId());
    }

}
