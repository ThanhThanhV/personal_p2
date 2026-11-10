package com.xdp.inv.handler.cancel_document.process;

import com.xdp.inv.handler.cancel_document.DocumentResult;
import com.xdp.inv.handler.sync_calculation.common.WacCalculator;
import com.xdp.lib.dto.RequestContext;
import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.md.sdk.dto.ItemDTO;
import lombok.RequiredArgsConstructor;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.*;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ValidationCode;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.MathContext;
import java.sql.Connection;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Tính lại toàn bộ chuỗi lịch sử sau khi chèn nghiệp vụ hủy mà không ghi database.
 *
 * <p>Planner trộn lịch sử hủy mới vào đúng thứ tự ngày chứng từ/ngày tạo/ID, rồi
 * tính lại mọi bản ghi phía sau. Nếu bất kỳ số dư nào âm, toàn bộ thao tác bị dừng
 * trước khi writer gọi repository lần đầu.</p>
 */
@Service
@RequiredArgsConstructor
public class InventoryCancellationPlanner {
    private final MdInventoryCatalog mdCatalog;

    private static final int QUERY_CHUNK_SIZE = 3_500;
    private static final DateTimeFormatter DISPLAY_DATE = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm:ss 'GMT+7'")
            .withZone(ZoneId.of("Asia/Ho_Chi_Minh"));

    /**
     * Lập kế hoạch warehouse, lot và site/WAC trên cùng snapshot của connection.
     */
    public CancellationPlan prepare(Connection connection, RequestContext context, DocumentResult result) {
        List<Object> metadataRows = new ArrayList<>();
        metadataRows.addAll(result.getItemWarehouses());
        metadataRows.addAll(result.getLotMasters());
        metadataRows.addAll(result.getItemSites());
        Map<Long, ItemDTO> items = mdCatalog.enrichCatalogRows(context, metadataRows);
        NamedParameterJdbcTemplate jdbc = CancellationSql.jdbc(connection);
        List<CancellationPlan.Batch> batches = new ArrayList<>();
        Map<Long, HeaderTime> headerTimes = loadHeaderTimes(jdbc, context, result);
        planWarehouses(jdbc, context, result, headerTimes, batches);
        planLots(jdbc, context, result, headerTimes, batches);
        planSites(jdbc, context, result, headerTimes, batches, items);
        return new CancellationPlan(List.copyOf(batches));
    }

    /** Giai đoạn 2: planner cũ đọc danh mục Kho; giữ nguyên công thức để đối chiếu.
    private void planWarehouses(NamedParameterJdbcTemplate jdbc, RequestContext context,
                                DocumentResult result, Map<Long, HeaderTime> headerTimes,
                                List<CancellationPlan.Batch> batches) {
        // Dựng lại available/onHand theo từng movement; allocated được giữ từ master hiện tại.
        Map<Long, ItemWarehouseDTO> masters = result.getItemWarehouses().stream()
                .collect(Collectors.toMap(ItemWarehouseDTO::getId, Function.identity()));
        if (masters.isEmpty()) return;
        // Snapshot master lấy từ entity chỉ có ID. Nạp nhãn một batch để lỗi luôn có mã/tên thực tế.
        queryByIds(jdbc, """
                SELECT w.id,i.code item_code,i.name item_name,
                       wh.code warehouse_code,loc.code location_code
                FROM scm_inv_service.item_warehouse w
                LEFT JOIN scm_inv_service.item i ON i.company_id=w.company_id AND i.id=w.item_id
                LEFT JOIN scm_inv_service.warehouse wh ON wh.company_id=w.company_id AND wh.id=w.warehouse_id
                LEFT JOIN scm_inv_service.warehouse_location loc
                  ON loc.company_id=w.company_id AND loc.id=w.location_id
                WHERE w.company_id=:companyId AND w.id IN (:ids)
                """, context.getCompanyId(), masters.keySet()).forEach(row -> {
            ItemWarehouseDTO master = masters.get(longValue(row.get("id")));
            if (row.get("item_code") != null) master.setItemCode(row.get("item_code").toString());
            if (row.get("item_name") != null) master.setItemName(row.get("item_name").toString());
            if (row.get("warehouse_code") != null) master.setWarehouseCode(row.get("warehouse_code").toString());
            if (row.get("location_code") != null) master.setLocationCode(row.get("location_code").toString());
        });
        List<Map<String, Object>> existing = queryByIds(jdbc, """
                SELECT h.id,h.item_warehouse_id,h.inv_header_id,ih.code header_code,
                       h.quantity,h.command,h.create_date,
                       COALESCE(ih.trans_date,h.trans_date,h.create_date) movement_date
                FROM scm_inv_service.item_warehouse_history h
                JOIN scm_inv_service.inv_header ih ON ih.company_id=h.company_id AND ih.id=h.inv_header_id
                WHERE h.company_id=:companyId AND h.status=1 AND ih.status=1
                  AND h.item_warehouse_id IN (:ids)
                ORDER BY h.item_warehouse_id,movement_date,h.create_date,h.id
                """, context.getCompanyId(), masters.keySet());
        Map<Long, List<Row>> rows = rows(existing, "item_warehouse_id");
        Map<Long, ItemWarehouseHistoryDTO> newById = result.getItemWarehouseHistories().stream()
                .collect(Collectors.toMap(ItemWarehouseHistoryDTO::getId, Function.identity()));
        result.getItemWarehouseHistories().forEach(history -> rows
                .computeIfAbsent(history.getItemWarehouseId(), ignored -> new ArrayList<>())
                .add(Row.newRow(history.getId(), history.getInvHeaderId(), history.getQuantity(), history.getCommand(),
                        history.getTransDate(), history.getCreateDate(), null,
                        headerTimes.get(history.getInvHeaderId()))));
        List<MapSqlParameterSource> updates = new ArrayList<>();
        for (Map.Entry<Long, ItemWarehouseDTO> entry : masters.entrySet()) {
            BigDecimal available = BigDecimal.ZERO;
            BigDecimal onHand = BigDecimal.ZERO;
            List<Row> timeline = rows.getOrDefault(entry.getKey(), new ArrayList<>());
            timeline.sort(needsCorrectionOrder(timeline) ? Row.CORRECTION_ORDER : Row.ORDER);
            for (Row row : timeline) {
                BigDecimal onHandBefore = onHand;
                Map<String, Object> oldData = warehouseOld(entry.getKey(), available, onHand,
                        safe(entry.getValue().getAllocated()));
                BigDecimal sign = increase(row.command) ? BigDecimal.ONE : BigDecimal.ONE.negate();
                available = available.add(row.quantity.multiply(sign));
                onHand = onHand.add(row.quantity.multiply(sign));
                if (available.signum() < 0 || onHand.signum() < 0) {
                    ItemWarehouseDTO master = entry.getValue();
                    throw new BusinessException(ValidationCode.inv_header_cancel_negative_warehouse,
                            label(master.getItemCode(), master.getItemName()), warehouseLabel(master),
                            text(row.headerCode()), date(row.date()), number(onHandBefore), number(row.quantity()),
                            number(onHand), text(master.getUnit()));
                }
                ItemWarehouseHistoryDTO fresh = newById.get(row.id);
                if (fresh != null) {
                    fresh.setAvailable(available);
                    fresh.setOnHand(onHand);
                    fresh.setOldData(oldData);
                } else updates.add(params("id", row.id, "available", available,
                        "onHand", onHand, "oldData", CancellationSql.json(oldData)));
            }
            ItemWarehouseDTO master = entry.getValue();
            master.setOnHand(onHand);
            master.setAvailable(available.subtract(safe(master.getAllocated())));
            if (master.getAvailable().signum() < 0) {
                throw new BusinessException(ValidationCode.inv_header_cancel_reserved_warehouse,
                        label(master.getItemCode(), master.getItemName()), warehouseLabel(master),
                        number(onHand), number(master.getAllocated()), text(master.getUnit()));
            }
        }
        add(batches, "UPDATE scm_inv_service.item_warehouse_history SET available=:available,on_hand=:onHand,old_data=CAST(:oldData AS jsonb),modified_date=NOW() WHERE id=:id", updates);
    }
     */
    private void planWarehouses(NamedParameterJdbcTemplate jdbc, RequestContext context,
                                DocumentResult result, Map<Long, HeaderTime> headerTimes,
                                List<CancellationPlan.Batch> batches) {
        // Dựng lại available/onHand theo từng movement; allocated được giữ từ master hiện tại.
        Map<Long, ItemWarehouseDTO> masters = result.getItemWarehouses().stream()
                .collect(Collectors.toMap(ItemWarehouseDTO::getId, Function.identity()));
        if (masters.isEmpty()) return;

        List<Map<String, Object>> existing = queryByIds(jdbc, """
                SELECT h.id,h.item_warehouse_id,h.inv_header_id,ih.code header_code,
                       h.quantity,h.command,h.create_date,
                       COALESCE(ih.trans_date,h.trans_date,h.create_date) movement_date
                FROM scm_inv_service.item_warehouse_history h
                JOIN scm_inv_service.inv_header ih ON ih.company_id=h.company_id AND ih.id=h.inv_header_id
                WHERE h.company_id=:companyId AND h.status=1 AND ih.status=1
                  AND h.item_warehouse_id IN (:ids)
                ORDER BY h.item_warehouse_id,movement_date,h.create_date,h.id
                """, context.getCompanyId(), masters.keySet());
        Map<Long, List<Row>> rows = rows(existing, "item_warehouse_id");
        Map<Long, ItemWarehouseHistoryDTO> newById = result.getItemWarehouseHistories().stream()
                .collect(Collectors.toMap(ItemWarehouseHistoryDTO::getId, Function.identity()));
        result.getItemWarehouseHistories().forEach(history -> rows
                .computeIfAbsent(history.getItemWarehouseId(), ignored -> new ArrayList<>())
                .add(Row.newRow(history.getId(), history.getInvHeaderId(), history.getQuantity(), history.getCommand(),
                        history.getTransDate(), history.getCreateDate(), null,
                        headerTimes.get(history.getInvHeaderId()))));
        List<MapSqlParameterSource> updates = new ArrayList<>();
        for (Map.Entry<Long, ItemWarehouseDTO> entry : masters.entrySet()) {
            BigDecimal available = BigDecimal.ZERO;
            BigDecimal onHand = BigDecimal.ZERO;
            List<Row> timeline = rows.getOrDefault(entry.getKey(), new ArrayList<>());
            timeline.sort(needsCorrectionOrder(timeline) ? Row.CORRECTION_ORDER : Row.ORDER);
            for (Row row : timeline) {
                BigDecimal onHandBefore = onHand;
                Map<String, Object> oldData = warehouseOld(entry.getKey(), available, onHand,
                        safe(entry.getValue().getAllocated()));
                BigDecimal sign = increase(row.command) ? BigDecimal.ONE : BigDecimal.ONE.negate();
                available = available.add(row.quantity.multiply(sign));
                onHand = onHand.add(row.quantity.multiply(sign));
                if (available.signum() < 0 || onHand.signum() < 0) {
                    ItemWarehouseDTO master = entry.getValue();
                    throw new BusinessException(ValidationCode.inv_header_cancel_negative_warehouse,
                            label(master.getItemCode(), master.getItemName()), warehouseLabel(master),
                            text(row.headerCode()), date(row.date()), number(onHandBefore), number(row.quantity()),
                            number(onHand), text(master.getUnit()));
                }
                ItemWarehouseHistoryDTO fresh = newById.get(row.id);
                if (fresh != null) {
                    fresh.setAvailable(available);
                    fresh.setOnHand(onHand);
                    fresh.setOldData(oldData);
                } else updates.add(params("id", row.id, "available", available,
                        "onHand", onHand, "oldData", CancellationSql.json(oldData)));
            }
            ItemWarehouseDTO master = entry.getValue();
            master.setOnHand(onHand);
            master.setAvailable(available.subtract(safe(master.getAllocated())));
            if (master.getAvailable().signum() < 0) {
                throw new BusinessException(ValidationCode.inv_header_cancel_reserved_warehouse,
                        label(master.getItemCode(), master.getItemName()), warehouseLabel(master),
                        number(onHand), number(master.getAllocated()), text(master.getUnit()));
            }
        }
        add(batches, "UPDATE scm_inv_service.item_warehouse_history SET available=:available,on_hand=:onHand,old_data=CAST(:oldData AS jsonb),modified_date=NOW() WHERE id=:id", updates);
    }

    /** Giai đoạn 2: planner cũ đọc danh mục Kho; giữ nguyên công thức để đối chiếu.
    private void planLots(NamedParameterJdbcTemplate jdbc, RequestContext context,
                          DocumentResult result, Map<Long, HeaderTime> headerTimes,
                          List<CancellationPlan.Batch> batches) {
        // Available chạy theo lịch sử; quantity chỉ giảm khi hoàn tác chính giao dịch nhập GR.
        Map<Long, LotMasterDTO> masters = result.getLotMasters().stream()
                .collect(Collectors.toMap(LotMasterDTO::getId, Function.identity()));
        if (masters.isEmpty()) return;
        queryByIds(jdbc, """
                SELECT l.id,i.code item_code,i.name item_name
                FROM scm_inv_service.lot_master l
                LEFT JOIN scm_inv_service.item i ON i.company_id=l.company_id AND i.id=l.item_id
                WHERE l.company_id=:companyId AND l.id IN (:ids)
                """, context.getCompanyId(), masters.keySet()).forEach(row -> {
            LotMasterDTO master = masters.get(longValue(row.get("id")));
            if (row.get("item_code") != null) master.setItemCode(row.get("item_code").toString());
            if (row.get("item_name") != null) master.setItemName(row.get("item_name").toString());
        });
        List<Map<String, Object>> existing = queryByIds(jdbc, """
                SELECT h.id,h.lot_id,h.inv_header_id,ih.code header_code,
                       h.quantity,h.command,h.unit_cost,h.create_date,
                       COALESCE(ih.trans_date,h.trans_date,h.create_date) movement_date
                FROM scm_inv_service.lot_history h
                JOIN scm_inv_service.inv_header ih ON ih.company_id=h.company_id AND ih.id=h.inv_header_id
                WHERE h.company_id=:companyId AND h.status=1 AND ih.status=1
                  AND h.lot_id IN (:ids)
                ORDER BY h.lot_id,movement_date,h.create_date,h.id
                """, context.getCompanyId(), masters.keySet());
        Map<Long, List<Row>> rows = rows(existing, "lot_id");
        Map<Long, LotHistoryDTO> newById = result.getLotHistories().stream()
                .collect(Collectors.toMap(LotHistoryDTO::getId, Function.identity()));
        Map<Long, BigDecimal> receiptCancelByLot = result.getLotHistories().stream()
                .filter(history -> "GR".equalsIgnoreCase(history.getAction()))
                .filter(history -> !increase(history.getCommand()))
                .collect(Collectors.groupingBy(LotHistoryDTO::getLotId,
                        Collectors.reducing(BigDecimal.ZERO, LotHistoryDTO::getQuantity,
                                (left, right) -> safe(left).add(safe(right)))));
        result.getLotHistories().forEach(history -> rows.computeIfAbsent(history.getLotId(), ignored -> new ArrayList<>())
                .add(Row.newRow(history.getId(), history.getInvHeaderId(), history.getQuantity(), history.getCommand(),
                        history.getTransDate(), history.getCreateDate(), history.getUnitCost(),
                        headerTimes.get(history.getInvHeaderId()))));
        List<MapSqlParameterSource> updates = new ArrayList<>();
        for (Map.Entry<Long, LotMasterDTO> entry : masters.entrySet()) {
            BigDecimal available = BigDecimal.ZERO;
            BigDecimal inventoryValue = BigDecimal.ZERO;
            List<Row> timeline = rows.getOrDefault(entry.getKey(), new ArrayList<>());
            timeline.sort(needsCorrectionOrder(timeline) ? Row.CORRECTION_ORDER : Row.ORDER);
            for (Row row : timeline) {
                BigDecimal availableBefore = available;
                BigDecimal valueBefore = inventoryValue;
                BigDecimal sign = increase(row.command) ? BigDecimal.ONE : BigDecimal.ONE.negate();
                available = available.add(row.quantity.multiply(sign));
                inventoryValue = inventoryValue.add(
                        row.quantity.multiply(row.unitCost).multiply(sign));
                if (available.signum() < 0) {
                    LotMasterDTO master = entry.getValue();
                    throw new BusinessException(ValidationCode.inv_header_cancel_negative_lot,
                            label(master.getItemCode(), master.getItemName()), text(master.getCode()),
                            text(row.headerCode()), date(row.date()), number(availableBefore), number(row.quantity()),
                            number(available), text(master.getUnit()));
                }
                if (inventoryValue.signum() < 0) {
                    LotMasterDTO master = entry.getValue();
                    throw new BusinessException(ValidationCode.inv_header_cancel_negative_lot_value,
                            label(master.getItemCode(), master.getItemName()), text(master.getCode()),
                            text(row.headerCode()), date(row.date()), number(valueBefore),
                            number(row.quantity().multiply(row.unitCost())), number(inventoryValue));
                }
                LotHistoryDTO fresh = newById.get(row.id);
                if (fresh != null) fresh.setAvailable(available);
                else updates.add(params("id", row.id, "available", available));
            }
            entry.getValue().setAvailable(available);
            BigDecimal receiptCancelQuantity = receiptCancelByLot.getOrDefault(
                    entry.getKey(), BigDecimal.ZERO);
            BigDecimal originalQuantityBefore = safe(entry.getValue().getQuantity());
            entry.getValue().setQuantity(originalQuantityBefore.subtract(receiptCancelQuantity));
            if (safe(entry.getValue().getQuantity()).signum() < 0) {
                LotMasterDTO master = entry.getValue();
                throw new BusinessException(ValidationCode.inv_header_cancel_receipt_quantity_mismatch,
                        label(master.getItemCode(), master.getItemName()), text(master.getCode()),
                        number(originalQuantityBefore), number(receiptCancelQuantity), text(master.getUnit()));
            }
            entry.getValue().setStatus(available.signum() > 0 ? 1 : 0);
            entry.getValue().setTotalAmount(inventoryValue);
            entry.getValue().setUnitCost(available.signum() == 0 ? BigDecimal.ZERO
                    : inventoryValue.divide(available, MathContext.DECIMAL128));
        }
        add(batches, "UPDATE scm_inv_service.lot_history SET available=:available,modified_date=NOW() WHERE id=:id", updates);
    }
     */
    private void planLots(NamedParameterJdbcTemplate jdbc, RequestContext context,
                          DocumentResult result, Map<Long, HeaderTime> headerTimes,
                          List<CancellationPlan.Batch> batches) {
        // Available chạy theo lịch sử; quantity chỉ giảm khi hoàn tác chính giao dịch nhập GR.
        Map<Long, LotMasterDTO> masters = result.getLotMasters().stream()
                .collect(Collectors.toMap(LotMasterDTO::getId, Function.identity()));
        if (masters.isEmpty()) return;

        List<Map<String, Object>> existing = queryByIds(jdbc, """
                SELECT h.id,h.lot_id,h.inv_header_id,ih.code header_code,
                       h.quantity,h.command,h.unit_cost,h.create_date,
                       COALESCE(ih.trans_date,h.trans_date,h.create_date) movement_date
                FROM scm_inv_service.lot_history h
                JOIN scm_inv_service.inv_header ih ON ih.company_id=h.company_id AND ih.id=h.inv_header_id
                WHERE h.company_id=:companyId AND h.status=1 AND ih.status=1
                  AND h.lot_id IN (:ids)
                ORDER BY h.lot_id,movement_date,h.create_date,h.id
                """, context.getCompanyId(), masters.keySet());
        Map<Long, List<Row>> rows = rows(existing, "lot_id");
        Map<Long, LotHistoryDTO> newById = result.getLotHistories().stream()
                .collect(Collectors.toMap(LotHistoryDTO::getId, Function.identity()));
        Map<Long, BigDecimal> receiptCancelByLot = result.getLotHistories().stream()
                .filter(history -> "GR".equalsIgnoreCase(history.getAction()))
                .filter(history -> !increase(history.getCommand()))
                .collect(Collectors.groupingBy(LotHistoryDTO::getLotId,
                        Collectors.reducing(BigDecimal.ZERO, LotHistoryDTO::getQuantity,
                                (left, right) -> safe(left).add(safe(right)))));
        result.getLotHistories().forEach(history -> rows.computeIfAbsent(history.getLotId(), ignored -> new ArrayList<>())
                .add(Row.newRow(history.getId(), history.getInvHeaderId(), history.getQuantity(), history.getCommand(),
                        history.getTransDate(), history.getCreateDate(), history.getUnitCost(),
                        headerTimes.get(history.getInvHeaderId()))));
        List<MapSqlParameterSource> updates = new ArrayList<>();
        for (Map.Entry<Long, LotMasterDTO> entry : masters.entrySet()) {
            BigDecimal available = BigDecimal.ZERO;
            BigDecimal inventoryValue = BigDecimal.ZERO;
            List<Row> timeline = rows.getOrDefault(entry.getKey(), new ArrayList<>());
            timeline.sort(needsCorrectionOrder(timeline) ? Row.CORRECTION_ORDER : Row.ORDER);
            for (Row row : timeline) {
                BigDecimal availableBefore = available;
                BigDecimal valueBefore = inventoryValue;
                BigDecimal sign = increase(row.command) ? BigDecimal.ONE : BigDecimal.ONE.negate();
                available = available.add(row.quantity.multiply(sign));
                inventoryValue = inventoryValue.add(
                        row.quantity.multiply(row.unitCost).multiply(sign));
                if (available.signum() < 0) {
                    LotMasterDTO master = entry.getValue();
                    throw new BusinessException(ValidationCode.inv_header_cancel_negative_lot,
                            label(master.getItemCode(), master.getItemName()), text(master.getCode()),
                            text(row.headerCode()), date(row.date()), number(availableBefore), number(row.quantity()),
                            number(available), text(master.getUnit()));
                }
                if (inventoryValue.signum() < 0) {
                    LotMasterDTO master = entry.getValue();
                    throw new BusinessException(ValidationCode.inv_header_cancel_negative_lot_value,
                            label(master.getItemCode(), master.getItemName()), text(master.getCode()),
                            text(row.headerCode()), date(row.date()), number(valueBefore),
                            number(row.quantity().multiply(row.unitCost())), number(inventoryValue));
                }
                LotHistoryDTO fresh = newById.get(row.id);
                if (fresh != null) fresh.setAvailable(available);
                else updates.add(params("id", row.id, "available", available));
            }
            entry.getValue().setAvailable(available);
            BigDecimal receiptCancelQuantity = receiptCancelByLot.getOrDefault(
                    entry.getKey(), BigDecimal.ZERO);
            BigDecimal originalQuantityBefore = safe(entry.getValue().getQuantity());
            entry.getValue().setQuantity(originalQuantityBefore.subtract(receiptCancelQuantity));
            if (safe(entry.getValue().getQuantity()).signum() < 0) {
                LotMasterDTO master = entry.getValue();
                throw new BusinessException(ValidationCode.inv_header_cancel_receipt_quantity_mismatch,
                        label(master.getItemCode(), master.getItemName()), text(master.getCode()),
                        number(originalQuantityBefore), number(receiptCancelQuantity), text(master.getUnit()));
            }
            entry.getValue().setStatus(available.signum() > 0 ? 1 : 0);
            entry.getValue().setTotalAmount(inventoryValue);
            entry.getValue().setUnitCost(available.signum() == 0 ? BigDecimal.ZERO
                    : inventoryValue.divide(available, MathContext.DECIMAL128));
        }
        add(batches, "UPDATE scm_inv_service.lot_history SET available=:available,modified_date=NOW() WHERE id=:id", updates);
    }

    /** Giai đoạn 2: planner cũ đọc danh mục Kho; giữ nguyên công thức để đối chiếu.
    private void planSites(NamedParameterJdbcTemplate jdbc, RequestContext context,
                           DocumentResult result, Map<Long, HeaderTime> headerTimes,
                           List<CancellationPlan.Batch> batches) {
        // Tính lại số lượng và giá bình quân di động (WAC) cho cả các lịch sử phía sau.
        Map<Long, ItemSiteDTO> masters = result.getItemSites().stream()
                .collect(Collectors.toMap(ItemSiteDTO::getId, Function.identity()));
        if (masters.isEmpty()) return;
        Map<Long, BigDecimal> configuredStandardCosts = new HashMap<>();
        Set<Long> standardCostSiteIds = new HashSet<>();
        queryByIds(jdbc, """
                SELECT s.id, i.pricing_method, i.standard_cost,i.code item_code,i.name item_name,site.code site_code
                FROM scm_inv_service.item_site s
                JOIN scm_inv_service.item i
                  ON i.company_id=s.company_id AND i.id=s.item_id
                LEFT JOIN scm_inv_service.site site ON site.company_id=s.company_id AND site.id=s.site_id
                WHERE s.company_id=:companyId AND s.id IN (:ids)
                """, context.getCompanyId(), masters.keySet()).forEach(row -> {
            Long itemSiteId = longValue(row.get("id"));
            ItemSiteDTO siteMaster = masters.get(itemSiteId);
            if (row.get("item_code") != null) siteMaster.setItemCode(row.get("item_code").toString());
            if (row.get("item_name") != null) siteMaster.setItemName(row.get("item_name").toString());
            if (row.get("site_code") != null) siteMaster.setSiteCode(row.get("site_code").toString());
            if ("STANDARD_COST".equalsIgnoreCase(Objects.toString(row.get("pricing_method"), ""))) {
                BigDecimal configured = row.get("standard_cost") == null
                        ? null : decimal(row.get("standard_cost"));
                if (configured == null || configured.signum() <= 0) {
                    ItemSiteDTO master = masters.get(itemSiteId);
                    throw new BusinessException(ValidationCode.inv_header_cancel_missing_standard_cost,
                            label(master.getItemCode(), master.getItemName()), text(master.getSiteCode()));
                }
                standardCostSiteIds.add(itemSiteId);
                configuredStandardCosts.put(itemSiteId, configured);
            }
        });
        Map<String, BigDecimal> costs = new HashMap<>();
        queryByIds(jdbc, """
                WITH movement_value AS (
                    SELECT tx.inv_header_id,s.id item_site_id,
                           SUM(COALESCE(tx.quantity,0)) qty,
                           SUM(CASE
                                 WHEN ih.transaction LIKE 'GI%' OR ih.transaction='ADJ-OUT'
                                   THEN COALESCE(lta.actual_amount,tx.total_amount,0)
                                 ELSE COALESCE(tx.total_amount,0)
                               END) amount
                    FROM scm_inv_service.inv_transaction tx
                    JOIN scm_inv_service.inv_header ih
                      ON ih.company_id=tx.company_id AND ih.id=tx.inv_header_id
                    JOIN scm_inv_service.item_site s
                      ON s.company_id=tx.company_id AND s.item_id=tx.item_id
                     AND s.site_id=tx.site_id
                     AND LOWER(s.unit)=LOWER(tx.unit)
                    LEFT JOIN (
                        SELECT company_id,inv_transaction_id,
                               SUM(COALESCE(quantity,0)
                                   * COALESCE(unit_cost_at_time,unit_cost,0)) actual_amount
                        FROM scm_inv_service.lot_transaction
                        GROUP BY company_id,inv_transaction_id
                    ) lta ON lta.company_id=tx.company_id AND lta.inv_transaction_id=tx.id
                    WHERE tx.company_id=:companyId AND s.id IN (:ids)
                      AND ih.transaction <> 'TRANSFER'
                    GROUP BY tx.inv_header_id,s.id

                    UNION ALL

                    -- TRANSFER phải định giá theo site của chính SOURCE/TARGET.
                    -- Không join qua inv_transaction nguồn vì một dòng có thể sinh N cặp lot.
                    SELECT lt.inv_header_id,s.id item_site_id,
                           SUM(COALESCE(lt.quantity,0)) qty,
                           SUM(COALESCE(lt.quantity,0)
                               * COALESCE(lt.unit_cost_at_time,lt.unit_cost,0)) amount
                    FROM scm_inv_service.lot_transaction lt
                    JOIN scm_inv_service.inv_header ih
                      ON ih.company_id=lt.company_id AND ih.id=lt.inv_header_id
                    JOIN scm_inv_service.item_site s
                      ON s.company_id=lt.company_id AND s.item_id=lt.item_id
                     AND s.site_id=lt.site_id
                     AND LOWER(s.unit)=LOWER(lt.unit)
                    WHERE lt.company_id=:companyId AND s.id IN (:ids)
                      AND ih.transaction = 'TRANSFER'
                      AND UPPER(COALESCE(lt.ref_type,'')) IN ('SOURCE','TARGET')
                    GROUP BY lt.inv_header_id,s.id
                )
                SELECT inv_header_id,item_site_id,SUM(qty) qty,SUM(amount) amount
                FROM movement_value
                GROUP BY inv_header_id,item_site_id
                """, context.getCompanyId(), masters.keySet()).forEach(row -> {
            BigDecimal qty = decimal(row.get("qty"));
            costs.put(longValue(row.get("inv_header_id")) + "_" + longValue(row.get("item_site_id")),
                    qty.signum() == 0 ? BigDecimal.ZERO : decimal(row.get("amount")).divide(qty, MathContext.DECIMAL128));
        });
        List<Map<String, Object>> existing = queryByIds(jdbc, """
                SELECT h.id,h.item_site_id,h.inv_header_id,ih.code header_code,
                       h.quantity,h.command,h.create_date,
                       COALESCE(ih.trans_date,h.create_date) movement_date,ih.transaction,ih.trans_type
                FROM scm_inv_service.item_site_history h
                JOIN scm_inv_service.inv_header ih ON ih.company_id=h.company_id AND ih.id=h.inv_header_id
                WHERE h.company_id=:companyId AND h.status=1 AND ih.status=1 AND h.item_site_id IN (:ids)
                ORDER BY h.item_site_id,movement_date,h.create_date,h.id
                """, context.getCompanyId(), masters.keySet());
        Map<Long, List<SiteRow>> rows = new HashMap<>();
        existing.forEach(row -> rows.computeIfAbsent(longValue(row.get("item_site_id")), ignored -> new ArrayList<>())
                .add(SiteRow.existing(row)));
        Map<Long, ItemSiteHistoryDTO> newById = result.getItemSiteHistories().stream()
                .collect(Collectors.toMap(ItemSiteHistoryDTO::getId, Function.identity()));
        result.getItemSiteHistories().forEach(history -> rows
                .computeIfAbsent(history.getItemSiteId(), ignored -> new ArrayList<>())
                .add(SiteRow.fresh(history, headerTimes.get(history.getInvHeaderId()))));
        List<MapSqlParameterSource> updates = new ArrayList<>();
        for (Map.Entry<Long, ItemSiteDTO> entry : masters.entrySet()) {
            WacCalculator.State state = new WacCalculator.State(BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO);
            boolean standardCostMethod = standardCostSiteIds.contains(entry.getKey());
            BigDecimal last = BigDecimal.ZERO;
            BigDecimal standard = configuredStandardCosts.getOrDefault(entry.getKey(), BigDecimal.ZERO);
            List<SiteRow> timeline = rows.getOrDefault(entry.getKey(), new ArrayList<>());
            timeline.sort(needsCorrectionOrder(timeline) ? SiteRow.CORRECTION_ORDER : SiteRow.ORDER);
            for (SiteRow row : timeline) {
                Map<String, Object> old = siteOld(entry.getKey(), state, last, standard);
                BigDecimal cost = costs.getOrDefault(row.headerId + "_" + entry.getKey(), BigDecimal.ZERO);
                WacCalculator.State before = state;
                BigDecimal movementCost = cost;
                try {
                    if (increase(row.command)) {
                        state = WacCalculator.increase(state, row.quantity, cost);
                        last = cost;
                        if (!standardCostMethod) {
                            standard = cost;
                        }
                    } else {
                        movementCost = row.transaction != null && row.transaction.startsWith("GI")
                                && !"GI-RET".equals(row.transType) ? state.averageCost() : cost;
                        state = WacCalculator.decrease(state, row.quantity, movementCost);
                    }
                } catch (IllegalArgumentException exception) {
                    BigDecimal sign = increase(row.command) ? BigDecimal.ONE : BigDecimal.ONE.negate();
                    BigDecimal quantityAfter = before.quantity().add(row.quantity.multiply(sign));
                    BigDecimal amountAfter = before.amount().add(
                            row.quantity.multiply(movementCost).multiply(sign));
                    ItemSiteDTO master = entry.getValue();
                    BusinessException failure = new BusinessException(
                            ValidationCode.inv_header_cancel_invalid_site_value,
                            label(master.getItemCode(), master.getItemName()), text(master.getSiteCode()),
                            text(row.headerCode()), date(row.date()), number(before.quantity()), number(row.quantity()),
                            number(quantityAfter), number(before.amount()), number(amountAfter),
                            text(master.getUnit()));
                    failure.initCause(exception);
                    throw failure;
                }
                ItemSiteHistoryDTO fresh = newById.get(row.id);
                if (fresh != null) {
                    fresh.setAvailable(state.quantity());
                    fresh.setAverageCost(state.averageCost());
                    fresh.setLastCost(last);
                    fresh.setStandardCost(standard);
                    fresh.setOldData(old);
                } else updates.add(params("id", row.id, "available", state.quantity(),
                        "averageCost", state.averageCost(), "lastCost", last,
                        "standardCost", standard, "oldData", CancellationSql.json(old)));
            }
            ItemSiteDTO master = entry.getValue();
            master.setAvailable(state.quantity());
            master.setAverageCost(state.averageCost());
            master.setLastCost(last);
            master.setStandardCost(standard);
        }
        add(batches, "UPDATE scm_inv_service.item_site_history SET available=:available,average_cost=:averageCost,last_cost=:lastCost,standard_cost=:standardCost,old_data=CAST(:oldData AS jsonb),modified_date=NOW() WHERE id=:id", updates);
    }
     */
    private void planSites(NamedParameterJdbcTemplate jdbc, RequestContext context,
                           DocumentResult result, Map<Long, HeaderTime> headerTimes,
                           List<CancellationPlan.Batch> batches, Map<Long, ItemDTO> items) {
        // Tính lại số lượng và giá bình quân di động (WAC) cho cả các lịch sử phía sau.
        Map<Long, ItemSiteDTO> masters = result.getItemSites().stream()
                .collect(Collectors.toMap(ItemSiteDTO::getId, Function.identity()));
        if (masters.isEmpty()) return;
        Map<Long, BigDecimal> configuredStandardCosts = new HashMap<>();
        Set<Long> standardCostSiteIds = new HashSet<>();
        for (Map.Entry<Long, ItemSiteDTO> entry : masters.entrySet()) {
            ItemSiteDTO master = entry.getValue();
            ItemDTO item = master.getItemId() == null ? null : items.get(master.getItemId());
            if (item != null && "STANDARD_COST".equalsIgnoreCase(item.getPricingMethod())) {
                BigDecimal configured = item.getStandardCost();
                if (configured == null || configured.signum() <= 0) {
                    throw new BusinessException(ValidationCode.inv_header_cancel_missing_standard_cost,
                            label(master.getItemCode(), master.getItemName()), text(master.getSiteCode()));
                }
                standardCostSiteIds.add(entry.getKey());
                configuredStandardCosts.put(entry.getKey(), configured);
            }
        }
        Map<String, BigDecimal> costs = new HashMap<>();
        queryByIds(jdbc, """
                WITH movement_value AS (
                    SELECT tx.inv_header_id,s.id item_site_id,
                           SUM(COALESCE(tx.quantity,0)) qty,
                           SUM(CASE
                                 WHEN ih.transaction LIKE 'GI%' OR ih.transaction='ADJ-OUT'
                                   THEN COALESCE(lta.actual_amount,tx.total_amount,0)
                                 ELSE COALESCE(tx.total_amount,0)
                               END) amount
                    FROM scm_inv_service.inv_transaction tx
                    JOIN scm_inv_service.inv_header ih
                      ON ih.company_id=tx.company_id AND ih.id=tx.inv_header_id
                    JOIN scm_inv_service.item_site s
                      ON s.company_id=tx.company_id AND s.item_id=tx.item_id
                     AND s.site_id=tx.site_id
                     AND LOWER(s.unit)=LOWER(tx.unit)
                    LEFT JOIN (
                        SELECT company_id,inv_transaction_id,
                               SUM(COALESCE(quantity,0)
                                   * COALESCE(unit_cost_at_time,unit_cost,0)) actual_amount
                        FROM scm_inv_service.lot_transaction
                        GROUP BY company_id,inv_transaction_id
                    ) lta ON lta.company_id=tx.company_id AND lta.inv_transaction_id=tx.id
                    WHERE tx.company_id=:companyId AND s.id IN (:ids)
                      AND ih.transaction <> 'TRANSFER'
                    GROUP BY tx.inv_header_id,s.id

                    UNION ALL

                    -- TRANSFER phải định giá theo site của chính SOURCE/TARGET.
                    -- Không join qua inv_transaction nguồn vì một dòng có thể sinh N cặp lot.
                    SELECT lt.inv_header_id,s.id item_site_id,
                           SUM(COALESCE(lt.quantity,0)) qty,
                           SUM(COALESCE(lt.quantity,0)
                               * COALESCE(lt.unit_cost_at_time,lt.unit_cost,0)) amount
                    FROM scm_inv_service.lot_transaction lt
                    JOIN scm_inv_service.inv_header ih
                      ON ih.company_id=lt.company_id AND ih.id=lt.inv_header_id
                    JOIN scm_inv_service.item_site s
                      ON s.company_id=lt.company_id AND s.item_id=lt.item_id
                     AND s.site_id=lt.site_id
                     AND LOWER(s.unit)=LOWER(lt.unit)
                    WHERE lt.company_id=:companyId AND s.id IN (:ids)
                      AND ih.transaction = 'TRANSFER'
                      AND UPPER(COALESCE(lt.ref_type,'')) IN ('SOURCE','TARGET')
                    GROUP BY lt.inv_header_id,s.id
                )
                SELECT inv_header_id,item_site_id,SUM(qty) qty,SUM(amount) amount
                FROM movement_value
                GROUP BY inv_header_id,item_site_id
                """, context.getCompanyId(), masters.keySet()).forEach(row -> {
            BigDecimal qty = decimal(row.get("qty"));
            costs.put(longValue(row.get("inv_header_id")) + "_" + longValue(row.get("item_site_id")),
                    qty.signum() == 0 ? BigDecimal.ZERO : decimal(row.get("amount")).divide(qty, MathContext.DECIMAL128));
        });
        List<Map<String, Object>> existing = queryByIds(jdbc, """
                SELECT h.id,h.item_site_id,h.inv_header_id,ih.code header_code,
                       h.quantity,h.command,h.create_date,
                       COALESCE(ih.trans_date,h.create_date) movement_date,ih.transaction,ih.trans_type
                FROM scm_inv_service.item_site_history h
                JOIN scm_inv_service.inv_header ih ON ih.company_id=h.company_id AND ih.id=h.inv_header_id
                WHERE h.company_id=:companyId AND h.status=1 AND ih.status=1 AND h.item_site_id IN (:ids)
                ORDER BY h.item_site_id,movement_date,h.create_date,h.id
                """, context.getCompanyId(), masters.keySet());
        Map<Long, List<SiteRow>> rows = new HashMap<>();
        existing.forEach(row -> rows.computeIfAbsent(longValue(row.get("item_site_id")), ignored -> new ArrayList<>())
                .add(SiteRow.existing(row)));
        Map<Long, ItemSiteHistoryDTO> newById = result.getItemSiteHistories().stream()
                .collect(Collectors.toMap(ItemSiteHistoryDTO::getId, Function.identity()));
        result.getItemSiteHistories().forEach(history -> rows
                .computeIfAbsent(history.getItemSiteId(), ignored -> new ArrayList<>())
                .add(SiteRow.fresh(history, headerTimes.get(history.getInvHeaderId()))));
        List<MapSqlParameterSource> updates = new ArrayList<>();
        for (Map.Entry<Long, ItemSiteDTO> entry : masters.entrySet()) {
            WacCalculator.State state = new WacCalculator.State(BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO);
            boolean standardCostMethod = standardCostSiteIds.contains(entry.getKey());
            BigDecimal last = BigDecimal.ZERO;
            BigDecimal standard = configuredStandardCosts.getOrDefault(entry.getKey(), BigDecimal.ZERO);
            List<SiteRow> timeline = rows.getOrDefault(entry.getKey(), new ArrayList<>());
            timeline.sort(needsCorrectionOrder(timeline) ? SiteRow.CORRECTION_ORDER : SiteRow.ORDER);
            for (SiteRow row : timeline) {
                Map<String, Object> old = siteOld(entry.getKey(), state, last, standard);
                BigDecimal cost = costs.getOrDefault(row.headerId + "_" + entry.getKey(), BigDecimal.ZERO);
                WacCalculator.State before = state;
                BigDecimal movementCost = cost;
                try {
                    if (increase(row.command)) {
                        state = WacCalculator.increase(state, row.quantity, cost);
                        last = cost;
                        if (!standardCostMethod) {
                            standard = cost;
                        }
                    } else {
                        movementCost = row.transaction != null && row.transaction.startsWith("GI")
                                && !"GI-RET".equals(row.transType) ? state.averageCost() : cost;
                        state = WacCalculator.decrease(state, row.quantity, movementCost);
                    }
                } catch (IllegalArgumentException exception) {
                    BigDecimal sign = increase(row.command) ? BigDecimal.ONE : BigDecimal.ONE.negate();
                    BigDecimal quantityAfter = before.quantity().add(row.quantity.multiply(sign));
                    BigDecimal amountAfter = before.amount().add(
                            row.quantity.multiply(movementCost).multiply(sign));
                    ItemSiteDTO master = entry.getValue();
                    BusinessException failure = new BusinessException(
                            ValidationCode.inv_header_cancel_invalid_site_value,
                            label(master.getItemCode(), master.getItemName()), text(master.getSiteCode()),
                            text(row.headerCode()), date(row.date()), number(before.quantity()), number(row.quantity()),
                            number(quantityAfter), number(before.amount()), number(amountAfter),
                            text(master.getUnit()));
                    failure.initCause(exception);
                    throw failure;
                }
                ItemSiteHistoryDTO fresh = newById.get(row.id);
                if (fresh != null) {
                    fresh.setAvailable(state.quantity());
                    fresh.setAverageCost(state.averageCost());
                    fresh.setLastCost(last);
                    fresh.setStandardCost(standard);
                    fresh.setOldData(old);
                } else updates.add(params("id", row.id, "available", state.quantity(),
                        "averageCost", state.averageCost(), "lastCost", last,
                        "standardCost", standard, "oldData", CancellationSql.json(old)));
            }
            ItemSiteDTO master = entry.getValue();
            master.setAvailable(state.quantity());
            master.setAverageCost(state.averageCost());
            master.setLastCost(last);
            master.setStandardCost(standard);
        }
        add(batches, "UPDATE scm_inv_service.item_site_history SET available=:available,average_cost=:averageCost,last_cost=:lastCost,standard_cost=:standardCost,old_data=CAST(:oldData AS jsonb),modified_date=NOW() WHERE id=:id", updates);
    }

    private Map<Long, List<Row>> rows(List<Map<String, Object>> data, String groupKey) {
        Map<Long, List<Row>> result = new HashMap<>();
        data.forEach(row -> result.computeIfAbsent(longValue(row.get(groupKey)), ignored -> new ArrayList<>())
                .add(Row.existing(row)));
        return result;
    }

    /** Nạp thời gian header mới đúng một lần để warehouse, lot và site có cùng thứ tự. */
    private Map<Long, HeaderTime> loadHeaderTimes(NamedParameterJdbcTemplate jdbc,
                                                   RequestContext context, DocumentResult result) {
        Set<Long> ids = java.util.stream.Stream.of(
                        result.getItemWarehouseHistories().stream()
                                .map(ItemWarehouseHistoryDTO::getInvHeaderId),
                        result.getLotHistories().stream().map(LotHistoryDTO::getInvHeaderId),
                        result.getItemSiteHistories().stream().map(ItemSiteHistoryDTO::getInvHeaderId))
                .flatMap(Function.identity()).filter(Objects::nonNull).collect(Collectors.toSet());
        Map<Long, HeaderTime> times = new HashMap<>();
        queryByIds(jdbc, """
                SELECT h.id,
                       CASE WHEN h.ref_type='DOCUMENT-CANCEL' AND source.trans_date IS NOT NULL
                            THEN source.trans_date ELSE h.trans_date END AS effective_date,
                       h.create_date,h.code,h.transaction,h.trans_type
                FROM scm_inv_service.inv_header h
                LEFT JOIN scm_inv_service.inv_header source
                  ON source.company_id=h.company_id AND source.code=h.ref_code
                WHERE h.company_id=:companyId AND h.id IN (:ids)
                """, context.getCompanyId(), ids).forEach(row ->
                times.put(longValue(row.get("id")), new HeaderTime(
                        Row.instant(row.get("effective_date")), Row.instant(row.get("create_date")),
                        Objects.toString(row.get("code"), null),
                        Objects.toString(row.get("transaction"), null),
                        Objects.toString(row.get("trans_type"), null))));
        return times;
    }

    /**
     * Query theo chunk để không tạo câu SQL chứa hàng chục nghìn bind parameter.
     */
    private List<Map<String, Object>> queryByIds(NamedParameterJdbcTemplate jdbc, String sql,
                                                 Long companyId, Collection<Long> ids) {
        if (ids == null || ids.isEmpty()) return List.of();
        List<Long> sorted = ids.stream().sorted().toList();
        List<Map<String, Object>> result = new ArrayList<>();
        for (int from = 0; from < sorted.size(); from += QUERY_CHUNK_SIZE) {
            int to = Math.min(from + QUERY_CHUNK_SIZE, sorted.size());
            result.addAll(jdbc.queryForList(sql, Map.of("companyId", companyId,
                    "ids", sorted.subList(from, to))));
        }
        return result;
    }

    private void add(List<CancellationPlan.Batch> batches, String sql, List<MapSqlParameterSource> rows) {
        if (!rows.isEmpty()) batches.add(new CancellationPlan.Batch(sql, List.copyOf(rows)));
    }

    private MapSqlParameterSource params(Object... pairs) {
        MapSqlParameterSource result = new MapSqlParameterSource();
        for (int i = 0; i < pairs.length; i += 2) result.addValue((String) pairs[i], pairs[i + 1]);
        return result;
    }

    private Map<String, Object> warehouseOld(Long id, BigDecimal available, BigDecimal onHand, BigDecimal allocated) {
        Map<String, Object> old = new LinkedHashMap<>();
        old.put("id", id);
        old.put("available", available);
        old.put("onHand", onHand);
        old.put("allocated", allocated);
        old.put("allocatedSo", BigDecimal.ZERO);
        old.put("allocatedGi", BigDecimal.ZERO);
        old.put("quantityPo", BigDecimal.ZERO);
        old.put("quantityPp", BigDecimal.ZERO);
        return old;
    }

    private Map<String, Object> siteOld(Long id, WacCalculator.State state, BigDecimal last, BigDecimal standard) {
        Map<String, Object> old = new LinkedHashMap<>();
        old.put("id", id);
        old.put("available", state.quantity());
        old.put("averageCost", state.averageCost());
        old.put("lastCost", last);
        old.put("standardCost", standard);
        return old;
    }

    private boolean increase(String command) {
        return "INCREASE".equalsIgnoreCase(command);
    }

    private BigDecimal safe(BigDecimal value) {
        return value == null ? BigDecimal.ZERO : value;
    }

    private String warehouseLabel(ItemWarehouseDTO master) {
        return text(master.getWarehouseCode())
                + (master.getLocationCode() == null ? "" : " / " + master.getLocationCode());
    }

    private String label(String code, String name) {
        return text(code) + (name == null || name.isBlank() ? "" : " - " + name);
    }

    private String text(String value) {
        return value == null || value.isBlank() ? "-" : value;
    }

    private String number(BigDecimal value) {
        return safe(value).stripTrailingZeros().toPlainString();
    }

    private String date(Instant value) {
        return value == null ? "-" : DISPLAY_DATE.format(value);
    }

    /**
     * Nhận diện chuỗi backdate bất thường: ngày hiệu lực cách ngày tạo history
     * quá một ngày. Chỉ chuỗi như vậy mới dùng correction-order để không làm
     * thay đổi thứ tự của các giao dịch hợp lệ.
     */
    private boolean needsCorrectionOrder(List<? extends TimelineRow> rows) {
        return rows.stream().anyMatch(row -> row.date() != null && row.created() != null
                && row.created().isAfter(row.date().plusSeconds(24 * 60 * 60L)));
    }

    private BigDecimal decimal(Object value) {
        return value == null ? BigDecimal.ZERO : value instanceof BigDecimal b ? b : new BigDecimal(value.toString());
    }

    private Long longValue(Object value) {
        return value == null ? null : ((Number) value).longValue();
    }

    private interface TimelineRow {
        Instant date();
        Instant created();
    }

    private record Row(Long id, Long headerId, String headerCode, BigDecimal quantity,
                       String command, Instant date, Instant created, BigDecimal unitCost, boolean fresh)
            implements TimelineRow {
        private static final Comparator<Row> ORDER = Comparator.comparing(Row::date,
                Comparator.nullsLast(Comparator.naturalOrder()))
                // Khi chỉ có ngày hiệu lực (không có thứ tự giờ nghiệp vụ đáng tin cậy),
                // phải dựng lại toàn bộ giao dịch INCREASE trước DECREASE trong cùng ngày.
                // Nhờ vậy GR đến muộn trong ngày không tạo ra âm giả; đồng thời cặp
                // GI nguồn và history hủy GI (INCREASE) được replay như một cặp triệt tiêu.
                .thenComparingInt(Row::cancellationPriority)
                .thenComparing(Row::created,
                Comparator.nullsLast(Comparator.naturalOrder())).thenComparing(Row::id);

        private static final Comparator<Row> CORRECTION_ORDER = Comparator.comparing(Row::created,
                Comparator.nullsLast(Comparator.naturalOrder()))
                .thenComparing(Row::date, Comparator.nullsLast(Comparator.naturalOrder()))
                .thenComparingInt(Row::cancellationPriority).thenComparing(Row::id);

        static Row existing(Map<String, Object> row) {
            return new Row(longOf(row.get("id")), longOf(row.get("inv_header_id")),
                    Objects.toString(row.get("header_code"), null), dec(row.get("quantity")),
                    Objects.toString(row.get("command"), ""), instant(row.get("movement_date")),
                    instant(row.get("create_date")), dec(row.get("unit_cost")), false);
        }

        static Row newRow(Long id, Long headerId, BigDecimal qty, String command, Instant date,
                          Instant created, BigDecimal unitCost, HeaderTime time) {
            return new Row(id, headerId, time == null ? null : time.code, dec(qty), command,
                    time == null ? date : time.date,
                    created == null ? (time == null ? Instant.MAX : time.created) : created,
                    dec(unitCost), true);
        }

        private int cancellationPriority() {
            return "INCREASE".equalsIgnoreCase(command) ? 0 : 1;
        }

        private static Long longOf(Object value) {
            return value == null ? null : ((Number) value).longValue();
        }

        private static BigDecimal dec(Object value) {
            return value == null ? BigDecimal.ZERO : value instanceof BigDecimal b ? b : new BigDecimal(value.toString());
        }

        private static Instant instant(Object value) {
            if (value == null) return null;
            if (value instanceof Instant i) return i;
            if (value instanceof Timestamp t) return t.toInstant();
            if (value instanceof Date d) return d.toInstant();
            return Instant.parse(value.toString());
        }
    }

    private record SiteRow(Long id, Long headerId, String headerCode, BigDecimal quantity, String command, Instant date,
                           Instant created, String transaction, String transType, boolean fresh)
            implements TimelineRow {
        private static final Comparator<SiteRow> ORDER = Comparator.comparing(SiteRow::date,
                Comparator.nullsLast(Comparator.naturalOrder()))
                .thenComparingInt(SiteRow::cancellationPriority)
                .thenComparing(SiteRow::created,
                Comparator.nullsLast(Comparator.naturalOrder())).thenComparing(SiteRow::id);

        private static final Comparator<SiteRow> CORRECTION_ORDER = Comparator.comparing(SiteRow::created,
                Comparator.nullsLast(Comparator.naturalOrder()))
                .thenComparing(SiteRow::date, Comparator.nullsLast(Comparator.naturalOrder()))
                .thenComparingInt(SiteRow::cancellationPriority).thenComparing(SiteRow::id);

        static SiteRow existing(Map<String, Object> row) {
            return new SiteRow(((Number) row.get("id")).longValue(),
                    ((Number) row.get("inv_header_id")).longValue(), Objects.toString(row.get("header_code"), null),
                    Row.dec(row.get("quantity")), Objects.toString(row.get("command"), ""),
                    Row.instant(row.get("movement_date")), Row.instant(row.get("create_date")),
                    Objects.toString(row.get("transaction"), null), Objects.toString(row.get("trans_type"), null), false);
        }

        static SiteRow fresh(ItemSiteHistoryDTO row, HeaderTime time) {
            return new SiteRow(row.getId(), row.getInvHeaderId(), time == null ? null : time.code,
                    safeStatic(row.getQuantity()), row.getCommand(),
                    time == null ? Instant.MAX : time.date,
                    row.getCreateDate() == null ? (time == null ? Instant.MAX : time.created) : row.getCreateDate(),
                    time == null ? row.getAction() : time.transaction, time == null ? row.getType() : time.transType,
                    true);
        }

        private int cancellationPriority() {
            return "INCREASE".equalsIgnoreCase(command) ? 0 : 1;
        }

        private static BigDecimal safeStatic(BigDecimal value) {
            return value == null ? BigDecimal.ZERO : value;
        }
    }

    private record HeaderTime(Instant date, Instant created, String code, String transaction, String transType) {
    }
}
