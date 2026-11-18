package com.xdp.inv.repository.custom;

import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.dto.BaseTransactionDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.TransferType;
import java.math.BigDecimal;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * Custom JDBC Repository tra cứu số dư tồn kho và các dòng chứng từ phục vụ kiểm tra hạn mức tồn kho (Min/Max).
 */
@Repository
@RequiredArgsConstructor
public class StockLimitCustomRepo {
    private final NamedParameterJdbcTemplate jdbc;

    @Value("${DB_SCHEMA:scm_inv_service}")
    private String dbSchema;

    public List<BaseTransactionDTO> stock(RequestContext context, Set<String> itemCodes,
                                           Set<String> siteCodes, Set<String> warehouseCodes) {
        if (itemCodes == null || warehouseCodes == null
                || itemCodes.isEmpty() || warehouseCodes.isEmpty()) {
            return List.of();
        }
        boolean hasSites = siteCodes != null && !siteCodes.isEmpty();
        String siteFilter = hasSites ? " AND s.code IN (:sites)" : "";
        Map<String, Object> params = new HashMap<>();
        params.put("cid", context.getCompanyId());
        params.put("codes", itemCodes);
        params.put("warehouses", warehouseCodes);
        if (hasSites) {
            params.put("sites", siteCodes);
        }
        String sql = """
                SELECT i.code item_code, s.code site_code, w.code warehouse_code, iw.unit,
                       SUM(iw.on_hand) quantity
                FROM %s.item_warehouse iw
                JOIN %s.item i ON i.id=iw.item_id AND i.company_id=iw.company_id
                JOIN %s.site s ON s.id=iw.site_id AND s.company_id=iw.company_id
                JOIN %s.warehouse w ON w.id=iw.warehouse_id AND w.company_id=iw.company_id
                WHERE iw.company_id=:cid AND iw.status=1 AND i.code IN (:codes)
                  AND w.code IN (:warehouses)%s
                GROUP BY i.code,s.code,w.code,iw.unit
                """.formatted(dbSchema, dbSchema, dbSchema, dbSchema, siteFilter);
        return jdbc.query(sql, params, (rs, index) ->
                BaseTransactionDTO.builder().itemCode(rs.getString("item_code"))
                        .siteCode(rs.getString("site_code")).warehouseCode(rs.getString("warehouse_code"))
                        .unit(rs.getString("unit"))
                        .quantity(rs.getBigDecimal("quantity") != null ? rs.getBigDecimal("quantity") : BigDecimal.ZERO)
                        .build());
    }

    public List<BaseTransactionDTO> documentLines(RequestContext context, Long headerId, boolean transfer) {
        if (headerId == null) {
            return List.of();
        }
        String table = transfer ? "lot_transaction" : "inv_transaction";
        String source = transfer ? """
                 AND LOWER(t.ref_type)=:source
                 AND NOT EXISTS (
                     SELECT 1 FROM %s.lot_transaction target
                     WHERE target.company_id=t.company_id AND target.inv_header_id=t.inv_header_id
                       AND target.ref_code=t.ref_code AND LOWER(target.ref_type)=:target
                       AND target.item_id=t.item_id AND target.site_id=t.site_id
                       AND target.warehouse_id=t.warehouse_id)
                """.formatted(dbSchema) : "";
        Map<String, Object> parameters = new HashMap<>();
        parameters.put("cid", context.getCompanyId());
        parameters.put("id", headerId);
        if (transfer) {
            parameters.put("source", TransferType.SOURCE.getValue().toLowerCase());
            parameters.put("target", TransferType.TARGET.getValue().toLowerCase());
        }
        String sql = """
                SELECT t.id, i.code item_code, s.code site_code, w.code warehouse_code, t.unit, t.quantity
                FROM %s.%s t
                JOIN %s.item i ON i.id=t.item_id AND i.company_id=t.company_id
                JOIN %s.site s ON s.id=t.site_id AND s.company_id=t.company_id
                JOIN %s.warehouse w ON w.id=t.warehouse_id AND w.company_id=t.company_id
                WHERE t.company_id=:cid AND t.inv_header_id=:id
                """.formatted(dbSchema, table, dbSchema, dbSchema, dbSchema) + source;
        return jdbc.query(sql, parameters, (rs, index) ->
                BaseTransactionDTO.builder().id(rs.getLong("id")).checkId(rs.getLong("id"))
                        .itemCode(rs.getString("item_code")).siteCode(rs.getString("site_code"))
                        .warehouseCode(rs.getString("warehouse_code")).unit(rs.getString("unit"))
                        .quantity(rs.getBigDecimal("quantity") != null ? rs.getBigDecimal("quantity") : BigDecimal.ZERO)
                        .build());
    }
}
