package com.xdp.inv.service.summary;

import com.xdp.inv.dto.record.WarehouseMonthlySummaryRecord;
import com.xdp.inv.dto.report.projection.WarehouseMonthlyAmountProjection;
import com.xdp.inv.dto.report.projection.WarehouseMonthlyQtyProjection;
import com.xdp.inv.dto.request.WarehouseMonthlySummaryRequest;
import com.xdp.inv.model.WarehouseMonthlySummary;
import com.xdp.inv.repository.WarehouseMonthlySummaryRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.WarehouseMonthlySummaryDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.DateUtils;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.ObjectUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

@Service
@RequiredArgsConstructor
@Slf4j
public class WarehouseMonthlySummaryService {

    private static final BigDecimal BALANCE_TOLERANCE = new BigDecimal("0.000001");

    private static final int AVERAGE_COST_SCALE = 6;

    private final WarehouseMonthlySummaryRepo summaryRepo;

    @Transactional
    public Object execute(
            RequestContext context,
            WarehouseMonthlySummaryRequest request
    ) {
        validateAction(request);

        return switch (request.getActionEnum()) {
            case REBUILD_MONTH -> executeRebuild(context, request);
            case CALCULATE_BALANCE -> executeCalculate(context, request);
        };
    }

    public Object executeRebuild(
            RequestContext context,
            WarehouseMonthlySummaryRequest request
    ) {
        rebuildMonth(context, request);
        return Map.of("success", true);
    }

    public List<WarehouseMonthlySummaryRecord> executeCalculate(
            RequestContext context,
            WarehouseMonthlySummaryRequest request
    ) {
        return calculateBalance(context, request);
    }

    protected void rebuildMonth(
            RequestContext context,
            WarehouseMonthlySummaryRequest request
    ) {
        Long cid = context.getCompanyId();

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

        Map<WarehouseSummaryKey, WarehouseMonthlySummaryDTO> movementMap =
                loadMovement(cid, fromDate, toDate);

        Set<WarehouseSummaryKey> keys = new HashSet<>();
        keys.addAll(prevMap.keySet());
        keys.addAll(currentMap.keySet());
        keys.addAll(movementMap.keySet());

        List<WarehouseMonthlySummary> saveList = new ArrayList<>();
        Instant now = Instant.now();

        for (WarehouseSummaryKey key : keys) {
            WarehouseMonthlySummary prev = prevMap.get(key);
            WarehouseMonthlySummaryDTO movement = movementMap.get(key);

            BigDecimal openingQty = nvl(prev == null ? null : prev.getClosingQty());
            BigDecimal openingAmount = nvl(prev == null ? null : prev.getClosingAmount());

            BigDecimal importQty = nvl(movement == null ? null : movement.getImportQty());
            BigDecimal exportQty = nvl(movement == null ? null : movement.getExportQty());

            BigDecimal importAmount = nvl(movement == null ? null : movement.getImportAmount());
            BigDecimal exportAmount = nvl(movement == null ? null : movement.getExportAmount());

            BigDecimal closingQty = openingQty
                    .add(importQty)
                    .subtract(exportQty);

            BigDecimal closingAmount = openingAmount
                    .add(importAmount)
                    .subtract(exportAmount);

            closingAmount = validateAndNormalizeClosingBalance(key, closingQty, closingAmount, monthDate);

            WarehouseMonthlySummary entity = currentMap.computeIfAbsent(
                    key,
                    k -> WarehouseMonthlySummary.builder()
                            .companyId(cid)
                            .monthDate(monthDate)
                            .siteId(k.siteId())
                            .warehouseId(k.warehouseId())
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
            entity.setLocationType(movement != null ? movement.getLocationType() : (prev != null ? prev.getLocationType() : null));

            entity.setOpeningQty(openingQty);
            entity.setOpeningAmount(openingAmount);

            entity.setImportQty(importQty);
            entity.setImportAmount(importAmount);

            entity.setExportQty(exportQty);
            entity.setExportAmount(exportAmount);

            entity.setClosingQty(closingQty);
            entity.setClosingAmount(closingAmount);
            entity.setAverageCost(calcAverageCost(closingAmount, closingQty));

            entity.setClosed(true);
            entity.setClosedDate(now);

            entity.setUpdateBy(context.getRequester());
            entity.setModifiedDate(now);
            entity.setCreateBy(context.getRequester());
            entity.setCreateDate(now);
            entity.setStatus(ApplicationConstants.STATUS_ACTIVE);

            saveList.add(entity);
        }

        int invalidatedMonths = summaryRepo.invalidateClosedMonthsAfter(
                cid, monthDate, now, context.getRequester()
        );
        summaryRepo.saveAll(saveList);

        log.info(
                "Rebuild WarehouseMonthlySummary done companyId={}, month={}, rows={}, invalidatedFutureMonths={}",
                cid,
                monthDate,
                saveList.size(),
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

        Instant periodTo = toDate
                .plusDays(1)
                .atStartOfDay(DateUtils.DEFAULT_ZONE_ID)
                .toInstant();

        Map<WarehouseSummaryKey, WarehouseMonthlySummary> baseMap =
                toSummaryMap(summaryRepo.findClosedByCompanyIdAndMonthDate(cid, baseMonthDate));

        Map<WarehouseSummaryKey, WarehouseMonthlySummaryDTO> openingMap = loadMovement(cid, openingFrom, openingTo);

        Map<WarehouseSummaryKey, WarehouseMonthlySummaryDTO> periodMap = loadMovement(cid, periodFrom, periodTo);

        Set<WarehouseSummaryKey> keys = new HashSet<>();
        keys.addAll(baseMap.keySet());
        keys.addAll(openingMap.keySet());
        keys.addAll(periodMap.keySet());

        return keys.stream()
                .map(key -> buildBalance(
                        cid,
                        key,
                        baseMap.get(key),
                        openingMap.getOrDefault(key, new WarehouseMonthlySummaryDTO()),
                        periodMap.getOrDefault(key, new WarehouseMonthlySummaryDTO())
                ))
                .toList();
    }

    private Map<WarehouseSummaryKey, WarehouseMonthlySummaryDTO> loadMovement(
            Long cid,
            Instant from,
            Instant to
    ) {
        Map<WarehouseSummaryKey, WarehouseMonthlySummaryDTO> result = new HashMap<>();

        try (Stream<WarehouseMonthlyQtyProjection> qtyStream = summaryRepo.sumQtyByMonth(cid, from, to)) {
            qtyStream.forEach(p -> {
                WarehouseSummaryKey key = WarehouseSummaryKey.from(p);
                WarehouseMonthlySummaryDTO dto = getOrCreate(result, key);

                fillKey(dto, key);

                dto.setSiteCode(p.getSiteCode());
                dto.setWarehouseCode(p.getWarehouseCode());
                dto.setLocationCode(p.getLocationCode());
                dto.setItemCode(p.getItemCode());

                dto.setLocationType(p.getLocationType());
                dto.setUnit(p.getUnit());
                dto.setImportQty(nvl(p.getImportQty()));
                dto.setExportQty(nvl(p.getExportQty()));
            });
        }

        try (Stream<WarehouseMonthlyAmountProjection> amountStream = summaryRepo.sumAmountByMonth(cid, from, to)) {
            amountStream.forEach(p -> {
                WarehouseSummaryKey key = WarehouseSummaryKey.from(p);
                WarehouseMonthlySummaryDTO dto = getOrCreate(result, key);

                fillKey(dto, key);

                dto.setSiteCode(p.getSiteCode());
                dto.setWarehouseCode(p.getWarehouseCode());
                dto.setLocationCode(p.getLocationCode());
                dto.setItemCode(p.getItemCode());

                dto.setLocationType(p.getLocationType());
                dto.setUnit(p.getUnit());
                dto.setImportAmount(nvl(p.getImportAmount()));
                dto.setExportAmount(nvl(p.getExportAmount()));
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
        dto.setLocationId(key.locationId());
        dto.setItemId(key.itemId());
    }

    private WarehouseMonthlySummaryRecord buildBalance(
            Long cid,
            WarehouseSummaryKey key,
            WarehouseMonthlySummary base,
            WarehouseMonthlySummaryDTO opening,
            WarehouseMonthlySummaryDTO period
    ) {
        BigDecimal openingQty = nvl(base == null ? null : base.getClosingQty())
                .add(nvl(opening.getImportQty()))
                .subtract(nvl(opening.getExportQty()));

        BigDecimal openingAmount = nvl(base == null ? null : base.getClosingAmount())
                .add(nvl(opening.getImportAmount()))
                .subtract(nvl(opening.getExportAmount()));

        openingAmount = normalizeResidual(openingQty, openingAmount);

        BigDecimal importQty = nvl(period.getImportQty());
        BigDecimal exportQty = nvl(period.getExportQty());

        BigDecimal importAmount = nvl(period.getImportAmount());
        BigDecimal exportAmount = nvl(period.getExportAmount());

        BigDecimal closingQty = openingQty
                .add(importQty)
                .subtract(exportQty);

        BigDecimal closingAmount = openingAmount
                .add(importAmount)
                .subtract(exportAmount);

        closingAmount = normalizeResidual(closingQty, closingAmount);

        return new WarehouseMonthlySummaryRecord(
                cid,
                firstNonNull(period.getSiteCode(), opening.getSiteCode()),
                firstNonNull(period.getWarehouseCode(), opening.getWarehouseCode()),
                firstNonNull(period.getLocationCode(), opening.getLocationCode()),
                firstNonNull(period.getItemCode(), opening.getItemCode()),
                resolveUnit(period, opening, base),

                openingQty,
                openingAmount,

                importQty,
                importAmount,

                exportQty,
                exportAmount,

                closingQty,
                closingAmount,

                calcAverageCost(closingAmount, closingQty)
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

    private BigDecimal calcAverageCost(
            BigDecimal amount,
            BigDecimal qty
    ) {
        if (qty == null || BigDecimal.ZERO.compareTo(qty) == 0) {
            return BigDecimal.ZERO;
        }

        return nvl(amount).divide(qty, AVERAGE_COST_SCALE, RoundingMode.HALF_UP);
    }

    private BigDecimal validateAndNormalizeClosingBalance(
            WarehouseSummaryKey key,
            BigDecimal closingQty,
            BigDecimal closingAmount,
            LocalDate monthDate
    ) {
        if (closingQty.compareTo(BALANCE_TOLERANCE.negate()) < 0) {
            throw new BusinessException(
                    "Negative closing quantity at month=" + monthDate + ", key=" + key + ", quantity=" + closingQty
            );
        }

        if (closingQty.abs().compareTo(BALANCE_TOLERANCE) <= 0) {
            if (closingAmount.abs().compareTo(BALANCE_TOLERANCE) > 0) {
                throw new BusinessException(
                        "Closing amount remains while quantity is zero at month=" + monthDate
                                + ", key=" + key + ", amount=" + closingAmount
                );
            }
            return BigDecimal.ZERO;
        }

        return closingAmount;
    }

    private BigDecimal normalizeResidual(BigDecimal quantity, BigDecimal amount) {
        if (quantity.abs().compareTo(BALANCE_TOLERANCE) <= 0
                && amount.abs().compareTo(BALANCE_TOLERANCE) <= 0) {
            return BigDecimal.ZERO;
        }
        return amount;
    }

    private BigDecimal nvl(BigDecimal value) {
        return value == null ? BigDecimal.ZERO : value;
    }

    private String firstNonNull(String primary, String fallback) {
        return primary != null ? primary : fallback;
    }

    public record WarehouseSummaryKey(
            Long companyId,
            Long siteId,
            Long warehouseId,
            Long locationId,
            Long itemId
    ) {

        public static WarehouseSummaryKey of(
                Long companyId,
                Long siteId,
                Long warehouseId,
                Long locationId,
                Long itemId
        ) {
            return new WarehouseSummaryKey(
                    companyId,
                    siteId,
                    warehouseId,
                    locationId,
                    itemId
            );
        }

        public static WarehouseSummaryKey from(WarehouseMonthlySummary s) {
            return of(
                    s.getCompanyId(),
                    s.getSiteId(),
                    s.getWarehouseId(),
                    s.getLocationId(),
                    s.getItemId()
            );
        }

        public static WarehouseSummaryKey from(WarehouseMonthlyQtyProjection p) {
            return of(
                    p.getCompanyId(),
                    p.getSiteId(),
                    p.getWarehouseId(),
                    p.getLocationId(),
                    p.getItemId()
            );
        }

        public static WarehouseSummaryKey from(WarehouseMonthlyAmountProjection p) {
            return of(
                    p.getCompanyId(),
                    p.getSiteId(),
                    p.getWarehouseId(),
                    p.getLocationId(),
                    p.getItemId()
                );
            }
        }

}
