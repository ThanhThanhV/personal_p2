package com.xdp.inv.repository.custom;

import com.xdp.inv.model.InvHeader;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.utils.MessageContext;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.util.CollectionUtils;

import javax.sql.DataSource;
import java.lang.reflect.Field;
import java.math.BigDecimal;
import java.sql.*;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Slf4j
@FieldDefaults(level = AccessLevel.PRIVATE)
public class InvHeaderCustomRepo {

    @Value("${DB_SCHEMA:scm_inv_service}")
    String dbSchema;

    DataSource dataSource;

    public void updateFields(
            Connection connection,
            RequestContext context,
            Object headerObj,              // InvHeader hoặc InvHeaderDTO
            Map<String, Object> fields
    ) {
        if (headerObj == null || CollectionUtils.isEmpty(fields)) {
            return;
        }

        Long companyId = getField(headerObj, "companyId");
        Long id = getField(headerObj, "id");
        Integer version = getField(headerObj, "version");

        if (companyId == null || id == null) {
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
            ps.setObject(idx++, Optional.ofNullable(version).orElse(0) + 1);

            // dynamic columns
            for (Object val : fields.values()) {
                setValue(ps, idx++, val);
            }

            // WHERE
            ps.setObject(idx++, companyId);
            ps.setObject(idx, id);

            ps.executeUpdate();
        } catch (SQLException e) {
            handleSqlError("InvHeaderCustomRepo.updateFields", e);
        }
    }

    /**
     * Tách hàm lấy field chung cho entity & dto
     */
    @SuppressWarnings("unchecked")
    private <T> T getField(Object obj, String fieldName) {
        try {
            Field f = obj.getClass().getDeclaredField(fieldName);
            f.setAccessible(true);
            return (T) f.get(obj);
        } catch (Exception e) {
            return null;
        }
    }

    private void handleSqlError(String source, SQLException e) {
        String message = Optional.ofNullable(e.getNextException())
                .map(SQLException::getMessage)
                .orElse(e.getMessage());
        String messageDetail = MessageContext.getMessage("common.data.error.when_save", new Object[]{message});
        log.error("---> {} ---> Error: {}", source, messageDetail);
        throw new BusinessException("1997", messageDetail, e.getMessage());
    }

    public void updateAmount(Connection connection, RequestContext context, InvHeader header) {
        updateFields(connection, context, header, Map.of("total_amount", header.getTotalAmount()));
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
