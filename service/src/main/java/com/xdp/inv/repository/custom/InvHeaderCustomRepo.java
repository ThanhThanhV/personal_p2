package com.xdp.inv.repository.custom;

import com.xdp.inv.model.InvHeader;
import com.xdp.inv.service.InvHeaderService;
import com.xdp.inv.utils.MapUtils;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.utils.MessageContext;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.DateUtils;
import com.xdp.scm_inv.sdk.utils.DbSanitizer;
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
import java.sql.Date;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.*;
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
        String textSymbol = "(" + StringUtils.generateSymbolByQuantity(28, "?") + ")";
        sql.append("INSERT INTO {db_schema}.inv_header( \n");
        sql.append("company_id, create_by, create_date, modified_date, status, update_by, version, \n");
        sql.append("id, code, application, ref_type, ref_code, trans_code, trans_type, trans_date, \n");
        sql.append("transaction, type, period, currency, exchange_rate, exchange_type, exchange_effect_date, \n");
        sql.append("document_no, document_date, expired_date, total_amount, description, data) \n");
        sql.append("VALUES ").append(textSymbol).append(" \n");

        return new StringBuilder(sql.toString().replace("{db_schema}", dbSchema));
    }

    private StringBuilder sqlUpdateData() {
        String sql = """
                UPDATE {db_schema}.inv_header SET
                update_by = ?, modified_date = ?, version = ?, status = ?,
                trans_date = ?, period = ?, currency = ?, exchange_rate = ?, exchange_type = ?, exchange_effect_date = ?,
                document_date = ?, expired_date = ?, total_amount = ?, description = ?, data = ?
                WHERE company_id = ? AND id = ?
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

    private void insertPrePared(PreparedStatement ps, RequestContext context, InvHeaderDTO dto) throws SQLException {
        Timestamp createdAt = new Timestamp(System.currentTimeMillis());
        Timestamp updatedAt = new Timestamp(createdAt.getTime() + 1);

        JdbcParameterBinder.bind(ps,
                context.getCompanyId(),
                DbSanitizer.clean(Optional.ofNullable(dto.getCreateBy()).orElse(context.getRequester())),
                JdbcParameterBinder.typed(createdAt, Types.TIMESTAMP),
                JdbcParameterBinder.typed(updatedAt, Types.TIMESTAMP),
                Optional.ofNullable(dto.getStatus()).orElse(ApplicationConstants.STATE_ACTIVE),
                DbSanitizer.clean(Optional.ofNullable(dto.getUpdateBy()).orElse(context.getRequester())),
                0,
                dto.getId(),
                DbSanitizer.clean(dto.getCode()),
                DbSanitizer.clean(dto.getApplication()),
                DbSanitizer.clean(dto.getRefType()),
                DbSanitizer.clean(dto.getRefCode()),
                DbSanitizer.clean(dto.getTransCode()),
                DbSanitizer.clean(dto.getTransType()),
                DateUtils.toTimestamp(dto.getTransDate()),
                DbSanitizer.clean(dto.getTransaction()),
                DbSanitizer.clean(dto.getType()),
                DbSanitizer.clean(dto.getPeriod()),
                DbSanitizer.clean(dto.getCurrency()),
                dto.getExchangeRate(),
                DbSanitizer.clean(dto.getExchangeType()),
                DateUtils.toTimestamp(dto.getExchangeEffectDate()),
                DbSanitizer.clean(dto.getDocumentNo()),
                DateUtils.toTimestamp(dto.getDocumentDate()),
                DateUtils.toTimestamp(dto.getExpiredDate()),
                dto.getTotalAmount(),
                DbSanitizer.clean(dto.getDescription()),
                DbSanitizer.toSafeJson(dto.getData()));
    }

    private void updatePrePared(PreparedStatement ps, RequestContext context, InvHeaderDTO dto) throws SQLException {
        Timestamp now = new Timestamp(System.currentTimeMillis());

        JdbcParameterBinder.bind(ps,
                DbSanitizer.clean(context.getRequester()),
                JdbcParameterBinder.typed(now, Types.TIMESTAMP),
                Optional.ofNullable(dto.getVersion()).orElse(0L) + 1,
                dto.getStatus(),
                DateUtils.toTimestamp(dto.getTransDate()),
                DbSanitizer.clean(dto.getPeriod()),
                DbSanitizer.clean(dto.getCurrency()),
                dto.getExchangeRate(),
                DbSanitizer.clean(dto.getExchangeType()),
                DateUtils.toTimestamp(dto.getExchangeEffectDate()),
                DateUtils.toTimestamp(dto.getDocumentDate()),
                DateUtils.toTimestamp(dto.getExpiredDate()),
                dto.getTotalAmount(),
                DbSanitizer.clean(dto.getDescription()),
                DbSanitizer.toSafeJson(dto.getData()),
                context.getCompanyId(),
                dto.getId());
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

            JdbcParameterBinder.Cursor parameters = JdbcParameterBinder.cursor(ps)
                    .bind(invHeaderId)
                    .bind(context.getCompanyId());

            // transactionIds array
            if (ObjectUtils.isEmpty(transactionIds)) {
                parameters.bindNull(Types.ARRAY).bindNull(Types.ARRAY);
            } else {
                Array arr = connection.createArrayOf("bigint",
                        transactionIds.toArray(new Long[0]));
                parameters.bind(arr).bind(arr);
            }

            parameters.bind(newTotalAmount.doubleValue())
                    .bind(context.getRequester())
                    .bind(invHeaderId)
                    .bind(context.getCompanyId());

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
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.inv_header_validate_update_invalid
            );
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

            int affectedRows = ps.executeUpdate();
            if (affectedRows != 1) {
                throw new BusinessException(
                        ApplicationConstants.ValidationCode.inv_header_validate_update_failed,
                        id
                );
            }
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

    private void setValue(
            PreparedStatement ps,
            int index,
            Object value
    ) throws SQLException {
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
            case Short s -> ps.setShort(index, s);
            case Byte b -> ps.setByte(index, b);
            case Boolean bool -> ps.setBoolean(index, bool);
            case String str -> ps.setString(index, str);
            case UUID uuid -> ps.setObject(index, uuid);
            case Instant instant -> ps.setTimestamp(
                    index,
                    DateUtils.toTimestamp(instant)
            );
            case LocalDateTime localDateTime -> ps.setTimestamp(
                    index,
                    Timestamp.valueOf(localDateTime)
            );
            case LocalDate localDate -> ps.setDate(
                    index,
                    Date.valueOf(localDate)
            );
            case LocalTime localTime -> ps.setTime(
                    index,
                    Time.valueOf(localTime)
            );
            case Enum<?> enumValue -> ps.setString(
                    index,
                    enumValue.name()
            );
            default -> ps.setObject(index, value);
        }
    }

}
