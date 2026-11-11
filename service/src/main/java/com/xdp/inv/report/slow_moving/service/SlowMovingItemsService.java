package com.xdp.inv.report.slow_moving.service;

import com.xdp.inv.report.common.ReportScalePolicy;
import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.md.sdk.dto.ItemDTO;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.core.JsonProcessingException;
import java.time.Instant;
import java.util.Set;
import com.xdp.inv.report.common.ReportPaging;
import com.xdp.inv.report.slow_moving.dto.SlowMovingItemsRequest;
import com.xdp.inv.report.slow_moving.dto.SlowMovingItemsResponse;
import com.xdp.inv.report.slow_moving.dto.SlowMovingItemsRow;
import com.xdp.inv.report.slow_moving.repository.SlowMovingItemsRepository;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.DateUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.MathContext;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

// Chậm luân chuyển: checkpoint trước tháng + replay giao dịch theo hàng+unit; bỏ TRANSFER.
// Nhập tiền nguồn, xuất bình quân đang chạy; ADJ-OUT/GI-RET giữ tiền cố định.
// Ví dụ còn 5 cái; GI/GI-SO hợp lệ gần nhất cách ngày báo cáo 45 ngày, ngưỡng=30: chọn hàng này.
// Nếu cách 20 ngày thì không chọn; chưa từng GI/GI-SO và còn tồn thì chọn với NEVER_ISSUED.
// ADJ-OUT/TRANSFER phát sinh hôm qua không thay mốc GI/GI-SO, nên hàng vẫn có thể chậm 45 ngày.
// Chưa xuất cũng được chọn; sort tiền giảm rồi phân trang; lượng 0 chỉ reset giá, không reset tiền.
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class SlowMovingItemsService {

    private static final MathContext AVERAGE_CONTEXT = MathContext.DECIMAL128;

    private final SlowMovingItemsRepository repository;
    private final ReportScalePolicy scalePolicy;
    private final MdInventoryCatalog mdCatalog;
    private final ObjectMapper objectMapper;

    // Chọn checkpoint closed trước tháng, khởi tạo số dư rồi replay movement theo thời gian. Tra GI/GI-SO
    // cuối, giữ hàng còn tồn và đủ ngày chậm/chưa xuất, sort tiền giảm dần rồi paging.
    public SlowMovingItemsResponse search(
            RequestContext context, SlowMovingItemsRequest request, int page, int size) {
        validate(context, request);
        int normalizedPage = ReportPaging.page(page);
        int normalizedSize = ReportPaging.size(size);
        LocalDate toDate = request.getToDate();
        LocalDate reportMonth = toDate.withDayOfMonth(1);
        LocalDate checkpointMonth =
                repository.latestClosedCheckpoint(context.getCompanyId(), reportMonth);
        if (checkpointMonth == null) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode
                            .slow_moving_inventory_report_checkpoint_not_found);
        }
        Instant fromInclusive = DateUtils.toDate(checkpointMonth.plusMonths(1));
        Instant toExclusive = DateUtils.toDate(toDate.plusDays(1));
        Set<Long> itemIds = repository.findItemIds(context.getCompanyId(), checkpointMonth, fromInclusive,
                toExclusive, request.getItemIds());
        Map<Long, ItemDTO> items = mdCatalog.itemsWithExchangesByIds(context, itemIds);
        String catalog;
        try {
            catalog = objectMapper.writeValueAsString(mdCatalog.itemConfigurations(items.values()));
        } catch (JsonProcessingException failure) {
            throw new IllegalStateException("Cannot prepare slow-moving Item configuration", failure);
        }
        Map<ItemUnitKey, InventoryState> states =
                initialize(
                        repository.checkpoints(
                                context.getCompanyId(),
                                checkpointMonth,
                                request.getItemIds(),
                                request.getUnits(), catalog, items));
        List<SlowMovingItemsRepository.Movement> movements =
                repository.movements(
                        context.getCompanyId(),
                        fromInclusive,
                        toExclusive,
                        request.getItemIds(),
                        request.getUnits(), catalog, items);
        applyMovements(states, movements);
        applyLastOutbounds(context.getCompanyId(), toDate, states, catalog);
        List<SlowMovingItemsRow> rows = toRows(states, request, scalePolicy.resolve(context));
        List<SlowMovingItemsRow> content = page(rows, normalizedPage, normalizedSize);
        return new SlowMovingItemsResponse(
                content,
                rows.size(),
                normalizedPage,
                normalizedSize,
                ReportPaging.totalPages(rows.size(), normalizedSize)
        );
    }

    // Export dùng cùng nguồn và bộ lọc với search, lấy toàn bộ kết quả.
    public List<SlowMovingItemsRow> export(RequestContext context, SlowMovingItemsRequest request) {
        return search(context, request, 0, Integer.MAX_VALUE).content();
    }

    private void validate(RequestContext context, SlowMovingItemsRequest request) {
        if (context == null || context.getCompanyId() == null || context.getCompanyId() <= 0) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode
                            .slow_moving_inventory_report_company_required);
        }
        if (request == null || request.getToDate() == null) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode
                            .slow_moving_inventory_report_to_date_required);
        }
        if (request.getDays() == null || request.getDays() < 0) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.slow_moving_inventory_report_days_invalid);
        }
    }

    private Map<ItemUnitKey, InventoryState> initialize(
            List<SlowMovingItemsRepository.Checkpoint> checkpoints) {
        Map<ItemUnitKey, InventoryState> states = new LinkedHashMap<>();
        for (SlowMovingItemsRepository.Checkpoint checkpoint : checkpoints) {
            states.put(
                    new ItemUnitKey(checkpoint.itemId(), checkpoint.unit()),
                    InventoryState.from(checkpoint));
        }
        return states;
    }

    private void applyMovements(
            Map<ItemUnitKey, InventoryState> states,
            List<SlowMovingItemsRepository.Movement> movements) {
        for (SlowMovingItemsRepository.Movement movement : movements) {
            if (isTransfer(movement)) continue;
            ItemUnitKey key = new ItemUnitKey(movement.itemId(), movement.unit());
            InventoryState state =
                    states.computeIfAbsent(key, ignored -> InventoryState.from(movement));
            applyMovement(state, movement);
        }
    }

    // Replay theo thời gian: nhập cộng lượng/tiền nguồn, xuất thường trừ tiền theo bình quân đang chạy; ADJ-
    // OUT/GI-RET lấy tiền cố định. Chuyển kho bỏ qua để không cộng hai phía.
    // Ví dụ MOVING_AVERAGE: đầu 10 cái/100 tiền, nhập 10 cái giá 20 -> 20 cái/300 tiền, bình quân 15.
    // GI thường xuất 5 dùng giá 15: giảm 75, còn 15 cái/225; ADJ-OUT 5 có storedAmount=60 thì giảm 60.
    private void applyMovement(InventoryState state, SlowMovingItemsRepository.Movement movement) {
        BigDecimal quantity = movement.quantity();
        boolean inbound = isInbound(movement);
        boolean averagePricing =
                ApplicationConstants.PricingMethod.isAverage(movement.pricingMethod());
        boolean fixedCostOutbound = isFixedCostOutbound(movement);
        BigDecimal eventAmount =
                averagePricing && !fixedCostOutbound
                        ? quantity.multiply(inbound ? movement.unitCost() : state.averageCost)
                        : movement.storedAmount();
        if (inbound) state.increase(quantity, eventAmount);
        else state.decrease(quantity, eventAmount);
        state.recalculateAverageCost();
    }

    private void applyLastOutbounds(
            Long companyId, LocalDate toDate, Map<ItemUnitKey, InventoryState> states, String catalog) {
        List<Long> itemIds =
                states.values().stream()
                        .filter(state -> state.quantity.signum() > 0)
                        .map(state -> state.itemId)
                        .distinct()
                        .toList();
        for (SlowMovingItemsRepository.LastOutbound outbound :
                repository.lastOutbounds(
                        companyId, DateUtils.toDate(toDate.plusDays(1)), itemIds, catalog)) {
            InventoryState state = states.get(new ItemUnitKey(outbound.itemId(), outbound.unit()));
            if (state != null)
                state.markOutbound(DateUtils.toLocalDateTime(outbound.date()).toLocalDate());
        }
    }

    private boolean isInbound(SlowMovingItemsRepository.Movement movement) {
        return "INCREASE".equalsIgnoreCase(movement.command());
    }

    private boolean isFixedCostOutbound(SlowMovingItemsRepository.Movement movement) {
        return ApplicationConstants.TransactionType.GI_RET
                        .getValue()
                        .equalsIgnoreCase(movement.transType())
                || ApplicationConstants.TransactionType.GI_RET
                        .getValue()
                        .equalsIgnoreCase(movement.transaction())
                || ApplicationConstants.TransactionType.ADJ_OUT
                        .getValue()
                        .equalsIgnoreCase(movement.transaction());
    }

    private boolean isTransfer(SlowMovingItemsRepository.Movement movement) {
        return ApplicationConstants.TransactionType.TRANSFER
                .getValue()
                .equalsIgnoreCase(movement.transaction());
    }

    private List<SlowMovingItemsRow> toRows(
            Map<ItemUnitKey, InventoryState> states,
            SlowMovingItemsRequest request,
            ReportScalePolicy.Scale scale) {
        return states.values().stream()
                .filter(state -> state.quantity.signum() > 0)
                .map(state -> toRow(state, request.getToDate(), scale))
                .filter(
                        row ->
                                row.lastOutboundDate() == null
                                        || row.slowDays() >= request.getDays())
                .sorted(
                        Comparator.comparing(SlowMovingItemsRow::amount)
                                .reversed()
                                .thenComparing(row -> row.itemCode() == null ? "" : row.itemCode()))
                .toList();
    }

    private SlowMovingItemsRow toRow(
            InventoryState state, LocalDate toDate, ReportScalePolicy.Scale scale) {
        Integer slowDays =
                state.lastOutboundDate == null
                        ? null
                        : (int) ChronoUnit.DAYS.between(state.lastOutboundDate, toDate);
        return new SlowMovingItemsRow(
                0,
                state.itemId,
                state.itemCode,
                state.itemName,
                state.lastOutboundDate,
                slowDays,
                state.unit,
                scale.quantity(state.quantity),
                scale.amount(state.amount),
                state.lastOutboundDate == null ? "NEVER_ISSUED" : "SLOW_MOVING"
        );
    }

    private List<SlowMovingItemsRow> page(List<SlowMovingItemsRow> rows, int page, int size) {
        return ReportPaging.pageWithSequence(
                rows,
                page,
                size,
                (row, sequence) ->
                        new SlowMovingItemsRow(
                                sequence,
                                row.itemId(),
                                row.itemCode(),
                                row.itemName(),
                                row.lastOutboundDate(),
                                row.slowDays(),
                                row.unit(),
                                row.quantity(),
                                row.amount(),
                                row.status()
                        ));
    }

    private record ItemUnitKey(
            Long itemId,

            String unit
    ) {}

    private static final class InventoryState {
        private final Long itemId;
        private final String itemCode;
        private final String itemName;
        private final String unit;
        private BigDecimal quantity = BigDecimal.ZERO;
        private BigDecimal amount = BigDecimal.ZERO;
        private BigDecimal averageCost = BigDecimal.ZERO;
        private LocalDate lastOutboundDate;

        private InventoryState(Long itemId, String itemCode, String itemName, String unit) {
            this.itemId = itemId;
            this.itemCode = itemCode;
            this.itemName = itemName;
            this.unit = unit;
        }

        private static InventoryState from(SlowMovingItemsRepository.Checkpoint checkpoint) {
            InventoryState state =
                    new InventoryState(
                            checkpoint.itemId(),
                            checkpoint.itemCode(),
                            checkpoint.itemName(),
                            checkpoint.unit());
            state.quantity = checkpoint.quantity();
            state.amount = checkpoint.amount();
            state.recalculateAverageCost();
            return state;
        }

        private static InventoryState from(SlowMovingItemsRepository.Movement movement) {
            return new InventoryState(
                    movement.itemId(), movement.itemCode(), movement.itemName(), movement.unit());
        }

        private void increase(BigDecimal eventQuantity, BigDecimal eventAmount) {
            quantity = quantity.add(eventQuantity);
            amount = amount.add(eventAmount);
        }

        private void decrease(BigDecimal eventQuantity, BigDecimal eventAmount) {
            quantity = quantity.subtract(eventQuantity);
            amount = amount.subtract(eventAmount);
        }

        private void recalculateAverageCost() {
            averageCost =
                    quantity.signum() == 0
                            ? BigDecimal.ZERO
                            : amount.divide(quantity, AVERAGE_CONTEXT);
        }

        private void markOutbound(LocalDate date) {
            if (lastOutboundDate == null || date.isAfter(lastOutboundDate)) lastOutboundDate = date;
        }
    }
}
