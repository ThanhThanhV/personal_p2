package com.xdp.inv.repository.custom;

import com.xdp.inv.dto.request.ItemCostRequest;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.dto.ItemSiteDTO;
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
public class ItemSiteCustomRepo extends AbstractSqlProvider {

    public String getName() {
        return ItemSiteCustomRepo.class.getSimpleName();
    }

    @Override
    public StringBuilder getInsertSql() {
        StringBuilder sql = new StringBuilder();
        String textSymbol = "(" + StringUtils.generateSymbolByQuantity(19, "?") + ")";
        sql.append("INSERT INTO {db_schema}.item_site( \n");
        sql.append("company_id, create_by, create_date, modified_date, status, update_by, version, \n");
        sql.append("id, type, site_id, site_code, item_id, item_code, unit, available, last_cost, average_cost, standard_cost, description) \n");
        sql.append("VALUES ").append(textSymbol).append(" \n");

        return new StringBuilder(sql.toString().replace("{db_schema}", getDBSchema()));
    }

    @Override
    public StringBuilder getUpdateSql() {
        String sql = """
                UPDATE {db_schema}.item_site SET \s
                update_by = ?, modified_date = ?, version = ?, status = ?, \s
                type = ?, site_id = ?, site_code = ?, item_id = ?, item_code = ?, unit = ?, available = ?, \s
                last_cost = ?, average_cost = ?, standard_cost = ?, description = ?
                WHERE company_id = ? AND id = ? \s
                """;

        return new StringBuilder(sql.replace("{db_schema}", getDBSchema()));
    }

    @Override
    public StringBuilder getDeleteSql() {
        String sql = "DELETE FROM {db_schema}.item_site WHERE company_id = ? AND id = ?";
        return new StringBuilder(sql.replace("{db_schema}", getDBSchema()));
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
                getName(),
                this,
                this::insertPrePared,
                this::updatePrePared,
                ItemSiteDTO::isNew, // Kiem tra dieu kien tao moi
                record -> record.setId(Optional.ofNullable(record.getId()).orElse(snowflakeId.nextId())) // Bo sung them cua Insert neu chua co ID tu tao ID
        );
    }

    private void insertPrePared(PreparedStatement preparedStatement, RequestContext context, ItemSiteDTO dto) throws SQLException {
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
        preparedStatement.setObject(9, dto.getType());
        preparedStatement.setObject(10, dto.getSiteCode());
        preparedStatement.setObject(11, dto.getSiteCode());
        preparedStatement.setObject(12, dto.getItemCode());
        preparedStatement.setObject(13, dto.getItemCode());
        preparedStatement.setObject(14, dto.getUnit());
        preparedStatement.setObject(15, dto.getAvailable());
        preparedStatement.setObject(16, dto.getLastCost());
        preparedStatement.setObject(17, dto.getAverageCost());
        preparedStatement.setObject(18, dto.getStandardCost());
        preparedStatement.setObject(19, dto.getDescription());
    }

    private void updatePrePared(PreparedStatement preparedStatement, RequestContext context, ItemSiteDTO dto) throws SQLException {
        Timestamp now = new Timestamp(System.currentTimeMillis());

        preparedStatement.setObject(1, context.getRequester());
        preparedStatement.setObject(2, now, Types.TIMESTAMP);
        preparedStatement.setObject(3, Optional.ofNullable(dto.getVersion()).orElse(0L) + 1);
        preparedStatement.setObject(4, dto.getStatus());
        preparedStatement.setObject(5, dto.getType());
        preparedStatement.setObject(6, dto.getSiteCode());
        preparedStatement.setObject(7, dto.getSiteCode());
        preparedStatement.setObject(8, dto.getItemCode());
        preparedStatement.setObject(9, dto.getItemCode());
        preparedStatement.setObject(10, dto.getUnit());
        preparedStatement.setObject(11, dto.getAvailable());
        preparedStatement.setObject(12, dto.getLastCost());
        preparedStatement.setObject(13, dto.getAverageCost());
        preparedStatement.setObject(14, dto.getStandardCost());
        preparedStatement.setObject(15, dto.getDescription());
        preparedStatement.setObject(16, context.getCompanyId());
        preparedStatement.setObject(17, dto.getId());
    }

    /**
     * Batch update standard cost with commit after every batchSize records
     *
     * @param connection Database connection
     * @param context    Request context
     * @param requests   List of cost update requests
     * @param batchSize  Number of records to process before committing (if <= 0, commit all at once)
     */
    public void batchUpdateCostWithCommit(Connection connection, RequestContext context,
                                          List<ItemCostRequest> requests, int batchSize) throws SQLException {
        String sql = """
                UPDATE {db_schema}.item SET
                standard_cost = ?,
                update_by = ?,
                modified_date = ?,
                version = version + 1
                WHERE company_id = ? AND code = ?
                """;
        String finalSql = sql.replace("{db_schema}", getDBSchema());

        try (PreparedStatement ps = connection.prepareStatement(finalSql)) {
            Instant now = Instant.now();
            int count = 0;
            int totalUpdated = 0;

            for (ItemCostRequest request : requests) {
                ps.setObject(1, request.getStandardCost());
                ps.setObject(2, context.getRequester());
                ps.setObject(3, Timestamp.from(now));
                ps.setObject(4, context.getCompanyId());
                ps.setObject(5, request.getItemCode());
                ps.addBatch();
                count++;
                // Execute and commit after every batchSize records
                if (batchSize > 0 && count % batchSize == 0) {
                    int[] results = ps.executeBatch();
                    connection.commit();
                    totalUpdated += results.length;
                    log.info("Committed batch: {} records (total: {})", results.length, totalUpdated);
                }
            }

            // Execute and commit remaining records
            if (batchSize <= 0 || count % batchSize != 0) {
                int[] results = ps.executeBatch();
                connection.commit();
                totalUpdated += results.length;
                log.info("Committed final batch: {} records (total: {})", results.length, totalUpdated);
            }

            log.info("Batch updated total {} ItemSite cost records", totalUpdated);
        } catch (SQLException e) {
            log.error("Failed to batch update ItemSite cost", e);
            throw e;
        }
    }


}
