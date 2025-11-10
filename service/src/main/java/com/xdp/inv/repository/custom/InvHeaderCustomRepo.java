package com.xdp.inv.repository.custom;

import com.xdp.inv.model.InvHeader;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.utils.MessageContext;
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
import java.util.Optional;

@Service
@RequiredArgsConstructor
@Slf4j
@FieldDefaults(level = AccessLevel.PRIVATE)
public class InvHeaderCustomRepo {

    @Value("${DB_SCHEMA:scm_inv_service}")
    String dbSchema;

    final DataSource dataSource;

    private StringBuilder sqlUpdateAmount() {
        String sql = """
                UPDATE {db_schema}.inv_header SET\s
                update_by = ?, modified_date = ?, version = ?, total_amount = ? \s
                WHERE company_id = ? AND id = ?\s
                """;
        return new StringBuilder(sql.replace("{db_schema}", dbSchema));
    }

    public void updateAmount(Connection connection, RequestContext context, InvHeader invHeader) {
        if (ObjectUtils.isEmpty(invHeader)) {
            return;
        }

        try {
            try (
                    PreparedStatement psUpdate = connection.prepareStatement(sqlUpdateAmount().toString());
            ) {
                updatePrePared(psUpdate, context, invHeader);
                psUpdate.executeBatch();
            }
        } catch (SQLException e) {
            String message = Optional.ofNullable(e.getNextException())
                    .map(SQLException::getMessage)
                    .orElse(e.getMessage());
            String messageDetail = MessageContext.getMessage("common.data.error.when_save", new Object[]{message});
            log.error("---> InvHeaderCustomRepo.updateAmount() ---> Error: {}", messageDetail);
            throw new BusinessException("1997", messageDetail, e.getMessage());
        } finally {
            DataSourceUtils.releaseConnection(connection, dataSource);
        }
    }

    private void updatePrePared(PreparedStatement preparedStatement, RequestContext context, InvHeader entity) throws SQLException {
        preparedStatement.setObject(1, context.getRequester());
        preparedStatement.setObject(2, new Date(), Types.TIMESTAMP);
        preparedStatement.setObject(3, entity.getVersion() + 1);
        preparedStatement.setObject(4, entity.getTotalAmount());
        preparedStatement.setObject(5, entity.getCompanyId());
        preparedStatement.setObject(6, entity.getId());
    }

}
