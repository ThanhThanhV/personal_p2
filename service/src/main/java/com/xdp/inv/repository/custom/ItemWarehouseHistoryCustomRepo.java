package com.xdp.inv.repository.custom;

import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.dto.ItemWarehouseHistoryDTO;
import com.xdp.scm_inv.sdk.utils.StringUtils;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Types;
import java.util.Date;
import java.util.List;
import java.util.Optional;

@Service
@RequiredArgsConstructor
@Slf4j
@FieldDefaults(level = AccessLevel.PRIVATE)
public class ItemWarehouseHistoryCustomRepo extends AbstractSqlProvider {

    public String getName() {
        return ItemWarehouseHistoryCustomRepo.class.getSimpleName();
    }

    @Override
    public StringBuilder getInsertSql() {
        StringBuilder sql = new StringBuilder();
        String textSymbol = "(" + StringUtils.generateSymbolByQuantity(19, "?") + ")";
        sql.append("INSERT INTO {db_schema}.item_warehouse_history( \n");
        sql.append("company_id, create_by, create_date, modified_date, status, update_by, version, \n");
        sql.append("id, warehouse_id, site_id, item_id, inv_header_id, inv_transaction_id, lot_transaction_id, \n");
        sql.append("unit, available, on_hand, allocated, old_data) \n");
        sql.append("VALUES ").append(textSymbol).append(" \n");

        return new StringBuilder(sql.toString().replace("{db_schema}", getDBSchema()));
    }

    @Override
    public StringBuilder getUpdateSql() {
        String sql = """
                UPDATE {db_schema}.item_warehouse_history SET \s
                update_by = ?, modified_date = ?, version = ?, status = ?, \s
                warehouse_id = ?, site_id = ?, item_id = ?, \s
                inv_header_id = ?, inv_transaction_id = ?, lot_transaction_id = ?, \s
                unit = ?, available = ?, on_hand = ?, allocated = ?, old_data = ? \s
                WHERE company_id = ? AND id = ? \s
                """;

        return new StringBuilder(sql.replace("{db_schema}", getDBSchema()));
    }

    @Override
    public StringBuilder getDeleteSql() {
        String sql = "DELETE FROM {db_schema}.item_warehouse_history WHERE company_id = ? AND id = ?";
        return new StringBuilder(sql.replace("{db_schema}", getDBSchema()));
    }

    @Override
    public StringBuilder getDeleteOtherSql() {
        return null;
    }

    public void processSaveAll(Connection connection, RequestContext context, List<ItemWarehouseHistoryDTO> records) {
        XDPBaseBatchSaver.processSaveAll(
                connection,
                context,
                records,
                getName(),
                this,
                this::insertPrePared,
                this::updatePrePared,
                ItemWarehouseHistoryDTO::isNew, // Kiem tra dieu kien tao moi
                record -> record.setId(Optional.ofNullable(record.getId()).orElse(snowflakeId.nextId()))  // Bo sung them cua Insert neu chua co ID tu tao ID
        );
    }

    private void insertPrePared(PreparedStatement preparedStatement, RequestContext context, ItemWarehouseHistoryDTO dto) throws SQLException {
        preparedStatement.setObject(1, context.getCompanyId());
        preparedStatement.setObject(2, context.getRequester());
        preparedStatement.setObject(3, new Date(), Types.TIMESTAMP);
        preparedStatement.setObject(4, new Date(), Types.TIMESTAMP);
        preparedStatement.setObject(5, Optional.ofNullable(dto.getStatus()).orElse(ApplicationConstants.STATE_ACTIVE));
        preparedStatement.setObject(6, context.getRequester());
        preparedStatement.setObject(7, 0);
        preparedStatement.setObject(8, dto.getId());
        preparedStatement.setObject(9, dto.getWarehouseId());
        preparedStatement.setObject(10, dto.getSiteId());
        preparedStatement.setObject(11, dto.getItemId());
        preparedStatement.setObject(12, dto.getInvHeaderId());
        preparedStatement.setObject(13, dto.getInvTransactionId());
        preparedStatement.setObject(14, dto.getLotTransactionId());
        preparedStatement.setObject(15, dto.getUnit());
        preparedStatement.setObject(16, dto.getAvailable());
        preparedStatement.setObject(17, dto.getOnHand());
        preparedStatement.setObject(18, dto.getAllocated());
        preparedStatement.setObject(19, dto.getOldData());
    }

    private void updatePrePared(PreparedStatement preparedStatement, RequestContext context, ItemWarehouseHistoryDTO dto) throws SQLException {
        preparedStatement.setObject(1, context.getRequester());
        preparedStatement.setObject(2, new Date(), Types.TIMESTAMP);
        preparedStatement.setObject(3, Optional.ofNullable(dto.getVersion()).orElse(0L) + 1);
        preparedStatement.setObject(4, dto.getStatus());
        preparedStatement.setObject(5, dto.getWarehouseId());
        preparedStatement.setObject(6, dto.getSiteId());
        preparedStatement.setObject(7, dto.getItemId());
        preparedStatement.setObject(8, dto.getInvHeaderId());
        preparedStatement.setObject(9, dto.getInvTransactionId());
        preparedStatement.setObject(10, dto.getLotTransactionId());
        preparedStatement.setObject(11, dto.getUnit());
        preparedStatement.setObject(12, dto.getAvailable());
        preparedStatement.setObject(13, dto.getOnHand());
        preparedStatement.setObject(14, dto.getAllocated());
        preparedStatement.setObject(15, dto.getOldData());
        preparedStatement.setObject(16, context.getCompanyId());
        preparedStatement.setObject(17, dto.getId());
    }

}
