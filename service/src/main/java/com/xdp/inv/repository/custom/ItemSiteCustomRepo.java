package com.xdp.inv.repository.custom;

import com.xdp.inv.dto.RequestContext;
import com.xdp.inv.model.ItemSite;
import com.xdp.inv.utils.ApplicationConstants;
import com.xdp.lib.models.BaseEntity;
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

    public void processSaveAll(Connection connection, RequestContext context, List<ItemSite> records) {
        XDPBaseBatchSaver.processSaveAll(
                connection,
                context,
                records,
                ItemSiteCustomRepo.class.getSimpleName(),
                this,
                this::insertPrePared,
                this::updatePrePared,
                BaseEntity::isNew, // Kiem tra dieu kien tao moi
                entity -> entity.setId(snowflakeId.nextId()) // Bo sung them cua Insert neu chua co ID tu tao ID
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

    private void insertPrePared(PreparedStatement preparedStatement, RequestContext context, ItemSite entity) throws SQLException {
        preparedStatement.setObject(1, context.getCompanyId());
        preparedStatement.setObject(2, context.getRequester());
        preparedStatement.setObject(3, new Date(), Types.TIMESTAMP);
        preparedStatement.setObject(4, new Date(), Types.TIMESTAMP);
        preparedStatement.setObject(5, Optional.ofNullable(entity.getStatus()).orElse(ApplicationConstants.STATE_ACTIVE));
        preparedStatement.setObject(6, context.getRequester());
        preparedStatement.setObject(7, 0);
        preparedStatement.setObject(8, entity.getId());
        preparedStatement.setObject(9, entity.getType());
        preparedStatement.setObject(10, entity.getSiteId());
        preparedStatement.setObject(11, entity.getItemId());
        preparedStatement.setObject(12, entity.getUnit());
        preparedStatement.setObject(13, entity.getAvailable());
        preparedStatement.setObject(14, entity.getLastCost());
        preparedStatement.setObject(15, entity.getAverageCost());
        preparedStatement.setObject(16, entity.getStandardCost());
    }

    private void updatePrePared(PreparedStatement preparedStatement, RequestContext context, ItemSite entity) throws SQLException {
        preparedStatement.setObject(1, context.getRequester());
        preparedStatement.setObject(2, new Date(), Types.TIMESTAMP);
        preparedStatement.setObject(3, Optional.ofNullable(entity.getVersion()).orElse(0L) + 1);
        preparedStatement.setObject(4, entity.getStatus());
        preparedStatement.setObject(5, entity.getType());
        preparedStatement.setObject(7, entity.getSiteId());
        preparedStatement.setObject(8, entity.getItemId());
        preparedStatement.setObject(9, entity.getUnit());
        preparedStatement.setObject(10, entity.getAvailable());
        preparedStatement.setObject(11, entity.getLastCost());
        preparedStatement.setObject(12, entity.getAverageCost());
        preparedStatement.setObject(13, entity.getStandardCost());
        preparedStatement.setObject(14, context.getCompanyId());
        preparedStatement.setObject(15, entity.getId());
    }

    private void deletePrepared(PreparedStatement ps, RequestContext context, Long id) throws SQLException {
        ps.setLong(1, context.getCompanyId());
        ps.setLong(2, id);
    }

}
