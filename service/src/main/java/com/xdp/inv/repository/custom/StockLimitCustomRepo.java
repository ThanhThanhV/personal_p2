package com.xdp.inv.repository.custom;

import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.dto.BaseTransactionDTO;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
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
        Map<String, Object> parameters = Map.of("cid", context.getCompanyId(), "id", headerId);
        // Dòng TRANSFER V2 nằm ở inv_transaction, ID này mới khớp edited/deleteIds của UI.
        // Không đọc cặp lot_transaction vì một dòng có thể phân bổ nhiều lô.
        String transferFilter = transfer ? """
                 AND (t.site_id IS DISTINCT FROM t.to_site_id
                      OR t.warehouse_id IS DISTINCT FROM t.to_warehouse_id)
                """ : "";
        String sql = """
                SELECT t.id, i.code item_code, s.code site_code, w.code warehouse_code, t.unit, t.quantity,
                       t.site_id, t.warehouse_id, t.to_site_id, t.to_warehouse_id,
                       target_site.code to_site_code, target_warehouse.code to_warehouse_code
                FROM %s.inv_transaction t
                LEFT JOIN %s.item i ON i.id=t.item_id AND i.company_id=t.company_id
                LEFT JOIN %s.site s ON s.id=t.site_id AND s.company_id=t.company_id
                LEFT JOIN %s.warehouse w ON w.id=t.warehouse_id AND w.company_id=t.company_id
                LEFT JOIN %s.site target_site ON target_site.id=t.to_site_id
                     AND target_site.company_id=t.company_id
                LEFT JOIN %s.warehouse target_warehouse ON target_warehouse.id=t.to_warehouse_id
                     AND target_warehouse.company_id=t.company_id
                WHERE t.company_id=:cid AND t.inv_header_id=:id
                """.formatted(dbSchema, dbSchema, dbSchema, dbSchema, dbSchema, dbSchema) + transferFilter;
        return jdbc.query(sql, parameters, (rs, index) ->
                InvTransactionDTO.builder().id(rs.getLong("id")).checkId(rs.getLong("id"))
                        .siteId(rs.getObject("site_id", Long.class)).warehouseId(rs.getObject("warehouse_id", Long.class))
                        .toSiteId(rs.getObject("to_site_id", Long.class))
                        .toWarehouseId(rs.getObject("to_warehouse_id", Long.class))
                        .toSiteCode(rs.getString("to_site_code")).toWarehouseCode(rs.getString("to_warehouse_code"))
                        .itemCode(rs.getString("item_code")).siteCode(rs.getString("site_code"))
                        .warehouseCode(rs.getString("warehouse_code")).unit(rs.getString("unit"))
                        .quantity(rs.getBigDecimal("quantity") != null ? rs.getBigDecimal("quantity") : BigDecimal.ZERO)
                        .build());
    }
}
