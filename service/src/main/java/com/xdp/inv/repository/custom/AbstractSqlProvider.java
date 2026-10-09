package com.xdp.inv.repository.custom;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.tenant.TenantManager;
import com.xdp.lib.tenant.TenantNotFoundException;
import com.xdp.lib.utils.SnowflakeId;
import com.xdp.lib.utils.StaticContextAccessor;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ValidationCode;
import lombok.AccessLevel;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.ObjectUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.datasource.DataSourceUtils;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.util.Set;

@Slf4j
@FieldDefaults(level = AccessLevel.PROTECTED)
public abstract class AbstractSqlProvider implements XDPBaseSqlProvider {

    @Value("${DB_SCHEMA:scm_inv_service}")
    private String dbSchema;

    final SnowflakeId snowflakeId = SnowflakeId.getInstance();

    static final ObjectMapper MAPPER = new ObjectMapper();

    private DataSource springDataSource;

    @Autowired
    public void setSpringDataSource(DataSource springDataSource) {
        this.springDataSource = springDataSource;
    }

    public String getDBSchema() {
        return dbSchema;
    }

    public abstract String getName();

    public DataSource getDataSource(RequestContext context) {
        try {
            TenantManager tenantManager = StaticContextAccessor.getBean(TenantManager.class);
            tenantManager.setCurrentTenant(context.getCompanyId().toString());
            // Spring bind connection theo bean DataSource (co the la LazyConnectionDataSourceProxy).
            // Router goc cua TenantManager la resource khac, khong thay dong vua luu chua commit.
            return springDataSource;
        } catch (TenantNotFoundException e) {
            BusinessException failure = new BusinessException(ValidationCode.inv_header_validate_datasource_unavailable);
            failure.initCause(e);
            throw failure;
        }
    }

    protected String withSchema(String sql) {
        return sql.replace("{{schema}}", getDBSchema());
    }

    public void deleteByIds(RequestContext context, Set<Long> ids) {
        Connection connection = null;
        DataSource dataSource = getDataSource(context);
        try {
            connection = DataSourceUtils.getConnection(dataSource);
            XDPBaseBatchSaver.processDeleteAll(
                    connection,
                    context,
                    ids,
                    getName(),
                    this,
                    this::deletePrepared
            );
        } finally {
            DataSourceUtils.releaseConnection(connection, dataSource);
        }
    }

    public void deleteByTransactionIds(Connection connection, RequestContext context, Set<Long> transactionIds) {
        XDPBaseBatchSaver.processDeleteAllOther(
                connection,
                context,
                transactionIds,
                getName(),
                this,
                this::deletePrepared,
                false
        );
    }

    public void deleteByIds(Connection connection, RequestContext context, Set<Long> ids) {
        XDPBaseBatchSaver.processDeleteAll(
                connection,
                context,
                ids,
                getName(),
                this,
                this::deletePrepared
        );
    }

    protected void deletePrepared(PreparedStatement ps, RequestContext context, Long id) throws SQLException {
        JdbcParameterBinder.bind(ps, context.getCompanyId(), id);
    }

    protected String toJson(Object value) throws SQLException {
        if (ObjectUtils.isEmpty(value)) return null;
        try {
            return MAPPER.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw new SQLException("---> Cannot serialize object to JSON", e);
        }
    }

}
