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

    private void insertPrePared(PreparedStatement ps, RequestContext context, InvHeaderDTO dto) throws SQLException {
        Timestamp createdAt = new Timestamp(System.currentTimeMillis());
        Timestamp updatedAt = new Timestamp(createdAt.getTime() + 1);

        ps.setObject(1, context.getCompanyId());
        ps.setObject(2, DbSanitizer.clean(Optional.ofNullable(dto.getCreateBy()).orElse(context.getRequester())));
        ps.setObject(3, createdAt, Types.TIMESTAMP);
        ps.setObject(4, updatedAt, Types.TIMESTAMP);
        ps.setObject(5, Optional.ofNullable(dto.getStatus()).orElse(ApplicationConstants.STATE_ACTIVE));
        ps.setObject(6, DbSanitizer.clean(Optional.ofNullable(dto.getUpdateBy()).orElse(context.getRequester())));
        ps.setObject(7, 0);
        ps.setObject(8, dto.getId());
        ps.setObject(9, DbSanitizer.clean(dto.getCode()));
        ps.setObject(10, DbSanitizer.clean(dto.getApplication()));
        ps.setObject(11, DbSanitizer.clean(dto.getRefType()));
        ps.setObject(12, DbSanitizer.clean(dto.getRefCode()));
        ps.setObject(13, dto.getSiteId());
        ps.setObject(14, dto.getToSiteId());
        ps.setObject(15, DbSanitizer.clean(dto.getTransCode()));
        ps.setObject(16, DbSanitizer.clean(dto.getTransType()));
        ps.setObject(17, DateUtils.toTimestamp(dto.getTransDate()));
        ps.setObject(18, DbSanitizer.clean(dto.getTransaction()));
        ps.setObject(19, DbSanitizer.clean(dto.getType()));
        ps.setObject(20, DbSanitizer.clean(dto.getPeriod()));
        ps.setObject(21, DbSanitizer.clean(dto.getCurrency()));
        ps.setObject(22, dto.getExchangeRate());
        ps.setObject(23, DbSanitizer.clean(dto.getExchangeType()));
        ps.setObject(24, DateUtils.toTimestamp(dto.getExchangeEffectDate()));
        ps.setObject(25, DbSanitizer.clean(dto.getDocumentNo()));
        ps.setObject(26, DateUtils.toTimestamp(dto.getDocumentDate()));
        ps.setObject(27, DateUtils.toTimestamp(dto.getExpiredDate()));
        ps.setObject(28, dto.getTotalAmount());
        ps.setObject(29, DbSanitizer.clean(dto.getDescription()));
        ps.setString(30, DbSanitizer.toSafeJson(dto.getData()));
    }

    private void updatePrePared(PreparedStatement ps, RequestContext context, InvHeaderDTO dto) throws SQLException {
        Timestamp now = new Timestamp(System.currentTimeMillis());

        ps.setObject(1, DbSanitizer.clean(context.getRequester()));
        ps.setObject(2, now, Types.TIMESTAMP);
        ps.setObject(3, Optional.ofNullable(dto.getVersion()).orElse(0L) + 1);
        ps.setObject(4, dto.getStatus());
        ps.setObject(5, dto.getTransDate());
        ps.setObject(6, DbSanitizer.clean(dto.getPeriod()));
        ps.setObject(7, DbSanitizer.clean(dto.getCurrency()));
        ps.setObject(8, dto.getExchangeRate());
        ps.setObject(9, DbSanitizer.clean(dto.getExchangeType()));
        ps.setObject(10, dto.getExchangeEffectDate());
        ps.setObject(11, DateUtils.toTimestamp(dto.getDocumentDate()));
        ps.setObject(12, DateUtils.toTimestamp(dto.getExpiredDate()));
        ps.setObject(13, dto.getTotalAmount());
        ps.setObject(14, DbSanitizer.clean(dto.getDescription()));
        ps.setString(15, DbSanitizer.toSafeJson(dto.getData()));
        ps.setObject(16, context.getCompanyId());
        ps.setObject(17, dto.getId());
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
