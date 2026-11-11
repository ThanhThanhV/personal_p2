package com.xdp.inv.service.summary;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.xdp.inv.dto.record.WarehouseMonthlySummaryRecord;
import com.xdp.inv.dto.report.projection.WarehouseMonthlyAmountProjection;
import com.xdp.inv.dto.report.projection.WarehouseMonthlyQtyProjection;
import com.xdp.inv.dto.request.WarehouseMonthlySummaryRequest;
import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.inv.job.core.JobProgressReporter;
import com.xdp.inv.job.service.business.PartitionMaintenanceService;
import com.xdp.inv.migrate.service.inventory.InventoryResyncScope;
import com.xdp.inv.migrate.service.revalue.InventoryRevalueService;
import com.xdp.inv.model.WarehouseMonthlySummary;
import com.xdp.inv.repository.WarehouseMonthlySummaryRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.md.sdk.dto.SiteDTO;
import com.xdp.md.sdk.dto.WarehouseDTO;
import com.xdp.scm_inv.sdk.dto.WarehouseMonthlySummaryDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ValidationCode;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.DateUtils;
import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.math.MathContext;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import java.util.stream.Stream;

@Service
@RequiredArgsConstructor
@Slf4j
/**
 * Chốt nhập-xuất-tồn theo tháng cho từng bucket vật lý giống item_warehouse.
 * Không đọc giá bình quân từ item_site; GI-RET và hàng theo lô giữ giá gốc.
 */
public class WarehouseMonthlySummaryService {

    private static final int SUMMARY_WRITE_BATCH_SIZE = 1_000;

    private final WarehouseMonthlySummaryRepo summaryRepo;
    private final NamedParameterJdbcTemplate jdbcTemplate;
    private final RedissonClient redissonClient;
    private final PlatformTransactionManager transactionManager;
    private final PartitionMaintenanceService partitionMaintenanceService;
    private final EntityManager entityManager;
    private final InventoryRevalueService revaluation;
    private final MdInventoryCatalog mdCatalog;
    private final ObjectMapper objectMapper;

    public Object execute(
            RequestContext context,
            WarehouseMonthlySummaryRequest request
    ) {
        return execute(context, request, JobProgressReporter.NO_OP);
    }

    public Object execute(
            RequestContext context,
            WarehouseMonthlySummaryRequest request,
            JobProgressReporter progressReporter
    ) {
        validateAction(request);

        return switch (request.getActionEnum()) {
            case REBUILD_MONTH -> executeRebuild(context, request, progressReporter);
            case REBUILD_RANGE -> executeRebuildRange(context, request, progressReporter);
            case CALCULATE_BALANCE -> executeCalculate(context, request);
        };
    }

    public Object executeRebuild(
            RequestContext context,
            WarehouseMonthlySummaryRequest request
    ) {
        return executeRebuild(context, request, JobProgressReporter.NO_OP);
    }

    private Object executeRebuild(
            RequestContext context, WarehouseMonthlySummaryRequest request, JobProgressReporter progressReporter
    ) {
        YearMonth requestedMonth = YearMonth.of(request.getYear(), request.getMonth());
        YearMonth rebuildFrom = resolveEarliestCancelledDocumentMonth(
                context.getCompanyId(), requestedMonth, requestedMonth)
                .filter(month -> month.isBefore(requestedMonth))
                .orElse(requestedMonth);
        ensureSummaryPartitions(rebuildFrom, requestedMonth, progressReporter);
        return executeWithCompanyLock(context.getCompanyId(), () -> {
            int rebuiltMonths = rebuildMonths(context, rebuildFrom, requestedMonth, progressReporter);
            return Map.of(
                    "success", true,
                    "requestedMonth", requestedMonth.toString(),
                    "rebuiltFromMonth", rebuildFrom.toString(),
                    "rebuiltMonths", rebuiltMonths
            );
        });
    }

    public List<WarehouseMonthlySummaryRecord> executeCalculate(
            RequestContext context,
            WarehouseMonthlySummaryRequest request
    ) {
        return executeWithCompanyLock(context.getCompanyId(), () -> {
            TransactionTemplate transactionTemplate = new TransactionTemplate(transactionManager);
            transactionTemplate.setReadOnly(true);
            return transactionTemplate.execute(status -> calculateBalance(context, request));
        });
    }

    public Object executeRebuildRange(RequestContext context, WarehouseMonthlySummaryRequest request) {
        return executeRebuildRange(context, request, JobProgressReporter.NO_OP);
    }

    private Object executeRebuildRange(
            RequestContext context, WarehouseMonthlySummaryRequest request, JobProgressReporter progressReporter
    ) {
        YearMonth requestedFrom = YearMonth.from(request.getFromDate());
        YearMonth last = YearMonth.from(request.getToDate());
        YearMonth rebuildFrom = resolveEarliestCancelledDocumentMonth(context.getCompanyId(), requestedFrom, last)
                .filter(month -> month.isBefore(requestedFrom))
                .orElse(requestedFrom);
        ensureSummaryPartitions(rebuildFrom, last, progressReporter);
        return executeWithCompanyLock(context.getCompanyId(), () -> {
            int rebuiltMonths = rebuildMonths(context, rebuildFrom, last, progressReporter);
            return Map.of(
                    "success", true,
                    "requestedFromMonth", requestedFrom.toString(),
                    "rebuiltFromMonth", rebuildFrom.toString(),
                    "toMonth", last.toString(),
                    "rebuiltMonths", rebuiltMonths
            );
        });
    }

    private void ensureSummaryPartitions(
            YearMonth first,
            YearMonth last,
            JobProgressReporter progressReporter
    ) {
        long totalMonths = java.time.temporal.ChronoUnit.MONTHS.between(first, last) + 1;
        progressReporter.update(0, totalMonths, "Kiểm tra partition từ " + first + " đến " + last);
        YearMonth current = first;
        while (!current.isAfter(last)) {
            partitionMaintenanceService.createWarehouseMonthlySummaryPartition(current.atDay(1));
            progressReporter.update(
                    0, totalMonths, "Partition tháng " + current + " đã sẵn sàng");
            current = current.plusMonths(1);
        }
    }

    private int rebuildMonths(
            RequestContext context, YearMonth first, YearMonth last, JobProgressReporter progressReporter
    ) {
        int rebuiltMonths = 0;
        long totalMonths = java.time.temporal.ChronoUnit.MONTHS.between(first, last) + 1;
        progressReporter.update(0, totalMonths, "Chuẩn bị rebuild từ " + first + " đến " + last);
        YearMonth current = first;
        long rangeStartedAt = System.nanoTime();
        TransactionTemplate transactionTemplate = new TransactionTemplate(transactionManager);
        // Dựng projection nhóm đã revalue một lần cho cả dải, không replay toàn lịch sử ở mỗi tháng.
        Set<Long> revaluedItems = revaluation.refreshProtectedSummaries(context);
        while (!current.isAfter(last)) {
            long monthStartedAt = System.nanoTime();
            WarehouseMonthlySummaryRequest monthlyRequest = WarehouseMonthlySummaryRequest.builder()
                    .action(ApplicationConstants.WarehouseMonthlySummaryAction.REBUILD_MONTH.getValue())
                    .year(current.getYear())
                    .month(current.getMonthValue())
                    .build();
            // Chốt từng tháng trong transaction riêng để giảm thời gian giữ transaction DB.
            // Redis lock vẫn giữ xuyên suốt dải tháng, tránh hai tiến trình cùng rebuild một công ty.
            transactionTemplate.executeWithoutResult(status -> rebuildMonth(context, monthlyRequest, revaluedItems));
            rebuiltMonths++;
            progressReporter.update(rebuiltMonths, totalMonths, "Đã commit tháng " + current);
            log.info("Warehouse monthly rebuild progress companyId={}, month={}, elapsedMs={}",
                    context.getCompanyId(), current,
                    TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - monthStartedAt));
            current = current.plusMonths(1);
        }
        log.info("Warehouse monthly rebuild range done companyId={}, fromMonth={}, toMonth={}, months={}, elapsedMs={}",
                context.getCompanyId(), first, last, rebuiltMonths,
                TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - rangeStartedAt));
        return rebuiltMonths;
    }

    private <T> T executeWithCompanyLock(Long companyId, Supplier<T> action) {
        // Dùng chung với các API WAC migration/recalculate-cost.
        String lockKey = "lock:inventory-valuation:company:" + companyId;
        RLock lock = redissonClient.getLock(lockKey);
        boolean locked = false;
        try {
            // Không truyền leaseTime: Redisson watchdog tự gia hạn trong suốt batch dài.
            locked = lock.tryLock(5, TimeUnit.SECONDS);
            if (!locked) {
                throw new BusinessException("Đang có tiến trình tính tồn đầu kỳ/cuối kỳ khác chạy cho công ty "
                        + companyId + ". Vui lòng thử lại sau.");
            }
            return action.get();
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new BusinessException("Tiến trình tính tồn đầu kỳ/cuối kỳ bị gián đoạn khi chờ khóa", exception);
        } finally {
            if (locked && lock.isHeldByCurrentThread()) {
                lock.unlock();
            }
        }
    }

    Optional<YearMonth> resolveEarliestCancelledDocumentMonth(
            Long companyId,
            YearMonth firstCancelMonth,
            YearMonth lastCancelMonth
    ) {
        Instant fromDate = firstCancelMonth.atDay(1)
                .atStartOfDay(DateUtils.DEFAULT_ZONE_ID).toInstant();
        Instant toDate = lastCancelMonth.plusMonths(1).atDay(1)
                .atStartOfDay(DateUtils.DEFAULT_ZONE_ID).toInstant();
        Instant originalDate = jdbcTemplate.query("""
                SELECT MIN(original.trans_date) AS original_trans_date
                FROM scm_inv_service.inv_header cancel_header
                JOIN scm_inv_service.inv_header original
                  ON original.company_id = cancel_header.company_id
                 AND original.code = cancel_header.ref_code
                 AND original.transaction = cancel_header.transaction
                WHERE cancel_header.company_id = :companyId
                  AND cancel_header.status = 1
                  AND cancel_header.transaction IN ('GR', 'GI')
                  AND cancel_header.ref_type = 'DOCUMENT-CANCEL'
                  AND cancel_header.trans_date >= :fromDate
                  AND cancel_header.trans_date < :toDate
                """, Map.of(
                "companyId", companyId,
                "fromDate", Timestamp.from(fromDate),
                "toDate", Timestamp.from(toDate)
        ), resultSet -> {
            if (!resultSet.next() || resultSet.getTimestamp("original_trans_date") == null) {
                return null;
            }
            return resultSet.getTimestamp("original_trans_date").toInstant();
        });
        return Optional.ofNullable(originalDate)
                .map(date -> YearMonth.from(date.atZone(DateUtils.DEFAULT_ZONE_ID)));
    }

    protected void rebuildMonth(
            RequestContext context,
            WarehouseMonthlySummaryRequest request
    ) {
        rebuildMonth(context, request, revaluation.refreshProtectedSummaries(context));
    }

    private void rebuildMonth(RequestContext context, WarehouseMonthlySummaryRequest request, Set<Long> revaluedItems) {
        Long cid = context.getCompanyId();
        // Chạy trước mọi ghi checkpoint legacy: giữ giá theo movement cho nhóm đã revalue.
        // Cùng company/header/stock lock và fence với command sửa giá; không lấy bình quân tháng ghi đè GI.

        YearMonth month = YearMonth.of(
                request.getYear(),
                request.getMonth()
        );

        LocalDate monthDate = month.atDay(1);
        LocalDate prevMonthDate = month.minusMonths(1).atDay(1);

        Instant fromDate = monthDate
                .atStartOfDay(DateUtils.DEFAULT_ZONE_ID)
                .toInstant();

        Instant toDate = month.plusMonths(1)
                .atDay(1)
                .atStartOfDay(DateUtils.DEFAULT_ZONE_ID)
                .toInstant();

        // Dùng checkpoint tháng trước để tránh quét lại toàn bộ lịch sử ở mỗi tháng.
        Map<WarehouseSummaryKey, WarehouseMonthlySummary> prevMap =
                toSummaryMap(summaryRepo.findClosedByCompanyIdAndMonthDate(cid, prevMonthDate));

        if (prevMap.isEmpty() && summaryRepo.existsInventoryHistoryBefore(cid, fromDate)) {
            throw new BusinessException(
                    "Previous monthly summary is missing for " + prevMonthDate
                            + "; rebuild summaries sequentially from the first transaction month"
            );
        }

        Map<WarehouseSummaryKey, WarehouseMonthlySummary> currentMap =
                toSummaryMap(summaryRepo.findCurrentByCompanyIdAndMonthDate(cid, monthDate));

        Map<Long, ItemDTO> items = movementItems(context, fromDate, toDate);
        String catalog = catalogJson(items);
        Map<WarehouseSummaryKey, WarehouseMonthlySummaryDTO> movementMap =
                loadMovement(cid, fromDate, toDate, catalog);

        Set<WarehouseSummaryKey> keys = new HashSet<>();
        keys.addAll(prevMap.keySet());
        keys.addAll(currentMap.keySet());
        keys.addAll(movementMap.keySet());
        keys.removeIf(key -> revaluedItems.contains(key.itemId()));

        List<WarehouseMonthlySummary> saveList = new ArrayList<>();
        Instant now = Instant.now();
        WarehouseSummaryKey shortageKey = null;
        IllegalArgumentException valuationFailure = null;

        for (WarehouseSummaryKey key : keys) {
            WarehouseMonthlySummary prev = prevMap.get(key);
            WarehouseMonthlySummaryDTO movement = movementMap.get(key);

            BigDecimal openingQty = nvl(prev == null ? null : prev.getClosingQty());
            BigDecimal openingAmount = nvl(prev == null ? null : prev.getClosingAmount());

            BigDecimal importQty = nvl(movement == null ? null : movement.getImportQty());
            BigDecimal exportQty = nvl(movement == null ? null : movement.getExportQty());
            BigDecimal fixedExportQty = nvl(movement == null ? null : movement.getFixedExportQty());

            BigDecimal importAmount = nvl(movement == null ? null : movement.getImportAmount());
            BigDecimal fixedExportAmount = nvl(movement == null ? null : movement.getFixedExportAmount());
            // Với hàng AVERAGE, đưa toàn bộ lượng/giá trị tăng trong kỳ vào trước rồi mới
            // định giá phần giảm. Cách này tránh âm giả khi nhiều chứng từ cùng ngày có cùng mốc giờ.
            MonthlyWarehouseValuation.Result valuation;
            try {
                valuation = MonthlyWarehouseValuation.calculate(
                        openingQty, openingAmount, importQty, importAmount,
                        exportQty, fixedExportQty, fixedExportAmount);
            } catch (IllegalArgumentException exception) {
                shortageKey = key;
                valuationFailure = exception;
                break;
            }

            BigDecimal exportAmount = valuation.decreaseAmount();
            BigDecimal closingQty = valuation.closingQty();
            BigDecimal closingAmount = valuation.closingAmount();

            WarehouseMonthlySummary entity = currentMap.computeIfAbsent(
                    key,
                    k -> WarehouseMonthlySummary.builder()
                            .companyId(cid)
                            .monthDate(monthDate)
                            .siteId(k.siteId())
                            .warehouseId(k.warehouseId())
                            .locationType(k.locationType())
                            .locationId(k.locationId())
                            .itemId(k.itemId())
                            .build()
            );

            if (movement != null) {
                entity.setSiteId(movement.getSiteId());
                entity.setWarehouseId(movement.getWarehouseId());
                entity.setLocationId(movement.getLocationId());
                entity.setItemId(movement.getItemId());
            } else if (prev != null) {
                entity.setSiteId(prev.getSiteId());
                entity.setWarehouseId(prev.getWarehouseId());
                entity.setLocationId(prev.getLocationId());
                entity.setItemId(prev.getItemId());
            }

            entity.setUnit(resolveUnit(movement, null, prev));
            entity.setLocationType(key.locationType());

            entity.setOpeningQty(openingQty);
            entity.setOpeningAmount(openingAmount);

            entity.setImportQty(importQty);
            entity.setImportAmount(importAmount);

            entity.setExportQty(exportQty.add(fixedExportQty));
            entity.setExportAmount(exportAmount);

            entity.setClosingQty(closingQty);
            entity.setClosingAmount(closingAmount);
            // averageCost trên summary là giá của tồn cuối kỳ; giá dùng xuất trong tháng
            // có thể khác ở case GI-RET và đã được đóng băng trên lot_transaction.
            entity.setAverageCost(valuation.closingAverageCost());

            entity.setClosed(true);
            entity.setClosedDate(now);

            entity.setUpdateBy(context.getRequester());
            entity.setModifiedDate(now);
            if (entity.getCreateDate() == null) {
                entity.setCreateBy(context.getRequester());
                entity.setCreateDate(now);
            }
            entity.setStatus(ApplicationConstants.STATUS_ACTIVE);

            saveList.add(entity);
            if (saveList.size() >= SUMMARY_WRITE_BATCH_SIZE) {
                saveSummaryBatch(saveList);
            }
        }

        if (shortageKey != null) {
            WarehouseMonthlySummary prev = prevMap.get(shortageKey);
            WarehouseMonthlySummaryDTO movement = movementMap.get(shortageKey);
            BigDecimal openingQty = nvl(prev == null ? null : prev.getClosingQty());
            BigDecimal importQty = nvl(movement == null ? null : movement.getImportQty());
            BigDecimal exportQty = nvl(movement == null ? null : movement.getExportQty());
            BigDecimal fixedExportQty = nvl(movement == null ? null : movement.getFixedExportQty());
            BigDecimal decreaseQty = exportQty.add(fixedExportQty);
            BigDecimal availableQty = openingQty.add(importQty);
            BigDecimal shortageQty = decreaseQty.subtract(availableQty);
            // Chỉ đọc nhãn/phiếu sau khi dừng vòng tính; không có I/O theo từng bucket.
            throw new BusinessException(String.format(
                    "Không thể rebuild tồn kho tháng %s vì xuất vượt tồn. %s; "
                            + "openingQty=%s, importQty=%s, decreaseQty=%s, availableQty=%s, shortageQty=%s; "
                            + "các phiếu giảm trong tháng: %s; nguyên nhân kỹ thuật: %s",
                    monthDate,
                    describeShortage(context, shortageKey, items),
                    openingQty.stripTrailingZeros().toPlainString(),
                    importQty.stripTrailingZeros().toPlainString(),
                    decreaseQty.stripTrailingZeros().toPlainString(),
                    availableQty.stripTrailingZeros().toPlainString(),
                    shortageQty.stripTrailingZeros().toPlainString(),
                    describeDecreaseDocuments(cid, shortageKey, fromDate, toDate),
                    valuationFailure.getMessage()));
        }

        int invalidatedMonths = summaryRepo.invalidateClosedMonthsAfter(
                cid, monthDate, now, context.getRequester()
        );
        saveSummaryBatch(saveList);
        // Giá phiếu xuất và checkpoint được ghi trong cùng transaction của tháng.
        repriceAverageGi(context, monthDate, fromDate, toDate, revaluedItems, items);

        log.info(
                "Rebuild WarehouseMonthlySummary done companyId={}, month={}, rows={}, invalidatedFutureMonths={}",
                cid,
                monthDate,
                keys.size(),
                invalidatedMonths
        );
    }

    protected List<WarehouseMonthlySummaryRecord> calculateBalance(
            RequestContext context,
            WarehouseMonthlySummaryRequest request
    ) {
        Long cid = context.getCompanyId();

        LocalDate fromDate = request.getFromDate();
        LocalDate toDate = request.getToDate();

        YearMonth fromMonth = YearMonth.from(fromDate);
        LocalDate baseMonthDate = fromMonth.minusMonths(1).atDay(1);

        Instant openingFrom = fromMonth.atDay(1)
                .atStartOfDay(DateUtils.DEFAULT_ZONE_ID)
                .toInstant();

        Instant openingTo = fromDate
                .atStartOfDay(DateUtils.DEFAULT_ZONE_ID)
                .toInstant();

        Instant periodFrom = fromDate
                .atStartOfDay(DateUtils.DEFAULT_ZONE_ID)
                .toInstant();

        Instant periodTo = toDate.plusDays(1)
                .atStartOfDay(DateUtils.DEFAULT_ZONE_ID)
                .toInstant();

        Map<WarehouseSummaryKey, WarehouseMonthlySummary> baseMap =
                toSummaryMap(summaryRepo.findClosedByCompanyIdAndMonthDate(cid, baseMonthDate));

        // Hai khoảng ngày dùng chung cấu hình MD, không nạp lại theo lượng/tiền hoặc từng bucket.
        String catalog = catalogJson(movementItems(context, openingFrom, periodTo));
        Map<WarehouseSummaryKey, WarehouseMonthlySummaryDTO> openingMap =
                loadMovement(cid, openingFrom, openingTo, catalog);

        Map<WarehouseSummaryKey, WarehouseMonthlySummaryDTO> periodMap =
                loadMovement(cid, periodFrom, periodTo, catalog);

        Set<WarehouseSummaryKey> keys = new HashSet<>();
        keys.addAll(baseMap.keySet());
        keys.addAll(openingMap.keySet());
        keys.addAll(periodMap.keySet());

        return keys.stream()
                .map(key -> buildBalance(
                        cid,
                        fromDate.withDayOfMonth(1),
                        fromDate,
                        toDate,
                        key,
                        baseMap.get(key),
                        openingMap.getOrDefault(key, new WarehouseMonthlySummaryDTO()),
                        periodMap.getOrDefault(key, new WarehouseMonthlySummaryDTO())
                ))
                .toList();
    }

    private Map<Long, ItemDTO> movementItems(RequestContext context, Instant from, Instant to) {
        Set<Long> itemIds = new HashSet<>(summaryRepo.findMovementItemIds(context.getCompanyId(), from, to));
        Map<Long, ItemDTO> items = mdCatalog.itemsByIds(context, itemIds);
        // Thiếu cấu hình giá không được làm mất movement qua INNER JOIN rồi chốt nhầm số dư.
        if (!items.keySet().containsAll(itemIds)) {
            throw new BusinessException(ValidationCode.request_invalid);
        }
        return items;
    }

    private String catalogJson(Map<Long, ItemDTO> items) {
        try {
            return objectMapper.writeValueAsString(mdCatalog.itemConfigurations(items.values()));
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Cannot serialize MD valuation configuration", exception);
        }
    }

    private Map<WarehouseSummaryKey, WarehouseMonthlySummaryDTO> loadMovement(
            Long cid,
            Instant from,
            Instant to,
            String catalog
    ) {
        Map<WarehouseSummaryKey, WarehouseMonthlySummaryDTO> result = new HashMap<>();

        try (Stream<WarehouseMonthlyQtyProjection> qtyStream = summaryRepo.sumQtyByMonth(cid, from, to, catalog)) {
            qtyStream.forEach(p -> {
                WarehouseSummaryKey key = WarehouseSummaryKey.from(p);
                WarehouseMonthlySummaryDTO dto = getOrCreate(result, key);

                fillKey(dto, key);

                dto.setLocationType(p.getLocationType());
                dto.setUnit(p.getUnit());
                dto.setImportQty(nvl(p.getImportQty()));
                dto.setExportQty(nvl(p.getExportQty()));
                dto.setFixedExportQty(nvl(p.getFixedExportQty()));
            });
        }

        try (Stream<WarehouseMonthlyAmountProjection> amountStream = summaryRepo.sumAmountByMonth(cid, from, to, catalog)) {
            amountStream.forEach(p -> {
                WarehouseSummaryKey key = WarehouseSummaryKey.from(p);
                WarehouseMonthlySummaryDTO dto = getOrCreate(result, key);

                fillKey(dto, key);

                dto.setLocationType(p.getLocationType());
                dto.setUnit(p.getUnit());
                dto.setImportAmount(nvl(p.getImportAmount()));
                dto.setExportAmount(nvl(p.getExportAmount()));
                dto.setFixedExportAmount(nvl(p.getFixedExportAmount()));
            });
        }

        return result;
    }

    private WarehouseMonthlySummaryDTO getOrCreate(
            Map<WarehouseSummaryKey, WarehouseMonthlySummaryDTO> map,
            WarehouseSummaryKey key
    ) {
        return map.computeIfAbsent(key, k -> new WarehouseMonthlySummaryDTO());
    }

    private void fillKey(
            WarehouseMonthlySummaryDTO dto,
            WarehouseSummaryKey key
    ) {
        dto.setSiteId(key.siteId());
        dto.setWarehouseId(key.warehouseId());
        dto.setLocationType(key.locationType());
        dto.setLocationId(key.locationId());
        dto.setItemId(key.itemId());
    }

    private WarehouseMonthlySummaryRecord buildBalance(
            Long cid,
            LocalDate monthDate,
            LocalDate fromDate,
            LocalDate toDate,
            WarehouseSummaryKey key,
            WarehouseMonthlySummary base,
            WarehouseMonthlySummaryDTO opening,
            WarehouseMonthlySummaryDTO period
    ) {
        BigDecimal openingQty = nvl(base == null ? null : base.getClosingQty())
                .add(nvl(opening.getImportQty()))
                .subtract(nvl(opening.getExportQty()).add(nvl(opening.getFixedExportQty())));

        BigDecimal openingAmount = nvl(base == null ? null : base.getClosingAmount())
                .add(nvl(opening.getImportAmount()))
                .subtract(nvl(opening.getExportAmount()).add(nvl(opening.getFixedExportAmount())));

        BigDecimal importQty = nvl(period.getImportQty());
        BigDecimal exportQty = nvl(period.getExportQty());
        BigDecimal fixedExportQty = nvl(period.getFixedExportQty());

        BigDecimal importAmount = nvl(period.getImportAmount());
        // CALCULATE_BALANCE chỉ đọc giá trị giao dịch đã được chốt; không định giá lại
        // một đoạn con của tháng vì sẽ làm sai WAC tháng đã ghi trên phiếu xuất.
        BigDecimal exportAmount = nvl(period.getExportAmount()).add(nvl(period.getFixedExportAmount()));
        BigDecimal closingQty = openingQty.add(importQty).subtract(exportQty).subtract(fixedExportQty);
        BigDecimal closingAmount = openingAmount.add(importAmount).subtract(exportAmount);
        if (closingQty.signum() < 0 || (closingQty.signum() > 0 && closingAmount.signum() < 0)) {
            throw new BusinessException("Dữ liệu báo cáo âm tại bucket " + key
                    + ": closingQty=" + closingQty + ", closingAmount=" + closingAmount);
        }
        if (closingQty.signum() == 0) {
            closingAmount = BigDecimal.ZERO;
        }
        BigDecimal closingAverageCost = closingQty.signum() == 0
                ? BigDecimal.ZERO
                : closingAmount.divide(closingQty, MathContext.DECIMAL128);

        return new WarehouseMonthlySummaryRecord(
                cid,
                monthDate,
                fromDate,
                toDate,
                key.siteId(),
                key.warehouseId(),
                key.locationType(),
                key.locationId(),
                key.itemId(),
                resolveUnit(period, opening, base),

                openingQty,
                openingAmount,

                importQty,
                importAmount,

                exportQty.add(fixedExportQty),
                exportAmount,

                closingQty,
                closingAmount,

                closingAverageCost
        );
    }

    private Map<WarehouseSummaryKey, WarehouseMonthlySummary> toSummaryMap(
            Stream<WarehouseMonthlySummary> stream
    ) {
        try (stream) {
            return stream.collect(Collectors.toMap(
                    WarehouseSummaryKey::from,
                    Function.identity(),
                    (a, b) -> a
            ));
        }
    }

    /** Giai đoạn 2: query nhãn danh mục cũ.
    private String describeShortage(
            Long companyId,
            WarehouseSummaryKey key,
            Instant fromDate,
            Instant toDate
    ) {
        // LinkedHashMap cho phép locationType/locationId là null; Map.of sẽ ném NPE.
        Map<String, Object> descriptionParams = new LinkedHashMap<>();
        descriptionParams.put("companyId", companyId);
        descriptionParams.put("siteId", key.siteId());
        descriptionParams.put("warehouseId", key.warehouseId());
        descriptionParams.put("itemId", key.itemId());
        descriptionParams.put("locationType", key.locationType());
        descriptionParams.put("locationId", key.locationId());
        String description = jdbcTemplate.query("""
                SELECT CONCAT(
                    'site=', COALESCE(s.code, CAST(:siteId AS text)), ' (', COALESCE(s.name, 'unknown'), ')',
                    ', warehouse=', COALESCE(w.code, CAST(:warehouseId AS text)), ' (', COALESCE(w.name, 'unknown'), ')',
                    ', item=', COALESCE(i.code, CAST(:itemId AS text)), ' (', COALESCE(i.name, 'unknown'), ')',
                    ', locationType=', CAST(:locationType AS text),
                    ', locationId=', COALESCE(CAST(:locationId AS text), 'null')
                )
                FROM (SELECT 1) one
                LEFT JOIN scm_inv_service.site s
                  ON s.company_id = :companyId AND s.id = :siteId
                LEFT JOIN scm_inv_service.warehouse w
                  ON w.company_id = :companyId AND w.id = :warehouseId
                LEFT JOIN scm_inv_service.item i
                  ON i.company_id = :companyId AND i.id = :itemId
                """, descriptionParams, resultSet -> resultSet.next() ? resultSet.getString(1) : "siteId=" + key.siteId()
        );
        return description == null ? "siteId=" + key.siteId()
                + ", warehouseId=" + key.warehouseId() + ", itemId=" + key.itemId() : description;
    }

    */

    /** Chỉ đọc nhãn MD khi lỗi, tái dùng Item đã nạp cho phép tính giá. */
    private String describeShortage(RequestContext context, WarehouseSummaryKey key, Map<Long, ItemDTO> items) {
        boolean resolvedItem = items.containsKey(key.itemId());
        MdInventoryCatalog.CatalogReferences references = mdCatalog.references(context,
                List.<Object[]>of(new Object[]{resolvedItem ? null : key.itemId(), key.siteId(), key.warehouseId(), null}));
        SiteDTO site = key.siteId() == null ? null : references.getSites().get(key.siteId());
        WarehouseDTO warehouse = key.warehouseId() == null ? null : references.getWarehouses().get(key.warehouseId());
        ItemDTO item = resolvedItem ? items.get(key.itemId()) : references.getItems().get(key.itemId());
        return "site=" + Objects.toString(site == null ? null : site.getCode(), String.valueOf(key.siteId()))
                + " (" + Objects.toString(site == null ? null : site.getName(), "unknown") + ")"
                + ", warehouse=" + Objects.toString(warehouse == null ? null : warehouse.getCode(),
                        String.valueOf(key.warehouseId()))
                + " (" + Objects.toString(warehouse == null ? null : warehouse.getName(), "unknown") + ")"
                + ", item=" + Objects.toString(item == null ? null : item.getCode(), String.valueOf(key.itemId()))
                + " (" + Objects.toString(item == null ? null : item.getName(), "unknown") + ")"
                + ", locationType=" + key.locationType() + ", locationId=" + key.locationId();
    }

    private String describeDecreaseDocuments(
            Long companyId,
            WarehouseSummaryKey key,
            Instant fromDate,
            Instant toDate
    ) {
        // Truy vấn các history DECREASE trong đúng tháng và đúng stock key gây thiếu tồn.
        // location_id dùng IS NOT DISTINCT FROM để xử lý chính xác cả trường hợp NULL.
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("companyId", companyId);
        params.put("siteId", key.siteId());
        params.put("warehouseId", key.warehouseId());
        params.put("itemId", key.itemId());
        params.put("locationType", key.locationType());
        params.put("locationId", key.locationId());
        params.put("fromDate", Timestamp.from(fromDate));
        params.put("toDate", Timestamp.from(toDate));
        String documents = jdbcTemplate.query("""
                SELECT COALESCE(
                    STRING_AGG(
                        FORMAT('%s [headerId=%s, historyId=%s, transDate=%s, qty=%s]',
                               ih.code, ih.id, h.id,
                               TO_CHAR(ih.trans_date AT TIME ZONE 'Asia/Ho_Chi_Minh', 'YYYY-MM-DD HH24:MI'),
                               ABS(COALESCE(h.quantity, 0))),
                        ', ' ORDER BY ih.trans_date, ih.code, h.id),
                    'none')
                FROM scm_inv_service.item_warehouse_history h
                JOIN scm_inv_service.inv_header ih
                  ON ih.company_id = h.company_id AND ih.id = h.inv_header_id
                WHERE h.company_id = :companyId
                  AND h.site_id = :siteId
                  AND h.warehouse_id = :warehouseId
                  AND h.item_id = :itemId
                  AND COALESCE(NULLIF(LOWER(h.location_type), ''),
                               CASE WHEN h.location_id IS NULL THEN 'warehouse' ELSE 'location' END)
                      = :locationType
                  AND h.location_id IS NOT DISTINCT FROM :locationId
                  AND h.trans_date >= :fromDate
                  AND h.trans_date < :toDate
                  AND h.command = 'DECREASE'
                  AND h.status = 1
                  AND ih.status = 1
                """, params, resultSet -> resultSet.next() ? resultSet.getString(1) : "none"
        );
        return documents == null ? "none" : documents;
    }

    private String resolveUnit(
            WarehouseMonthlySummaryDTO period,
            WarehouseMonthlySummaryDTO opening,
            WarehouseMonthlySummary base
    ) {
        if (period != null && period.getUnit() != null) {
            return period.getUnit();
        }

        if (opening != null && opening.getUnit() != null) {
            return opening.getUnit();
        }

        return base == null ? null : base.getUnit();
    }

    private void validateAction(
            WarehouseMonthlySummaryRequest request
    ) {
        if (request == null) {
            throw new BusinessException("Request is required");
        }

        ApplicationConstants.WarehouseMonthlySummaryAction action = request.getActionEnum();

        switch (action) {
            case REBUILD_MONTH -> {
                if (request.getYear() == null || request.getMonth() == null) {
                    throw new BusinessException("year/month is required");
                }

                if (request.getMonth() < 1 || request.getMonth() > 12) {
                    throw new BusinessException("month must be between 1 and 12");
                }
            }

            case REBUILD_RANGE -> {
                if (request.getFromDate() == null || request.getToDate() == null) {
                    throw new BusinessException("fromDate/toDate is required");
                }
                if (request.getFromDate().isAfter(request.getToDate())) {
                    throw new BusinessException("fromDate must not be after toDate");
                }
            }

            case CALCULATE_BALANCE -> {
                if (request.getFromDate() == null || request.getToDate() == null) {
                    throw new BusinessException("fromDate/toDate is required");
                }

                if (request.getFromDate().isAfter(request.getToDate())) {
                    throw new BusinessException("fromDate must not be after toDate");
                }
            }
        }
    }

    private BigDecimal nvl(BigDecimal value) {
        return value == null ? BigDecimal.ZERO : value;
    }

    public record WarehouseSummaryKey(
            Long companyId,
            Long siteId,
            Long warehouseId,
            String locationType,
            Long locationId,
            Long itemId
    ) {

        public static WarehouseSummaryKey of(
                Long companyId,
                Long siteId,
                Long warehouseId,
                String locationType,
                Long locationId,
                Long itemId
        ) {
            return new WarehouseSummaryKey(
                    companyId,
                    siteId,
                    warehouseId,
                    locationId == null ? "warehouse" : normalizeLocationType(locationType),
                    locationId,
                    itemId
            );
        }

        public static WarehouseSummaryKey from(WarehouseMonthlySummary s) {
            return of(
                    s.getCompanyId(),
                    s.getSiteId(),
                    s.getWarehouseId(),
                    s.getLocationType(),
                    s.getLocationId(),
                    s.getItemId()
            );
        }

        public static WarehouseSummaryKey from(WarehouseMonthlyQtyProjection p) {
            return of(
                    p.getCompanyId(),
                    p.getSiteId(),
                    p.getWarehouseId(),
                    p.getLocationType(),
                    p.getLocationId(),
                    p.getItemId()
            );
        }

        public static WarehouseSummaryKey from(WarehouseMonthlyAmountProjection p) {
            return of(
                    p.getCompanyId(),
                    p.getSiteId(),
                    p.getWarehouseId(),
                    p.getLocationType(),
                    p.getLocationId(),
                    p.getItemId()
            );
        }

        private static String normalizeLocationType(String locationType) {
            return locationType == null || locationType.isBlank()
                    ? "location"
                    : locationType.toLowerCase(Locale.ROOT);
        }
    }

    private void saveSummaryBatch(List<WarehouseMonthlySummary> entities) {
        if (entities.isEmpty()) {
            return;
        }
        summaryRepo.saveAll(entities);
        summaryRepo.flush();
        entityManager.clear();
        entities.clear();
    }

    /** Giai đoạn 2: định giá với danh mục cũ, giữ để đối chiếu các câu UPDATE.
    private void repriceAverageGi(
            RequestContext context,
            LocalDate monthDate,
            Instant fromDate,
            Instant toDate,
            Set<Long> revaluedItems
    ) {
        Map<String, Object> parameters = Map.of(
                "companyId", context.getCompanyId(),
                "monthDate", monthDate,
                "fromDate", Timestamp.from(fromDate),
                "toDate", Timestamp.from(toDate),
                "requester", context.getRequester(),
                "revaluedItems", InventoryResyncScope.bindIds(revaluedItems)
        );

        // Set-based SQL: không kéo hàng triệu lot_transaction về JVM.
        int updatedLots = jdbcTemplate.update("""
                UPDATE scm_inv_service.lot_transaction lt
                SET unit_cost = CASE
                        WHEN s.opening_qty + s.import_qty = 0 THEN 0
                        ELSE (s.opening_amount + s.import_amount) / (s.opening_qty + s.import_qty)
                    END,
                    unit_cost_at_time = CASE
                        WHEN s.opening_qty + s.import_qty = 0 THEN 0
                        ELSE (s.opening_amount + s.import_amount) / (s.opening_qty + s.import_qty)
                    END,
                    update_by = :requester,
                    modified_date = NOW(),
                    version = COALESCE(lt.version, 0) + 1
                FROM scm_inv_service.inv_transaction it,
                     scm_inv_service.inv_header ih,
                     scm_inv_service.item item,
                     scm_inv_service.warehouse_monthly_summary s
                WHERE lt.company_id = :companyId
                  AND lt.status <> 0
                  AND it.company_id = lt.company_id AND it.id = lt.inv_transaction_id AND it.status <> 0
                  AND ih.company_id = lt.company_id AND ih.id = it.inv_header_id AND ih.status = 1
                  AND item.company_id = lt.company_id AND item.id = lt.item_id
                  AND UPPER(item.pricing_method) = 'MOVING_AVERAGE'
                  AND NOT (item.id=ANY(CAST(:revaluedItems AS bigint[])))
                  AND ih.transaction = 'GI'
                  AND COALESCE(UPPER(ih.trans_type), '') <> 'GI-RET'
                  AND COALESCE(ih.ref_type, '') <> 'DOCUMENT-CANCEL'
                  AND ih.trans_date >= :fromDate AND ih.trans_date < :toDate
                  AND s.company_id = lt.company_id AND s.month_date = :monthDate
                  AND s.site_id = lt.site_id AND s.warehouse_id = lt.warehouse_id
                  AND s.location_id IS NOT DISTINCT FROM lt.location_id
                  AND s.location_type = COALESCE(NULLIF(LOWER(lt.location_type), ''),
                        CASE WHEN lt.location_id IS NULL THEN 'warehouse' ELSE 'location' END)
                  AND s.item_id = lt.item_id
                """, parameters);
        if (updatedLots == 0) {
            return;
        }

        jdbcTemplate.update("""
                UPDATE scm_inv_service.lot_history lh
                SET unit_cost = lt.unit_cost,
                    total_amount = ABS(COALESCE(lt.quantity, 0)) * COALESCE(lt.unit_cost, 0),
                    update_by = :requester,
                    modified_date = NOW(),
                    version = COALESCE(lh.version, 0) + 1
                FROM scm_inv_service.lot_transaction lt,
                     scm_inv_service.inv_transaction it,
                     scm_inv_service.inv_header ih,
                     scm_inv_service.item item
                WHERE lh.company_id = :companyId AND lh.status <> 0 AND lh.action = 'GI'
                  AND lt.company_id = lh.company_id AND lt.id = lh.inv_transaction_id
                  AND it.company_id = lt.company_id AND it.id = lt.inv_transaction_id
                  AND ih.company_id = it.company_id AND ih.id = it.inv_header_id
                  AND item.company_id = lt.company_id AND item.id = lt.item_id
                  AND UPPER(item.pricing_method) = 'MOVING_AVERAGE'
                  AND NOT (item.id=ANY(CAST(:revaluedItems AS bigint[])))
                  AND ih.status = 1 AND ih.transaction = 'GI'
                  AND COALESCE(UPPER(ih.trans_type), '') <> 'GI-RET'
                  AND COALESCE(ih.ref_type, '') <> 'DOCUMENT-CANCEL'
                  AND ih.trans_date >= :fromDate AND ih.trans_date < :toDate
                """, parameters);

        jdbcTemplate.update("""
                UPDATE scm_inv_service.inv_transaction it
                SET total_amount = totals.total_amount,
                    unit_cost = CASE WHEN ABS(COALESCE(it.quantity, 0)) = 0 THEN 0
                                     ELSE totals.total_amount / ABS(it.quantity) END,
                    update_by = :requester,
                    modified_date = NOW(),
                    version = COALESCE(it.version, 0) + 1
                FROM (
                    SELECT lt.inv_transaction_id, SUM(ABS(COALESCE(lt.quantity, 0)) * COALESCE(lt.unit_cost, 0)) total_amount
                    FROM scm_inv_service.lot_transaction lt
                    JOIN scm_inv_service.inv_transaction tx ON tx.company_id = lt.company_id AND tx.id = lt.inv_transaction_id
                    JOIN scm_inv_service.inv_header ih ON ih.company_id = tx.company_id AND ih.id = tx.inv_header_id
                    JOIN scm_inv_service.item item ON item.company_id = lt.company_id AND item.id = lt.item_id
                    WHERE lt.company_id = :companyId AND lt.status <> 0 AND tx.status <> 0
                      AND ih.status = 1 AND ih.transaction = 'GI'
                      AND UPPER(item.pricing_method) = 'MOVING_AVERAGE'
                      AND NOT (item.id=ANY(CAST(:revaluedItems AS bigint[])))
                      AND COALESCE(UPPER(ih.trans_type), '') <> 'GI-RET'
                      AND COALESCE(ih.ref_type, '') <> 'DOCUMENT-CANCEL'
                      AND ih.trans_date >= :fromDate AND ih.trans_date < :toDate
                    GROUP BY lt.inv_transaction_id
                ) totals
                WHERE it.company_id = :companyId AND it.id = totals.inv_transaction_id
                """, parameters);

        jdbcTemplate.update("""
                UPDATE scm_inv_service.inv_accounting ia
                SET amount = it.total_amount,
                    update_by = :requester,
                    modified_date = NOW(),
                    version = COALESCE(ia.version, 0) + 1
                FROM scm_inv_service.inv_transaction it
                JOIN scm_inv_service.inv_header ih ON ih.company_id = it.company_id AND ih.id = it.inv_header_id
                JOIN scm_inv_service.item item ON item.company_id = it.company_id AND item.id = it.item_id
                WHERE ia.company_id = :companyId AND ia.status <> 0
                  AND ia.inv_transaction_id = it.id
                  AND ih.status = 1 AND ih.transaction = 'GI'
                  AND UPPER(item.pricing_method) = 'MOVING_AVERAGE'
                  AND NOT (item.id=ANY(CAST(:revaluedItems AS bigint[])))
                  AND COALESCE(UPPER(ih.trans_type), '') <> 'GI-RET'
                  AND COALESCE(ih.ref_type, '') <> 'DOCUMENT-CANCEL'
                  AND ih.trans_date >= :fromDate AND ih.trans_date < :toDate
                """, parameters);

        jdbcTemplate.update("""
                UPDATE scm_inv_service.inv_header ih
                SET total_amount = totals.total_amount,
                    update_by = :requester,
                    modified_date = NOW(),
                    version = COALESCE(ih.version, 0) + 1
                FROM (
                    SELECT it.inv_header_id, SUM(COALESCE(it.total_amount, 0)) total_amount
                    FROM scm_inv_service.inv_transaction it
                    JOIN scm_inv_service.inv_header h ON h.company_id = it.company_id AND h.id = it.inv_header_id
                    WHERE it.company_id = :companyId AND it.status <> 0
                      AND h.status = 1 AND h.transaction = 'GI'
                      AND COALESCE(UPPER(h.trans_type), '') <> 'GI-RET'
                      AND COALESCE(h.ref_type, '') <> 'DOCUMENT-CANCEL'
                      AND h.trans_date >= :fromDate AND h.trans_date < :toDate
                    GROUP BY it.inv_header_id
                ) totals
                WHERE ih.company_id = :companyId AND ih.id = totals.inv_header_id
                """, parameters);

        log.info("Repriced AVERAGE GI set-based companyId={}, month={}, lotRows={}",
                context.getCompanyId(), monthDate, updatedLots);
    }
    */

    private void repriceAverageGi(
            RequestContext context,
            LocalDate monthDate,
            Instant fromDate,
            Instant toDate,
            Set<Long> revaluedItems,
            Map<Long, ItemDTO> items
    ) {
        Set<Long> movingAverageItems = items.values().stream()
                .filter(item -> "MOVING_AVERAGE".equalsIgnoreCase(item.getPricingMethod()))
                .map(ItemDTO::getId).collect(Collectors.toSet());
        if (movingAverageItems.isEmpty()) {
            return;
        }
        Map<String, Object> parameters = Map.of(
                "companyId", context.getCompanyId(),
                "monthDate", monthDate,
                "fromDate", Timestamp.from(fromDate),
                "toDate", Timestamp.from(toDate),
                "requester", context.getRequester(),
                "revaluedItems", InventoryResyncScope.bindIds(revaluedItems),
                "movingAverageItems", InventoryResyncScope.bindIds(movingAverageItems)
        );

        // Set-based SQL: không kéo hàng triệu lot_transaction về JVM.
        int updatedLots = jdbcTemplate.update("""
                UPDATE scm_inv_service.lot_transaction lt
                SET unit_cost = CASE
                        WHEN s.opening_qty + s.import_qty = 0 THEN 0
                        ELSE (s.opening_amount + s.import_amount) / (s.opening_qty + s.import_qty)
                    END,
                    unit_cost_at_time = CASE
                        WHEN s.opening_qty + s.import_qty = 0 THEN 0
                        ELSE (s.opening_amount + s.import_amount) / (s.opening_qty + s.import_qty)
                    END,
                    update_by = :requester,
                    modified_date = NOW(),
                    version = COALESCE(lt.version, 0) + 1
                FROM scm_inv_service.inv_transaction it,
                     scm_inv_service.inv_header ih,
                     scm_inv_service.warehouse_monthly_summary s
                WHERE lt.company_id = :companyId
                  AND lt.status <> 0
                  AND it.company_id = lt.company_id AND it.id = lt.inv_transaction_id AND it.status <> 0
                  AND ih.company_id = lt.company_id AND ih.id = it.inv_header_id AND ih.status = 1
                  AND lt.item_id = ANY(CAST(:movingAverageItems AS bigint[]))
                  AND NOT (lt.item_id=ANY(CAST(:revaluedItems AS bigint[])))
                  AND ih.transaction = 'GI'
                  AND COALESCE(UPPER(ih.trans_type), '') <> 'GI-RET'
                  AND COALESCE(ih.ref_type, '') <> 'DOCUMENT-CANCEL'
                  AND ih.trans_date >= :fromDate AND ih.trans_date < :toDate
                  AND s.company_id = lt.company_id AND s.month_date = :monthDate
                  AND s.site_id = lt.site_id AND s.warehouse_id = lt.warehouse_id
                  AND s.location_id IS NOT DISTINCT FROM lt.location_id
                  AND s.location_type = COALESCE(NULLIF(LOWER(lt.location_type), ''),
                        CASE WHEN lt.location_id IS NULL THEN 'warehouse' ELSE 'location' END)
                  AND s.item_id = lt.item_id
                """, parameters);
        if (updatedLots == 0) {
            return;
        }

        jdbcTemplate.update("""
                UPDATE scm_inv_service.lot_history lh
                SET unit_cost = lt.unit_cost,
                    total_amount = ABS(COALESCE(lt.quantity, 0)) * COALESCE(lt.unit_cost, 0),
                    update_by = :requester,
                    modified_date = NOW(),
                    version = COALESCE(lh.version, 0) + 1
                FROM scm_inv_service.lot_transaction lt,
                     scm_inv_service.inv_transaction it,
                     scm_inv_service.inv_header ih
                WHERE lh.company_id = :companyId AND lh.status <> 0 AND lh.action = 'GI'
                  AND lt.company_id = lh.company_id AND lt.id = lh.inv_transaction_id
                  AND it.company_id = lt.company_id AND it.id = lt.inv_transaction_id
                  AND ih.company_id = it.company_id AND ih.id = it.inv_header_id
                  AND lt.item_id = ANY(CAST(:movingAverageItems AS bigint[]))
                  AND NOT (lt.item_id=ANY(CAST(:revaluedItems AS bigint[])))
                  AND ih.status = 1 AND ih.transaction = 'GI'
                  AND COALESCE(UPPER(ih.trans_type), '') <> 'GI-RET'
                  AND COALESCE(ih.ref_type, '') <> 'DOCUMENT-CANCEL'
                  AND ih.trans_date >= :fromDate AND ih.trans_date < :toDate
                """, parameters);

        jdbcTemplate.update("""
                UPDATE scm_inv_service.inv_transaction it
                SET total_amount = totals.total_amount,
                    unit_cost = CASE WHEN ABS(COALESCE(it.quantity, 0)) = 0 THEN 0
                                     ELSE totals.total_amount / ABS(it.quantity) END,
                    update_by = :requester,
                    modified_date = NOW(),
                    version = COALESCE(it.version, 0) + 1
                FROM (
                    SELECT lt.inv_transaction_id, SUM(ABS(COALESCE(lt.quantity, 0)) * COALESCE(lt.unit_cost, 0)) total_amount
                    FROM scm_inv_service.lot_transaction lt
                    JOIN scm_inv_service.inv_transaction tx ON tx.company_id = lt.company_id AND tx.id = lt.inv_transaction_id
                    JOIN scm_inv_service.inv_header ih ON ih.company_id = tx.company_id AND ih.id = tx.inv_header_id
                    WHERE lt.company_id = :companyId AND lt.status <> 0 AND tx.status <> 0
                      AND ih.status = 1 AND ih.transaction = 'GI'
                      AND lt.item_id = ANY(CAST(:movingAverageItems AS bigint[]))
                      AND NOT (lt.item_id=ANY(CAST(:revaluedItems AS bigint[])))
                      AND COALESCE(UPPER(ih.trans_type), '') <> 'GI-RET'
                      AND COALESCE(ih.ref_type, '') <> 'DOCUMENT-CANCEL'
                      AND ih.trans_date >= :fromDate AND ih.trans_date < :toDate
                    GROUP BY lt.inv_transaction_id
                ) totals
                WHERE it.company_id = :companyId AND it.id = totals.inv_transaction_id
                """, parameters);

        jdbcTemplate.update("""
                UPDATE scm_inv_service.inv_accounting ia
                SET amount = it.total_amount,
                    update_by = :requester,
                    modified_date = NOW(),
                    version = COALESCE(ia.version, 0) + 1
                FROM scm_inv_service.inv_transaction it
                JOIN scm_inv_service.inv_header ih ON ih.company_id = it.company_id AND ih.id = it.inv_header_id
                WHERE ia.company_id = :companyId AND ia.status <> 0
                  AND ia.inv_transaction_id = it.id
                  AND ih.status = 1 AND ih.transaction = 'GI'
                  AND it.item_id = ANY(CAST(:movingAverageItems AS bigint[]))
                  AND NOT (it.item_id=ANY(CAST(:revaluedItems AS bigint[])))
                  AND COALESCE(UPPER(ih.trans_type), '') <> 'GI-RET'
                  AND COALESCE(ih.ref_type, '') <> 'DOCUMENT-CANCEL'
                  AND ih.trans_date >= :fromDate AND ih.trans_date < :toDate
                """, parameters);

        jdbcTemplate.update("""
                UPDATE scm_inv_service.inv_header ih
                SET total_amount = totals.total_amount,
                    update_by = :requester,
                    modified_date = NOW(),
                    version = COALESCE(ih.version, 0) + 1
                FROM (
                    SELECT it.inv_header_id, SUM(COALESCE(it.total_amount, 0)) total_amount
                    FROM scm_inv_service.inv_transaction it
                    JOIN scm_inv_service.inv_header h ON h.company_id = it.company_id AND h.id = it.inv_header_id
                    WHERE it.company_id = :companyId AND it.status <> 0
                      AND h.status = 1 AND h.transaction = 'GI'
                      AND COALESCE(UPPER(h.trans_type), '') <> 'GI-RET'
                      AND COALESCE(h.ref_type, '') <> 'DOCUMENT-CANCEL'
                      AND h.trans_date >= :fromDate AND h.trans_date < :toDate
                    GROUP BY it.inv_header_id
                ) totals
                WHERE ih.company_id = :companyId AND ih.id = totals.inv_header_id
                """, parameters);

        log.info("Repriced AVERAGE GI set-based companyId={}, month={}, lotRows={}",
                context.getCompanyId(), monthDate, updatedLots);
    }
}
