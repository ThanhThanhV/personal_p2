package com.xdp.inv.repository.custom;

import com.xdp.inv.utils.ApplicationConstants;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.utils.MessageContext;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.ObjectUtils;
import org.springframework.beans.factory.annotation.Value;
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
public class InvTransactionCustomRepo {

    @Value("${DB_SCHEMA:scm_inv_service}")
    String dbSchema;

    public StringBuilder getUpdateSqlByLot() {
        String sql = """
                UPDATE {db_schema}.inv_transaction SET \s
                update_by = ?, modified_date = ?, version = ?, status = ?, lot_id = ? \s
                WHERE company_id = ? AND id = ? \s
                """;

        return new StringBuilder(sql.replace("{db_schema}", dbSchema));
    }

    public void processUpdateByLot(Connection connection, RequestContext context, List<InvTransactionDTO> records) {
        if (ObjectUtils.isEmpty(records)) {
            throw new BusinessException(ApplicationConstants.ValidationCode.not_found_data_save);
        }

        // Connection connection = null;
        try {
            // connection = DataSourceUtils.getConnection(dataSource);
            try (PreparedStatement psUpdate = connection.prepareStatement(getUpdateSqlByLot().toString())) {
                int count = 0;
                int batchSize = 3500;

                for (InvTransactionDTO dto : records) {
                    updateLotPrePared(psUpdate, context, dto);
                    psUpdate.addBatch();
                    count++;

                    if (count % batchSize == 0) {
                        psUpdate.executeBatch();
                    }
                }

                psUpdate.executeBatch();
                log.info("---> InvTransactionCustomRepo.updateLotByIds() ---> Count: {}", count);
            }

        } catch (SQLException e) {
            String message = Optional.ofNullable(e.getNextException())
                    .map(SQLException::getMessage)
                    .orElse(e.getMessage());
            String messageDetail = MessageContext.getMessage("common.data.error.when_save", new Object[]{message});
            log.error("---> InvTransactionCustomRepo.updateLotByIds() ---> Error: {}", messageDetail);
            throw new BusinessException("1997", messageDetail, e.getMessage());
        } finally {
            // DataSourceUtils.releaseConnection(connection, dataSource);
        }
    }

    private void updateLotPrePared(PreparedStatement preparedStatement, RequestContext context, InvTransactionDTO dto) throws SQLException {
        preparedStatement.setObject(1, context.getRequester());
        preparedStatement.setObject(2, new Date(), Types.TIMESTAMP);
        preparedStatement.setObject(3, Optional.ofNullable(dto.getVersion()).orElse(0L) + 1);
        preparedStatement.setObject(4, dto.getStatus());
        preparedStatement.setObject(5, dto.getLotId());
        preparedStatement.setObject(6, context.getCompanyId());
        preparedStatement.setObject(7, dto.getId());
    }

}
