package com.xdp.inv.repository.custom;

import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.dto.ItemSiteHistoryDTO;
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
public class ItemSiteHistoryCustomRepo extends AbstractSqlProvider {

    public String getName() {
        return ItemSiteHistoryCustomRepo.class.getSimpleName();
    }

    @Override
    public StringBuilder getInsertSql() {
        StringBuilder sql = new StringBuilder();
        String textSymbol = "(" + StringUtils.generateSymbolByQuantity(19, "?") + ")";
        sql.append("INSERT INTO {db_schema}.item_site_history( \n");
        sql.append("company_id, create_by, create_date, modified_date, status, update_by, version, \n");
        sql.append("id, type, site_id, item_id, inv_header_id, transaction_ids, \n");
        sql.append("unit, available, last_cost, average_cost, standard_cost, old_data) \n");
        sql.append("VALUES ").append(textSymbol).append(" \n");

        return new StringBuilder(sql.toString().replace("{db_schema}", getDBSchema()));
    }

    @Override
    public StringBuilder getUpdateSql() {
        String sql = """
                UPDATE {db_schema}.item_site_history SET \s
                update_by = ?, modified_date = ?, version = ?, status = ?, \s
                type = ?, site_id = ?, item_id = ?, inv_header_id = ?, transaction_ids = ?, , \s
                unit = ?, available = ?, last_cost = ?, average_cost = ?, standard_cost = ?, old_data = ?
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
        preparedStatement.setObject(1, context.getCompanyId());
        preparedStatement.setObject(2, context.getRequester());
        preparedStatement.setObject(3, new Date(), Types.TIMESTAMP);
        preparedStatement.setObject(4, new Date(), Types.TIMESTAMP);
        preparedStatement.setObject(5, Optional.ofNullable(dto.getStatus()).orElse(ApplicationConstants.STATE_ACTIVE));
        preparedStatement.setObject(6, context.getRequester());
        preparedStatement.setObject(7, 0);
        preparedStatement.setObject(8, dto.getId());
        preparedStatement.setObject(9, dto.getType());
        preparedStatement.setObject(10, dto.getSiteId());
        preparedStatement.setObject(11, dto.getItemId());
        preparedStatement.setObject(12, dto.getInvHeaderId());
        preparedStatement.setObject(13, toJson(dto.getTransactionIds()));
        preparedStatement.setObject(14, dto.getUnit());
        preparedStatement.setObject(15, dto.getAvailable());
        preparedStatement.setObject(16, dto.getLastCost());
        preparedStatement.setObject(17, dto.getAverageCost());
        preparedStatement.setObject(18, dto.getStandardCost());
        preparedStatement.setObject(19, toJson(dto.getOldData()));
    }

    private void updatePrePared(PreparedStatement preparedStatement, RequestContext context, ItemSiteHistoryDTO dto) throws SQLException {
        preparedStatement.setObject(1, context.getRequester());
        preparedStatement.setObject(2, new Date(), Types.TIMESTAMP);
        preparedStatement.setObject(3, Optional.ofNullable(dto.getVersion()).orElse(0L) + 1);
        preparedStatement.setObject(4, dto.getStatus());
        preparedStatement.setObject(5, dto.getType());
        preparedStatement.setObject(6, dto.getSiteId());
        preparedStatement.setObject(7, dto.getItemId());
        preparedStatement.setObject(8, dto.getInvHeaderId());
        preparedStatement.setObject(9, toJson(dto.getTransactionIds()));
        preparedStatement.setObject(10, dto.getUnit());
        preparedStatement.setObject(11, dto.getAvailable());
        preparedStatement.setObject(12, dto.getLastCost());
        preparedStatement.setObject(13, dto.getAverageCost());
        preparedStatement.setObject(14, dto.getStandardCost());
        preparedStatement.setObject(15, toJson(dto.getOldData()));
        preparedStatement.setObject(16, context.getCompanyId());
        preparedStatement.setObject(17, dto.getId());
    }

}
