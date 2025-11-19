package com.xdp.inv.repository.custom;

import com.xdp.inv.dto.request.UpdateItemCostRequest;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.dto.ItemSiteDTO;
import com.xdp.inv.utils.ApplicationConstants;
import com.xdp.lib.utils.SnowflakeId;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.datasource.DataSourceUtils;
import org.springframework.stereotype.Service;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Types;
import java.util.Date;
import java.util.List;
import java.util.Optional;
import java.util.Set;

@Service
@RequiredArgsConstructor
@Slf4j
@FieldDefaults(level = AccessLevel.PRIVATE)
public class ItemSiteCustomRepo implements XDPBaseSqlProvider {

    @Value("${DB_SCHEMA:scm_inv_service}")
    String dbSchema;

    final SnowflakeId snowflakeId = SnowflakeId.getInstance();

    final DataSource dataSource;

    @Override
    public StringBuilder getInsertSql() {
        StringBuilder sql = new StringBuilder();
        String textSymbol = "(" + com.xdp.inv.utils.StringUtils.generateSymbolByQuantity(16, "?") + ")";
        sql.append("INSERT INTO {db_schema}.item_site( \n");
        sql.append("company_id, create_by, create_date, modified_date, status, update_by, version, \n");
        sql.append("id, type, site_id, item_id, unit, available, last_cost, average_cost, standard_cost) \n");
        sql.append("VALUES ").append(textSymbol).append(" \n");

        return new StringBuilder(sql.toString().replace("{db_schema}", dbSchema));
    }

    @Override
    public StringBuilder getUpdateSql() {
        String sql = """
                UPDATE {db_schema}.item_site SET \s
                update_by = ?, modified_date = ?, version = ?, status = ?, \s
                type = ?, site_id = ?, item_id = ?, unit = ?, available = ?, \s
                last_cost = ?, average_cost = ?, standard_cost = ?
                WHERE company_id = ? AND id = ? \s
                """;

        return new StringBuilder(sql.replace("{db_schema}", dbSchema));
    }

    @Override
    public StringBuilder getDeleteSql() {
        String sql = "DELETE FROM {db_schema}.item_site WHERE company_id = ? AND id = ?";
        return new StringBuilder(sql.replace("{db_schema}", dbSchema));
    }

    @Override
    public StringBuilder getDeleteOtherSql() {
        return null;
    }

    public void processSaveAll(Connection connection, RequestContext context, List<ItemSiteDTO> records) {
        XDPBaseBatchSaver.processSaveAll(
                connection,
                context,
                records,
                ItemSiteCustomRepo.class.getSimpleName(),
                this,
                this::insertPrePared,
                this::updatePrePared,
                ItemSiteDTO::isNew, // Kiem tra dieu kien tao moi
                record -> record.setId(Optional.ofNullable(record.getId()).orElse(snowflakeId.nextId())) // Bo sung them cua Insert neu chua co ID tu tao ID
        );
    }


    public void deleteByIds(RequestContext context, Set<Long> ids) {
        Connection connection = null;
        try {
            connection = DataSourceUtils.getConnection(dataSource);

            XDPBaseBatchSaver.processDeleteAll(
                    connection,
                    context,
                    ids,
                    ItemSiteCustomRepo.class.getSimpleName(),
                    this,
                    this::deletePrepared
            );
        } finally {
            DataSourceUtils.releaseConnection(connection, dataSource);
        }
    }

    private void insertPrePared(PreparedStatement preparedStatement, RequestContext context, ItemSiteDTO dto) throws SQLException {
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
        preparedStatement.setObject(12, dto.getUnit());
        preparedStatement.setObject(13, dto.getAvailable());
        preparedStatement.setObject(14, dto.getLastCost());
        preparedStatement.setObject(15, dto.getAverageCost());
        preparedStatement.setObject(16, dto.getStandardCost());
    }

    private void updatePrePared(PreparedStatement preparedStatement, RequestContext context, ItemSiteDTO dto) throws SQLException {
        preparedStatement.setObject(1, context.getRequester());
        preparedStatement.setObject(2, new Date(), Types.TIMESTAMP);
        preparedStatement.setObject(3, Optional.ofNullable(dto.getVersion()).orElse(0L) + 1);
        preparedStatement.setObject(4, dto.getStatus());
        preparedStatement.setObject(5, dto.getType());
        preparedStatement.setObject(6, dto.getSiteId());
        preparedStatement.setObject(7, dto.getItemId());
        preparedStatement.setObject(8, dto.getUnit());
        preparedStatement.setObject(9, dto.getAvailable());
        preparedStatement.setObject(10, dto.getLastCost());
        preparedStatement.setObject(11, dto.getAverageCost());
        preparedStatement.setObject(12, dto.getStandardCost());
        preparedStatement.setObject(13, context.getCompanyId());
        preparedStatement.setObject(14, dto.getId());
    }

    private void deletePrepared(PreparedStatement ps, RequestContext context, Long id) throws SQLException {
        ps.setLong(1, context.getCompanyId());
        ps.setLong(2, id);
    }

    /**
     * Batch update standard cost and last cost for ItemSite
     */
    public void batchUpdateCost(Connection connection, RequestContext context, List<UpdateItemCostRequest> requests) throws SQLException {
        String sql = """
                UPDATE {db_schema}.item_site SET 
                standard_cost = ?, 
                last_cost = ?, 
                update_by = ?, 
                modified_date = ?,
                version = version + 1
                WHERE company_id = ? AND item_id = ?
                """;
        String finalSql = sql.replace("{db_schema}", dbSchema);
        try (PreparedStatement ps = connection.prepareStatement(finalSql)) {
            Date now = new Date();
            for (UpdateItemCostRequest request : requests) {
                ps.setObject(1, request.getStandardCost());
                ps.setObject(2, request.getLastCost());
                ps.setObject(3, context.getRequester());
                ps.setObject(4, now, Types.TIMESTAMP);
                ps.setObject(5, context.getCompanyId());
                ps.setObject(6, request.getItemId());
                ps.addBatch();
            }
            int[] results = ps.executeBatch();
            log.info("Batch updated {} ItemSite cost records", results.length);
            
        } catch (SQLException e) {
            log.error("Failed to batch update ItemSite cost", e);
            throw e;
        }
    }

}
