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
        sql.append("id, item_site_id, type, site_id, item_id, inv_header_id, transaction_ids, \n");
        sql.append("unit, quantity, available, last_cost, average_cost, standard_cost, week, action, command, old_data) \n");
        sql.append("VALUES ").append(textSymbol).append(" \n");

        return new StringBuilder(sql.toString().replace("{db_schema}", getDBSchema()));
    }

    @Override
    public StringBuilder getUpdateSql() {
        String sql = """
                UPDATE {db_schema}.item_site_history SET \s
                update_by = ?, modified_date = ?, version = ?, status = ?, \s
                item_site_id = ?, type = ?, site_id = ?, item_id = ?, inv_header_id = ?, transaction_ids = ?, \s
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

        JdbcParameterBinder.bind(preparedStatement,
                context.getCompanyId(),
                Optional.ofNullable(dto.getCreateBy()).orElse(context.getRequester()),
                JdbcParameterBinder.typed(createdAt, Types.TIMESTAMP),
                JdbcParameterBinder.typed(updatedAt, Types.TIMESTAMP),
                Optional.ofNullable(dto.getStatus()).orElse(ApplicationConstants.STATE_ACTIVE),
                Optional.ofNullable(dto.getUpdateBy()).orElse(context.getRequester()),
                0,
                dto.getId(),
                dto.getItemSiteId(),
                DbSanitizer.clean(dto.getType()),
                dto.getSiteId(),
                dto.getItemId(),
                dto.getInvHeaderId(),
                toJson(dto.getTransactionIds()),
                DbSanitizer.clean(dto.getUnit()),
                dto.getQuantity(),
                dto.getAvailable(),
                dto.getLastCost(),
                dto.getAverageCost(),
                dto.getStandardCost(),
                Optional.ofNullable(dto.getWeek()).orElse(DateUtils.getWeekCurrent()),
                DbSanitizer.clean(dto.getAction()),
                DbSanitizer.clean(dto.getCommand()),
                toJson(dto.getOldData()));
    }

    private void updatePrePared(PreparedStatement preparedStatement, RequestContext context, ItemSiteHistoryDTO dto) throws SQLException {
        Timestamp now = new Timestamp(System.currentTimeMillis());

        JdbcParameterBinder.bind(preparedStatement,
                context.getRequester(),
                JdbcParameterBinder.typed(now, Types.TIMESTAMP),
                Optional.ofNullable(dto.getVersion()).orElse(0L) + 1,
                dto.getStatus(),
                dto.getItemSiteId(),
                DbSanitizer.clean(dto.getType()),
                dto.getSiteId(),
                dto.getItemId(),
                dto.getInvHeaderId(),
                toJson(dto.getTransactionIds()),
                DbSanitizer.clean(dto.getUnit()),
                dto.getQuantity(),
                dto.getAvailable(),
                dto.getLastCost(),
                dto.getAverageCost(),
                dto.getStandardCost(),
                DbSanitizer.clean(dto.getAction()),
                DbSanitizer.clean(dto.getCommand()),
                toJson(dto.getOldData()),
                context.getCompanyId(),
                dto.getId());
    }

}
