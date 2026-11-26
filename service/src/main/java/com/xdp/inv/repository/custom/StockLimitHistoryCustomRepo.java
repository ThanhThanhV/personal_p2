package com.xdp.inv.repository.custom;

import com.xdp.inv.dto.response.StockLimitResult;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.utils.SnowflakeId;
import java.sql.Timestamp;
import java.sql.Types;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Lịch sử chỉ append trong transaction chứng từ. Không ghi từ API preflight hoặc transaction riêng. */
@Repository
@RequiredArgsConstructor
public class StockLimitHistoryCustomRepo {
    public static final String SAVE = "SAVE";
    public static final String IMPORT = "IMPORT";
    public static final String SUBMIT = "SUBMIT";
    public static final String APPROVE = "APPROVE";
    public static final String SYNC = "SYNC";
    private final NamedParameterJdbcTemplate jdbc;
    @Value("${DB_SCHEMA:scm_inv_service}")
    private String schema;

    @Transactional(propagation = Propagation.MANDATORY)
    public void append(RequestContext context, List<Long> documentIds, String documentCode,
                       String action, StockLimitResult result) {
        long operationId = SnowflakeId.getInstance().nextId();
        String sql = """
                INSERT INTO %s.stock_limit_history
                  (id,company_id,operation_id,document_ids,document_code,action,checked_at,checked_by,
                   mode,item_code,unit,min_on_hand,max_on_hand,on_hand,quantity,after_quantity,limit_type,violated,
                   scope,rule_version)
                VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,'COMPANY',3)
                """.formatted(schema);
        // Chỉ lưu cấu hình/kết quả kiểm; số tồn và lượng giữ luôn đọc mới ở lần thao tác tiếp theo.
        jdbc.getJdbcTemplate().batchUpdate(sql, result.getObservations(), 500, (ps, row) -> {
            ps.setLong(1, SnowflakeId.getInstance().nextId());
            ps.setLong(2, context.getCompanyId());
            ps.setLong(3, operationId);
            ps.setArray(4, ps.getConnection().createArrayOf("bigint", documentIds.toArray(Long[]::new)));
            ps.setString(5, documentCode);
            ps.setString(6, action);
            ps.setTimestamp(7, Timestamp.from(result.getCheckedAt()));
            ps.setString(8, context.getRequester());
            ps.setString(9, result.getMode().name());
            ps.setString(10, row.itemCode());
            ps.setString(11, row.unit());
            ps.setObject(12, row.minOnHand(), Types.NUMERIC);
            ps.setObject(13, row.maxOnHand(), Types.NUMERIC);
            ps.setNull(14, Types.NUMERIC);
            ps.setNull(15, Types.NUMERIC);
            ps.setNull(16, Types.NUMERIC);
            ps.setString(17, row.limit().name());
            ps.setBoolean(18, row.violated());
        });
    }
}
