package com.xdp.inv.repository.custom;

import com.xdp.inv.model.InvAuditDetail;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.tenant.TenantManager;
import com.xdp.lib.utils.MessageContext;
import com.xdp.lib.utils.SnowflakeId;
import com.xdp.lib.utils.StaticContextAccessor;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.ObjectUtils;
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

@Service
@RequiredArgsConstructor
@Slf4j
@FieldDefaults(level = AccessLevel.PRIVATE)
public class InvAuditDetailCustomRepo {

    @Value("${DB_SCHEMA:scm_inv_service}")
    String dbSchema;

    private StringBuilder sqlUpdateData() {
        String sql = """
                UPDATE {db_schema}.inv_audit_detail SET\s
                update_by = ?, modified_date = ?, version = ?, status = ? \s
                WHERE company_id = ? AND id = ?\s
                """;
        return new StringBuilder(sql.replace("{db_schema}", dbSchema));
    }

    public void processSaveAll(RequestContext context, List<InvAuditDetail> entities) {
        if (ObjectUtils.isEmpty(entities)) {
            return;
        }

        Connection connection = null;
        DataSource dataSource = null;
        try {
            TenantManager tenantManager= StaticContextAccessor.getBean(TenantManager.class);
            tenantManager.setCurrentTenant(context.getCompanyId().toString());
            dataSource =tenantManager.getCurrentDataSource();
            connection = DataSourceUtils.getConnection(dataSource);
            try (
                    PreparedStatement psUpdate = connection.prepareStatement(sqlUpdateData().toString());
            ) {
                int count = 0;
                int batchSize = 3500;

                for (InvAuditDetail entity : entities) {
                    // Tao moi ID neu chua co
                    if (!entity.isNew() || ObjectUtils.isNotEmpty(entity.getId())) {
                        updatePrePared(psUpdate, context, entity);

                        psUpdate.addBatch();
                        count++;

                        if (count % batchSize == 0) {
                            psUpdate.executeBatch();
                        }
                    }
                }

                psUpdate.executeBatch();

                log.info("---> InvAuditDetailCustomRepo.processSaveAll() ---> Count: {}", count);
            }
        } catch (SQLException e) {
            String message = Optional.ofNullable(e.getNextException())
                    .map(SQLException::getMessage)
                    .orElse(e.getMessage());
            String messageDetail = MessageContext.getMessage(ApplicationConstants.ValidationCode.data_save_error_when_save.getMsg(), new Object[]{message});
            log.error("---> InvAuditDetailCustomRepo.processSaveAll() ---> Error: {}", messageDetail);
            throw new BusinessException("1997", messageDetail, e.getMessage());
        }catch (Exception ex){
            log.error("---> InvAuditDetailCustomRepo.processSaveAll() ---> Error: {}", ex.getMessage());
        } finally {
            DataSourceUtils.releaseConnection(connection, dataSource);
        }
    }

    private void updatePrePared(PreparedStatement preparedStatement, RequestContext context, InvAuditDetail entity) throws SQLException {
        preparedStatement.setObject(1, context.getRequester());
        preparedStatement.setObject(2, new Date(), Types.TIMESTAMP);
        preparedStatement.setObject(3, entity.getVersion() + 1);
        preparedStatement.setObject(4, entity.getStatus());
        preparedStatement.setObject(5, entity.getCompanyId());
        preparedStatement.setObject(6, entity.getId());
    }

}
