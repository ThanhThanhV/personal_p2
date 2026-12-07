package com.xdp.inv.repository.custom;

import com.xdp.lib.dto.RequestContext;
import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.utils.MessageContext;
import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.md.sdk.dto.SiteDTO;
import com.xdp.md.sdk.dto.WarehouseDTO;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.xdp.scm_inv.sdk.dto.BaseTransactionDTO;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.TransactionType;

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.HashSet;
import java.util.stream.Collectors;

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
    private final MdInventoryCatalog catalog;

    @Value("${DB_SCHEMA:scm_inv_service}")
    private String dbSchema;

    public List<BaseTransactionDTO> stock(RequestContext context, Set<String> itemCodes,
                                          Set<String> siteCodes, Set<String> warehouseCodes) {
        return stock(context, itemCodes, siteCodes, warehouseCodes, null);
    }

    /**
     * Một query tổng tồn/giữ hiện tại; chỉ bù phần GI đang kiểm đã giữ, không cộng allocation cha.
     */
    public List<BaseTransactionDTO> stock(RequestContext context, Set<String> itemCodes,
                                          Set<String> siteCodes, Set<String> warehouseCodes, Long headerId) {
        if (itemCodes == null || itemCodes.isEmpty()) {
            return List.of();
        }
        Map<Long, ItemDTO> items = catalog.itemsByCodes(context, itemCodes).values().stream()
                .collect(Collectors.toMap(ItemDTO::getId, item -> item));
        Set<String> resolvedCodes = items.values().stream().map(ItemDTO::getCode).collect(Collectors.toSet());
        if (!resolvedCodes.containsAll(itemCodes)) {
            throw new BusinessException(MessageContext.getMessage("stock_limit.item_unavailable",
                    new Object[]{String.join(", ", itemCodes.stream()
                            .filter(code -> !resolvedCodes.contains(code)).sorted().toList())}));
        }
        Map<String, Object> params = new HashMap<>();
        params.put("cid", context.getCompanyId());
        params.put("itemIds", items.keySet());
        String ownJoin = "";
        String ownQuantity = "0";
        if (headerId != null) {
            params.put("headerId", headerId);
            ownJoin = """
                    LEFT JOIN (
                        SELECT item_warehouse_id, SUM(remaining_quantity) quantity
                        FROM %s.item_warehouse_allocation
                        WHERE company_id=:cid AND type='GI' AND header_id=:headerId
                          AND status=1 AND state IN ('HOLD','CONFIRMED') AND remaining_quantity>0
                        GROUP BY item_warehouse_id
                    ) own ON own.item_warehouse_id=iw.id
                    """.formatted(dbSchema);
            ownQuantity = "COALESCE(SUM(own.quantity),0)";
        }
        String sql = """
                SELECT iw.item_id, iw.unit, COALESCE(SUM(iw.on_hand),0) quantity,
                       COALESCE(SUM(iw.allocated),0) allocated, %s own_quantity
                FROM %s.item_warehouse iw
                %s
                WHERE iw.company_id=:cid AND iw.status=1 AND iw.item_id IN (:itemIds)
                GROUP BY iw.item_id,iw.unit
                """.formatted(ownQuantity, dbSchema, ownJoin);
        return jdbc.query(sql, params, (rs, index) -> new Balance(items.get(rs.getLong("item_id")).getCode(),
                rs.getString("unit"), rs.getBigDecimal("quantity"), rs.getBigDecimal("allocated"),
                rs.getBigDecimal("own_quantity")));
    }

    /**
     * Dữ liệu chỉ trong request; /context cho PO vẫn truyền quantity=on_hand cho kiểm Max.
     */
    public static final class Balance extends BaseTransactionDTO {
        private final BigDecimal allocated;
        private final BigDecimal ownQuantity;

        public Balance(String itemCode, String unit, BigDecimal onHand, BigDecimal allocated, BigDecimal ownQuantity) {
            setItemCode(itemCode);
            setUnit(unit);
            setQuantity(onHand);
            this.allocated = allocated;
            this.ownQuantity = ownQuantity;
        }

        @JsonIgnore
        public BigDecimal getAllocated() {
            return allocated;
        }

        @JsonIgnore
        public BigDecimal getOwnQuantity() {
            return ownQuantity;
        }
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
                SELECT t.id, t.item_id, t.unit, t.quantity,
                       t.site_id, t.warehouse_id, t.to_site_id, t.to_warehouse_id
                FROM %s.inv_transaction t
                WHERE t.company_id=:cid AND t.inv_header_id=:id
                """.formatted(dbSchema) + transferFilter + " ORDER BY t.id";
        List<BaseTransactionDTO> lines = jdbc.query(sql, parameters, (rs, index) ->
                InvTransactionDTO.builder().id(rs.getLong("id")).checkId(rs.getLong("id"))
                        .itemId(rs.getObject("item_id", Long.class))
                        .siteId(rs.getObject("site_id", Long.class))
                        .warehouseId(rs.getObject("warehouse_id", Long.class))
                        .toSiteId(rs.getObject("to_site_id", Long.class))
                        .toWarehouseId(rs.getObject("to_warehouse_id", Long.class))
                        .transaction(transfer ? TransactionType.TRANSFER.getValue() : null)
                        .unit(rs.getString("unit"))
                        .quantity(rs.getBigDecimal("quantity") != null ? rs.getBigDecimal("quantity") : BigDecimal.ZERO)
                        .build());
        if (lines.isEmpty()) {
            return lines;
        }
        Set<Long> itemIds = new HashSet<>();
        Set<Long> siteIds = new HashSet<>();
        Set<Long> warehouseIds = new HashSet<>();
        for (BaseTransactionDTO line : lines) {
            itemIds.add(line.getItemId());
            siteIds.add(line.getSiteId());
            warehouseIds.add(line.getWarehouseId());
            if (line instanceof InvTransactionDTO transaction) {
                siteIds.add(transaction.getToSiteId());
                warehouseIds.add(transaction.getToWarehouseId());
            }
        }
        itemIds.remove(null);
        siteIds.remove(null);
        warehouseIds.remove(null);
        // Danh mục mới chỉ có ở MD; không JOIN bản sao Kho hoặc gọi API theo từng dòng.
        Map<Long, ItemDTO> items = catalog.itemsByIds(context, itemIds);
        Map<Long, SiteDTO> sites = catalog.sitesByIds(context, siteIds);
        Map<Long, WarehouseDTO> warehouses = catalog.warehousesByIds(context, warehouseIds);
        for (BaseTransactionDTO line : lines) {
            ItemDTO item = line.getItemId() == null ? null : items.get(line.getItemId());
            // Giữ dòng thiếu master để service ghép edited/deleteIds trước khi quyết định chặn.
            line.setItemCode(item == null ? null : item.getCode());
            SiteDTO site = line.getSiteId() == null ? null : sites.get(line.getSiteId());
            WarehouseDTO warehouse = line.getWarehouseId() == null ? null : warehouses.get(line.getWarehouseId());
            line.setSiteCode(site == null ? null : site.getCode());
            line.setWarehouseCode(warehouse == null ? null : warehouse.getCode());
            if (line instanceof InvTransactionDTO transaction) {
                SiteDTO targetSite = transaction.getToSiteId() == null ? null : sites.get(transaction.getToSiteId());
                WarehouseDTO targetWarehouse = transaction.getToWarehouseId() == null
                        ? null : warehouses.get(transaction.getToWarehouseId());
                transaction.setToSiteCode(targetSite == null ? null : targetSite.getCode());
                transaction.setToWarehouseCode(targetWarehouse == null ? null : targetWarehouse.getCode());
            }
        }
        return lines;
    }
}
