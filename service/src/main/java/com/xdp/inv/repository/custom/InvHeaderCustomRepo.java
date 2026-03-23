package com.xdp.inv.repository.custom;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.xdp.inv.model.InvHeader;
import com.xdp.inv.service.InvHeaderService;
import com.xdp.inv.utils.MapUtils;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.utils.MessageContext;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.StringUtils;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.ObjectUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.util.CollectionUtils;

import java.math.BigDecimal;
import java.sql.*;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Slf4j
@FieldDefaults(level = AccessLevel.PRIVATE)
public class InvHeaderCustomRepo {

    @Value("${DB_SCHEMA:scm_inv_service}")
    String dbSchema;

    @Autowired
    InvHeaderService invHeaderService;

    public StringBuilder sqlInsertData() {
        StringBuilder sql = new StringBuilder();
        String textSymbol = "(" + StringUtils.generateSymbolByQuantity(30, "?") + ")";
        sql.append("INSERT INTO {db_schema}.inv_header( \n");
        sql.append("company_id, create_by, create_date, modified_date, status, update_by, version, \n");
        sql.append("id, code, application, ref_type, ref_code, site_id, to_site_id, trans_code, trans_type, trans_date, \n");
        sql.append("transaction, type, period, currency, exchange_rate, exchange_type, exchange_effect_date, \n");
        sql.append("document_no, document_date, expired_date, total_amount, description, data) \n");
        sql.append("VALUES ").append(textSymbol).append(" \n");

        return new StringBuilder(sql.toString().replace("{db_schema}", dbSchema));
    }

    private StringBuilder sqlUpdateData() {
        String sql = """
                UPDATE {db_schema}.inv_header SET\s
                update_by = ?, modified_date = ?, version = ?, status = ? \s
                period = ?, currency = ?, exchange_rate = ?, exchange_type = ?, exchange_effect_date = ?, \s
                document_date = ?, expired_date = ?, total_amount = ?, description = ?, data = ? \s
                WHERE company_id = ? AND id = ?\s
                """;
        return new StringBuilder(sql.replace("{db_schema}", dbSchema));
    }

    public void processSave(Connection connection, RequestContext context, InvHeaderDTO dto) {
        if (ObjectUtils.isEmpty(dto)) {
            return;
        }
        try (PreparedStatement psInsert = connection.prepareStatement(sqlInsertData().toString());
             PreparedStatement psUpdate = connection.prepareStatement(sqlUpdateData().toString())) {

            boolean isInsert = dto.isNew() || dto.getId() == null;

            if (isInsert) {
                insertPrePared(psInsert, context, dto);

                psInsert.addBatch();
                psInsert.executeBatch();

            } else {
                updatePrePared(psUpdate, context, dto);

                psUpdate.addBatch();
                psUpdate.executeUpdate();
            }

        } catch (SQLException e) {
            String message = Optional.ofNullable(e.getNextException())
                    .map(SQLException::getMessage)
                    .orElse(e.getMessage());
            String messageDetail = MessageContext.getMessage(ApplicationConstants.ValidationCode.data_save_error_when_save.getMsg(), new Object[]{message});
            log.error("---> InvHeaderCustomRepo.processSave() ---> Error: {}", messageDetail);
            throw new BusinessException("1997", messageDetail, e.getMessage());
        }
    }

    public void processSaveAll(Connection connection, RequestContext context, List<InvHeaderDTO> DTOs) {
        if (ObjectUtils.isEmpty(DTOs)) {
            return;
        }
        try (PreparedStatement psInsert = connection.prepareStatement(sqlInsertData().toString());
             PreparedStatement psUpdate = connection.prepareStatement(sqlUpdateData().toString())) {

            for (InvHeaderDTO dto : DTOs) {
                boolean isInsert = dto.isNew() || dto.getId() == null;

                if (isInsert) {
                    insertPrePared(psInsert, context, dto);

                    psInsert.addBatch();
                    psInsert.executeBatch();

                } else {
                    updatePrePared(psUpdate, context, dto);

                    psUpdate.addBatch();
                    psUpdate.executeUpdate();
                }
            }

        } catch (SQLException e) {
            String message = Optional.ofNullable(e.getNextException())
                    .map(SQLException::getMessage)
                    .orElse(e.getMessage());
            String messageDetail = MessageContext.getMessage(ApplicationConstants.ValidationCode.data_save_error_when_save.getMsg(), new Object[]{message});
            log.error("---> InvHeaderCustomRepo.processSaveAll() ---> Error: {}", messageDetail);
            throw new BusinessException("1997", messageDetail, e.getMessage());
        }
    }

    private void insertPrePared(PreparedStatement preparedStatement, RequestContext context, InvHeaderDTO dto) throws SQLException {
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
        preparedStatement.setObject(9, dto.getCode());
        preparedStatement.setObject(10, dto.getApplication());
        preparedStatement.setObject(11, dto.getRefType());
        preparedStatement.setObject(12, dto.getRefCode());
        preparedStatement.setObject(13, dto.getSiteId());
        preparedStatement.setObject(14, dto.getToSiteId());
        preparedStatement.setObject(15, dto.getTransCode());
        preparedStatement.setObject(16, dto.getTransType());
        preparedStatement.setObject(17, dto.getTransDate(), Types.TIMESTAMP);
        preparedStatement.setObject(18, dto.getTransaction());
        preparedStatement.setObject(19, dto.getType());
        preparedStatement.setObject(20, dto.getPeriod());
        preparedStatement.setObject(21, dto.getCurrency());
        preparedStatement.setObject(22, dto.getExchangeRate());
        preparedStatement.setObject(23, dto.getExchangeType());
        preparedStatement.setObject(24, dto.getExchangeEffectDate(), Types.TIMESTAMP);
        preparedStatement.setObject(25, dto.getDocumentNo());
        preparedStatement.setObject(26, dto.getDocumentDate(), Types.TIMESTAMP);
        preparedStatement.setObject(27, dto.getExpiredDate(), Types.TIMESTAMP);
        preparedStatement.setObject(28, dto.getTotalAmount());
        preparedStatement.setObject(29, dto.getDescription());
        if (ObjectUtils.isNotEmpty(dto.getData())) {
            try {
                preparedStatement.setString(30, new ObjectMapper().writeValueAsString(dto.getData()));
            } catch (Exception e) {
                preparedStatement.setNull(30, Types.VARCHAR);
            }
        } else {
            preparedStatement.setNull(30, Types.VARCHAR);
        }
    }

    private void updatePrePared(PreparedStatement preparedStatement, RequestContext context, InvHeaderDTO dto) throws SQLException {
        preparedStatement.setObject(1, context.getRequester());
        preparedStatement.setObject(2, new java.util.Date(), Types.TIMESTAMP);
        preparedStatement.setObject(3, Optional.ofNullable(dto.getVersion()).orElse(0L) + 1);
        preparedStatement.setObject(4, dto.getStatus());
        preparedStatement.setObject(5, dto.getTransDate());
        preparedStatement.setObject(6, dto.getPeriod());
        preparedStatement.setObject(7, dto.getCurrency());
        preparedStatement.setObject(8, dto.getExchangeRate());
        preparedStatement.setObject(9, dto.getExchangeType());
        preparedStatement.setObject(10, dto.getExchangeEffectDate());
        preparedStatement.setObject(11, dto.getDocumentDate());
        preparedStatement.setObject(12, dto.getExpiredDate());
        preparedStatement.setObject(13, dto.getTotalAmount());
        preparedStatement.setObject(14, dto.getDescription());
        if (ObjectUtils.isNotEmpty(dto.getData())) {
            try {
                preparedStatement.setString(15, new ObjectMapper().writeValueAsString(dto.getData()));
            } catch (Exception e) {
                preparedStatement.setNull(15, Types.VARCHAR);
            }
        } else {
            preparedStatement.setNull(15, Types.VARCHAR);
        }
        preparedStatement.setObject(16, context.getCompanyId());
        preparedStatement.setObject(17, dto.getId());
    }

    public void updateTotalAmount(Connection connection,
                                  RequestContext context,
                                  Long invHeaderId,
                                  Set<Long> transactionIds,
                                  BigDecimal newTotalAmount
    ) throws SQLException {

        String sql = """
                WITH total_other AS (
                    SELECT COALESCE(SUM(t.quantity * t.unit_cost), 0) AS total
                    FROM {db_schema}.inv_transaction t
                    WHERE t.inv_header_id = ?
                      AND t.company_id = ?
                      AND (
                            ? IS NULL
                            OR t.id NOT IN (SELECT unnest(?))
                      )
                )
                UPDATE {db_schema}.inv_header h
                SET total_amount = total_other.total + ?,
                    modified_date = NOW(),
                    update_by = ?,
                    version = h.version + 1
                FROM total_other
                WHERE h.id = ?
                  AND h.company_id = ?;
                """;

        sql = sql.replace("{db_schema}", dbSchema);

        try (PreparedStatement ps = connection.prepareStatement(sql)) {

            ps.setLong(1, invHeaderId);
            ps.setLong(2, context.getCompanyId());

            // transactionIds array
            if (ObjectUtils.isEmpty(transactionIds)) {
                ps.setNull(3, Types.ARRAY);
                ps.setNull(4, Types.ARRAY);
            } else {
                Array arr = connection.createArrayOf("bigint",
                        transactionIds.toArray(new Long[0]));
                ps.setArray(3, arr);
                ps.setArray(4, arr);
            }

            ps.setDouble(5, newTotalAmount.doubleValue());
            ps.setString(6, context.getRequester());
            ps.setLong(7, invHeaderId);
            ps.setLong(8, context.getCompanyId());

            ps.executeUpdate();
        }
    }

    public void updateFields(
            Connection connection,
            RequestContext context,
            Object headerObj, // InvHeader || InvHeaderDTO
            Map<String, Object> fields
    ) {
        if (ObjectUtils.isEmpty(headerObj) || CollectionUtils.isEmpty(fields)) {
            return;
        }

        Long cid = context.getCompanyId();
        Long id = MapUtils.getField(headerObj, "id");
        Long version = MapUtils.getField(headerObj, "version");

        if (cid == null || id == null) {
            throw new BusinessException("1997", "Invalid header/dto for updateFields");
        }

        // Build SET
        String dynamicSet = fields.keySet().stream()
                .map(c -> c + " = ?")
                .collect(Collectors.joining(", "));

        // SET cố định + dynamic
        String setClause = "update_by = ?, modified_date = ?, version = ?, " + dynamicSet;

        String sql = """
                UPDATE {db_schema}.inv_header
                SET %s
                WHERE company_id = ? AND id = ?
                """.formatted(setClause)
                .replace("{db_schema}", dbSchema);

        try (PreparedStatement ps = connection.prepareStatement(sql)) {
            int idx = 1;

            // fixed columns
            ps.setObject(idx++, context.getRequester());
            ps.setTimestamp(idx++, new Timestamp(System.currentTimeMillis()));
            ps.setObject(idx++, Optional.ofNullable(version).orElse(0L) + 1);

            // dynamic columns
            for (Object val : fields.values()) {
                setValue(ps, idx++, val);
            }

            // WHERE
            ps.setObject(idx++, cid);
            ps.setObject(idx, id);

            ps.executeUpdate();
        } catch (SQLException e) {
            handleSqlError("InvHeaderCustomRepo.updateFields", e);
        }
    }

    private void handleSqlError(String source, SQLException e) {
        String message = Optional.ofNullable(e.getNextException())
                .map(SQLException::getMessage)
                .orElse(e.getMessage());
        String messageDetail = MessageContext.getMessage(ApplicationConstants.ValidationCode.data_save_error_when_save.getMsg(), new Object[]{message});
        log.error("---> {} ---> Error: {}", source, messageDetail);
        throw new BusinessException("1997", messageDetail, e.getMessage());
    }

    public void updateAmount(Connection connection, RequestContext context, InvHeader header) {
        invHeaderService.updateTotalAmount(context, header);
//        updateFields(connection, context, header, Map.of("total_amount", header.getTotalAmount()));
    }

    public void updateStatus(Connection connection, RequestContext context, InvHeaderDTO headerDTO) {
        updateFields(connection, context, headerDTO, Map.of("status", headerDTO.getStatus()));
    }

    public void updateAmountAndStatus(Connection connection, RequestContext context, InvHeader header) {
        updateFields(connection, context, header, Map.of(
                "total_amount", header.getTotalAmount(),
                "status", header.getStatus()
        ));
    }

    private void setValue(PreparedStatement ps, int index, Object value) throws SQLException {
        if (value == null) {
            ps.setNull(index, Types.NULL);
            return;
        }

        switch (value) {
            case BigDecimal bigDecimal -> ps.setBigDecimal(index, bigDecimal);
            case Double d -> ps.setDouble(index, d);
            case Float f -> ps.setFloat(index, f);
            case Long l -> ps.setLong(index, l);
            case Integer i -> ps.setInt(index, i);
            case Boolean b -> ps.setBoolean(index, b);
            case java.util.Date date -> ps.setTimestamp(index, new Timestamp(date.getTime()));
            case LocalDateTime dateTime -> ps.setTimestamp(index, Timestamp.valueOf(dateTime));
            case LocalDate dateOnly -> ps.setDate(index, Date.valueOf(dateOnly));
            case java.time.Instant instant -> ps.setTimestamp(index, Timestamp.from(instant));
            default ->
                // fallback cho String hoặc object khác
                    ps.setObject(index, value);
        }
    }

}
