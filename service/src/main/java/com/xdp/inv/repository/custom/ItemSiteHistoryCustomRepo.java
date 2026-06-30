package com.xdp.inv.repository.custom;

import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.dto.ItemSiteHistoryDTO;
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
import java.time.Instant;
import java.util.List;
import java.util.Optional;

@Service
@RequiredArgsConstructor
@Slf4j
@FieldDefaults(level = AccessLevel.PRIVATE)
public class ItemSiteHistoryCustomRepo extends AbstractSqlProvider {

    public String getName() {
        return ItemSiteHistoryCustomRepo.class.getSimpleName();
    }

    @Override
    public StringBuilder getInsertSql() {
        StringBuilder sql = new StringBuilder();
        String textSymbol = "(" + StringUtils.generateSymbolByQuantity(24, "?") + ")";
        sql.append("INSERT INTO {db_schema}.item_site_history( \n");
        sql.append("company_id, create_by, create_date, modified_date, status, update_by, version, \n");
        sql.append("id, item_site_id, type, site_code, item_code, inv_header_id, transaction_ids, \n");
        sql.append("unit, quantity, available, last_cost, average_cost, standard_cost, week, action, command, old_data) \n");
        sql.append("VALUES ").append(textSymbol).append(" \n");

        return new StringBuilder(sql.toString().replace("{db_schema}", getDBSchema()));
    }

    @Override
    public StringBuilder getUpdateSql() {
        String sql = """
                UPDATE {db_schema}.item_site_history SET \s
                update_by = ?, modified_date = ?, version = ?, status = ?, \s
                item_site_id = ?, type = ?, site_code = ?, item_code = ?, inv_header_id = ?, transaction_ids = ?, \s
                unit = ?, quantity = ?, available = ?, last_cost = ?, average_cost = ?, standard_cost = ?, action = ?, command = ?, old_data = ?
                WHERE company_id = ? AND id = ? \s
                """;

        return new StringBuilder(sql.replace("{db_schema}", getDBSchema()));
    }

    @Override
    public StringBuilder getDeleteSql() {
        String sql = "DELETE FROM {db_schema}.item_site_history WHERE company_id = ? AND id = ?";
        return new StringBuilder(sql.replace("{db_schema}", getDBSchema()));
    }

    @Override
    public StringBuilder getDeleteOtherSql() {
        return null;
    }

    public void processSaveAll(Connection connection, RequestContext context, List<ItemSiteHistoryDTO> records) {
        XDPBaseBatchSaver.processSaveAll(
                connection,
                context,
                records,
                getName(),
                this,
                this::insertPrePared,
                this::updatePrePared,
                ItemSiteHistoryDTO::isNew, // Kiem tra dieu kien tao moi
                record -> record.setId(Optional.ofNullable(record.getId()).orElse(snowflakeId.nextId()))  // Bo sung them cua Insert neu chua co ID tu tao ID
        );
    }

    private void insertPrePared(PreparedStatement preparedStatement, RequestContext context, ItemSiteHistoryDTO dto) throws SQLException {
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
        preparedStatement.setObject(9, dto.getItemSiteId());
        preparedStatement.setObject(10, DbSanitizer.clean(dto.getType()));
        preparedStatement.setObject(11, DbSanitizer.clean(dto.getSiteCode()));
        preparedStatement.setObject(12, DbSanitizer.clean(dto.getItemCode()));
        preparedStatement.setObject(13, dto.getInvHeaderId());
        preparedStatement.setObject(14, toJson(dto.getTransactionIds()));
        preparedStatement.setObject(15, DbSanitizer.clean(dto.getUnit()));
        preparedStatement.setObject(16, dto.getQuantity());
        preparedStatement.setObject(17, dto.getAvailable());
        preparedStatement.setObject(18, dto.getLastCost());
        preparedStatement.setObject(19, dto.getAverageCost());
        preparedStatement.setObject(20, dto.getStandardCost());
        preparedStatement.setObject(21, Optional.ofNullable(dto.getWeek()).orElse(DateUtils.getWeekCurrent()));
        preparedStatement.setObject(22, DbSanitizer.clean(dto.getAction()));
        preparedStatement.setObject(23, DbSanitizer.clean(dto.getCommand()));
        preparedStatement.setObject(24, toJson(dto.getOldData()));
    }

    private void updatePrePared(PreparedStatement preparedStatement, RequestContext context, ItemSiteHistoryDTO dto) throws SQLException {
        Timestamp now = new Timestamp(System.currentTimeMillis());

        preparedStatement.setObject(1, context.getRequester());
        preparedStatement.setObject(2, now, Types.TIMESTAMP);
        preparedStatement.setObject(3, Optional.ofNullable(dto.getVersion()).orElse(0L) + 1);
        preparedStatement.setObject(4, dto.getStatus());
        preparedStatement.setObject(5, dto.getItemSiteId());
        preparedStatement.setObject(6, DbSanitizer.clean(dto.getType()));
        preparedStatement.setObject(7, DbSanitizer.clean(dto.getSiteCode()));
        preparedStatement.setObject(8, DbSanitizer.clean(dto.getItemCode()));
        preparedStatement.setObject(9, dto.getInvHeaderId());
        preparedStatement.setObject(10, toJson(dto.getTransactionIds()));
        preparedStatement.setObject(11, DbSanitizer.clean(dto.getUnit()));
        preparedStatement.setObject(12, dto.getQuantity());
        preparedStatement.setObject(13, dto.getAvailable());
        preparedStatement.setObject(14, dto.getLastCost());
        preparedStatement.setObject(15, dto.getAverageCost());
        preparedStatement.setObject(16, dto.getStandardCost());
        preparedStatement.setObject(17, DbSanitizer.clean(dto.getAction()));
        preparedStatement.setObject(18, DbSanitizer.clean(dto.getCommand()));
        preparedStatement.setObject(19, toJson(dto.getOldData()));
        preparedStatement.setObject(20, context.getCompanyId());
        preparedStatement.setObject(21, dto.getId());
    }

}
