package com.xdp.inv.service;

import com.xdp.inv.dto.request.InvRequest;
import com.xdp.scm_inv.sdk.dto.search.ItemWarehouseSearch;
import com.xdp.inv.dto.response.RefTransactionResponse;
import com.xdp.inv.dto.response.StockLimitResult.Limit;
import com.xdp.inv.dto.response.StockLimitResult.Violation;
import com.xdp.inv.dto.response.StockLimitResult;
import com.xdp.scm_inv.sdk.client.MdCatalogClient;
import com.xdp.inv.model.InvHeader;
import com.xdp.inv.repository.InvHeaderRepo;
import com.xdp.inv.repository.custom.StockLimitCustomRepo;
import com.xdp.inv.repository.custom.StockLimitCustomRepo.Balance;
import com.xdp.inv.repository.custom.StockLimitHistoryCustomRepo;
import com.xdp.inv.dto.response.StockLimitResult.Observation;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.utils.MessageContext;
import com.xdp.scm_inv.sdk.dto.BaseTransactionDTO;
import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.TransactionType;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.inv.integration.MdItemExchangeService;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class StockLimitService {
    private final StockLimitCustomRepo repo;
    private final MdCatalogClient catalog;
    private final ConfigService configService;
    private final InvHeaderRepo headerRepo;
    private final StockLimitHistoryCustomRepo history;
    private final MdItemExchangeService exchanges;

    public void record(RequestContext context, InvHeader header, String action) {
        if (header.getStockLimit() != null && !header.getStockLimit().getObservations().isEmpty()) {
            record(context, List.of(header.getId()), header.getCode(), action, header.getStockLimit());
        }
    }

    public void record(RequestContext context, List<Long> documentIds, String documentCode,
                       String action, StockLimitResult result) {
        if (result != null && !result.getObservations().isEmpty()) {
            history.append(context, documentIds, documentCode, action, result);
        }
    }

    public static boolean applies(InvHeader header) {
        return (TransactionType.GI.getValue().equals(header.getTransaction())
                || TransactionType.TRANSFER.getValue().equals(header.getTransaction())
                || TransactionType.GR.getValue().equals(header.getTransaction()))
                && !ApplicationConstants.RefType.DOCUMENT_CANCEL.getValue().equals(header.getRefType());
    }

    /**
     * Kiểm tra Min/Max cho toàn bộ chứng từ hiện có khi Gửi duyệt hoặc Phê duyệt.
     * Ở chế độ BLOCK, nếu có vi phạm sẽ quăng BusinessException chặn ngay.
     */
    @Transactional(readOnly = true)
    public void validateDocument(RequestContext context, InvHeader header) {
        if (header == null || !applies(header)) return;
        Limit limit = TransactionType.GR.getValue().equals(header.getTransaction()) ? Limit.MAX : Limit.MIN;
        StockLimitResult result = document(context, header, null, null, limit);
        result.requireAllowed();
        header.setStockLimit(result);
    }

    @Transactional(readOnly = true)
    public void validateDocument(RequestContext context, Long headerId) {
        if (headerId == null) return;
        InvHeader header = headerRepo.findByCompanyIdAndId(context.getCompanyId(), headerId).orElse(null);
        if (header != null) {
            validateDocument(context, header);
        }
    }

    @Transactional(readOnly = true)
    public StockLimitResult preview(RequestContext context, InvRequest request) {
        if (request == null || request.getHeader() == null) {
            throw invalid();
        }
        InvHeader header;
        if (request.getHeader().getId() == null) {
            if (request.getHeader().getTransType() == null && request.getHeader().getTransaction() == null) {
                throw invalid();
            }
            header = InvHeader.of(context, request.getHeader());
        } else {
            header = headerRepo.findByCompanyIdAndId(context.getCompanyId(), request.getHeader().getId())
                    .orElseThrow(StockLimitService::invalid);
        }
        if (!applies(header)) {
            throw invalid();
        }
        Limit limit = TransactionType.GR.getValue().equals(header.getTransaction()) ? Limit.MAX : Limit.MIN;
        if (request.getItem() == null) {
            throw invalid();
        }
        return document(context, header, request.getItem().getTransactions(), request.getItem().getDeleteIds(), limit);
    }

    /** Nạp phần còn thiếu một lần trước vòng nghiệp vụ; tuyệt đối không gọi lại Item/MD. */
    public Check prepare(RequestContext context, RefTransactionResponse refs) {
        return prepare(context, refs, null);
    }

    private Check prepare(RequestContext context, RefTransactionResponse refs, Long headerId) {
        Check check = new Check(configService.stockLimitMode(context), context, exchanges);
        if (refs == null || refs.getItemDTOMap() == null) return check;
        Set<String> codes = new HashSet<>();
        for (ItemDTO item : refs.getItemDTOMap().values()) {
            if (item != null && ((item.getMinOnHand() != null && item.getMinOnHand() >= 0)
                    || (item.getMaxOnHand() != null && item.getMaxOnHand() >= 0))) {
                codes.add(item.getCode());
            }
        }
        if (codes.isEmpty()) return check;
        // Map tồn của nghiệp vụ chỉ có các kho trên phiếu; hạn mức Item dùng tổng toàn công ty.
        for (BaseTransactionDTO stock : stock(context, codes, headerId)) {
            check.addStock(stock, refs.getItemDTOMap());
        }
        return check;
    }

    public void prepareSave(RequestContext context, InvHeader header, RefTransactionResponse refs,
                            Set<Long> edited, Set<Long> deleted) {
        if (!applies(header)) return;
        boolean transfer = TransactionType.TRANSFER.getValue().equals(header.getTransaction());
        List<BaseTransactionDTO> stored = header.getId() == null ? List.of()
                : repo.documentLines(context, header.getId(), transfer);
        Set<String> missing = stored.stream()
                .filter(line -> (edited == null || !edited.contains(line.getId()))
                        && (deleted == null || !deleted.contains(line.getId())))
                .map(BaseTransactionDTO::getItemCode).filter(Objects::nonNull)
                .filter(code -> !refs.getItemDTOMap().containsKey(code)).collect(Collectors.toSet());
        if (!missing.isEmpty()) refs.getItemDTOMap().putAll(catalog.items(context, missing));
        Check check = prepare(context, refs, TransactionType.GI.getValue().equals(header.getTransaction())
                ? header.getId() : null);
        Limit limit = TransactionType.GR.getValue().equals(header.getTransaction()) ? Limit.MAX : Limit.MIN;
        // Ghép các dòng giữ nguyên vào ảnh cuối, kể cả khi Item/ngưỡng vừa đổi ở MD.
        for (BaseTransactionDTO line : stored) {
            if ((edited == null || !edited.contains(line.getId())) && (deleted == null || !deleted.contains(line.getId()))) {
                ItemDTO item = refs.getItemDTOMap().get(line.getItemCode());
                if (item == null) throw invalid();
                Integer threshold = limit == Limit.MAX ? item.getMaxOnHand() : item.getMinOnHand();
                if (threshold == null || threshold < 0) continue;
                if (limit == Limit.MAX) check.maximum(line, item, baseQuantity(context, exchanges, item, line));
                else check.minimum(line, item, baseQuantity(context, exchanges, item, line));
            }
        }
        refs.setStockLimitCheck(check);
        header.setStockLimit(check.result());
    }

    public StockLimitResult.Snapshot snapshot(RequestContext context,
                                               ItemWarehouseSearch search) {
        if (search == null) {
            return new StockLimitResult.Snapshot(configService.stockLimitMode(context), List.of());
        }
        return new StockLimitResult.Snapshot(configService.stockLimitMode(context),
                repo.stock(context, search.getItemCodes(), Set.of(), Set.of()));
    }

    /** Trạng thái riêng từng request/batch. Trong vòng chỉ tra Map, cộng số và so ngưỡng. */
    public static final class Check {
        private final StockLimitResult result;
        private final Map<Bucket, BigDecimal> onHand = new LinkedHashMap<>();
        private final Map<Bucket, BigDecimal> available = new LinkedHashMap<>();
        private final Map<Bucket, BigDecimal> allocated = new LinkedHashMap<>();
        private final Map<Bucket, BigDecimal> demand = new LinkedHashMap<>();
        private final Map<Bucket, Integer> observationIndex = new LinkedHashMap<>();
        private final Map<Bucket, Integer> warningIndex = new LinkedHashMap<>();

        private final RequestContext context;
        private final MdItemExchangeService exchanges;

        public Check(StockLimitResult.Mode mode, RequestContext context, MdItemExchangeService exchanges) {
            this.context = context;
            this.exchanges = exchanges;
            result = new StockLimitResult(mode, new ArrayList<>());
        }

        public StockLimitResult result() { return result; }

        public void addStock(BaseTransactionDTO stock, Map<String, ItemDTO> items) {
            if (stock == null || stock.getItemCode() == null || items == null) return;
            ItemDTO item = items.get(stock.getItemCode());
            if (item != null && ((item.getMinOnHand() != null && item.getMinOnHand() >= 0)
                    || (item.getMaxOnHand() != null && item.getMaxOnHand() >= 0))) {
                onHand.merge(bucket(stock), baseQuantity(context, exchanges, item, stock), BigDecimal::add);
                available.merge(bucket(stock), minimumQuantity(context, exchanges, item, stock), BigDecimal::add);
                allocated.merge(bucket(stock), allocatedQuantity(context, exchanges, item, stock), BigDecimal::add);
            }
        }

        private void observe(Bucket key, ItemDTO item, BigDecimal stock, BigDecimal quantity,
                             BigDecimal after, Limit limit, boolean violated) {
            Observation observation = new Observation(item.getCode(), item.getUnit(), item.getMinOnHand(),
                    item.getMaxOnHand(), stock, quantity, after, limit, violated);
            Integer index = observationIndex.get(key);
            if (index == null) {
                observationIndex.put(key, result.getObservations().size());
                result.getObservations().add(observation);
            } else result.getObservations().set(index, observation);
        }

        public void minimum(BaseTransactionDTO line, ItemDTO item, BigDecimal quantity) {
            if (item == null || item.getMinOnHand() == null || item.getMinOnHand() < 0 || internalTransfer(line)) return;
            if (quantity == null || quantity.signum() <= 0) throw invalid();
            Bucket key = bucket(line);
            BigDecimal total = demand.merge(key, quantity, BigDecimal::add);
            BigDecimal stock = onHand.getOrDefault(key, BigDecimal.ZERO);
            BigDecimal after = available.getOrDefault(key, BigDecimal.ZERO).subtract(total);
            BigDecimal threshold = BigDecimal.valueOf(item.getMinOnHand());
            observe(key, item, stock, total, after, Limit.MIN, after.compareTo(threshold) < 0);
            if (after.compareTo(threshold) >= 0) return;
            Violation violation = new Violation(line.getCheckId(), line.getId(), result.getMode().name(),
                    line.getItemCode(), line.getSiteCode(), line.getWarehouseCode(), item.getUnit(), stock, total, after, threshold, Limit.MIN,
                    MessageContext.getMessage("stock_limit.minimum", new Object[] {line.getItemCode(),
                            line.getWarehouseCode(), displayQuantity(stock), displayQuantity(after), displayQuantity(threshold),
                            displayQuantity(available.getOrDefault(key, BigDecimal.ZERO)),
                            displayQuantity(allocated.getOrDefault(key, BigDecimal.ZERO))}),
                    available.getOrDefault(key, BigDecimal.ZERO), allocated.getOrDefault(key, BigDecimal.ZERO));
            Integer index = warningIndex.get(key);
            if (index == null) {
                warningIndex.put(key, result.getViolations().size());
                result.getViolations().add(violation);
            } else {
                result.getViolations().set(index, violation);
            }
            result.requireAllowed();
        }

        public void maximum(BaseTransactionDTO line, ItemDTO item, BigDecimal quantity) {
            if (item == null || item.getMaxOnHand() == null || item.getMaxOnHand() < 0) return;
            if (quantity == null || quantity.signum() <= 0) throw invalid();
            Bucket key = bucket(line);
            BigDecimal stock = onHand.getOrDefault(key, BigDecimal.ZERO);
            BigDecimal total = demand.merge(key, quantity, BigDecimal::add);
            BigDecimal after = stock.add(total);
            BigDecimal threshold = BigDecimal.valueOf(item.getMaxOnHand());
            observe(key, item, stock, total, after, Limit.MAX, after.compareTo(threshold) > 0);
            if (after.compareTo(threshold) <= 0) return;
            Violation violation = new Violation(line.getCheckId(), line.getId(), result.getMode().name(),
                    line.getItemCode(), line.getSiteCode(), line.getWarehouseCode(), item.getUnit(), stock, total, after, threshold, Limit.MAX,
                    MessageContext.getMessage("stock_limit.maximum", new Object[] {line.getItemCode(),
                            line.getWarehouseCode(), displayQuantity(stock), displayQuantity(after), displayQuantity(threshold)}));
            Integer index = warningIndex.get(key);
            if (index == null) {
                warningIndex.put(key, result.getViolations().size());
                result.getViolations().add(violation);
            } else {
                result.getViolations().set(index, violation);
            }
            result.requireAllowed();
        }
    }

    public StockLimitResult document(RequestContext context, InvHeader header,
                                     Collection<? extends BaseTransactionDTO> changed, Set<Long> deleted) {
        return document(context, header, changed, deleted, Limit.MIN);
    }

    public StockLimitResult document(RequestContext context, InvHeader header,
                                     Collection<? extends BaseTransactionDTO> changed, Set<Long> deleted, Limit limit) {
        if (!applies(header)) {
            return new StockLimitResult(configService.stockLimitMode(context), List.of());
        }
        Map<Long, BaseTransactionDTO> lines = new LinkedHashMap<>();
        if (header.getId() != null) {
            for (BaseTransactionDTO line : repo.documentLines(context, header.getId(),
                    TransactionType.TRANSFER.getValue().equals(header.getTransaction()))) {
                if (line instanceof InvTransactionDTO transaction) transaction.setTransaction(header.getTransaction());
                lines.put(line.getId(), line);
            }
        }
        List<BaseTransactionDTO> added = new ArrayList<>();
        if (changed != null) {
            for (BaseTransactionDTO line : changed) {
                if (line instanceof InvTransactionDTO transaction) transaction.setTransaction(header.getTransaction());
                if (line.getId() == null || line.getId() <= 0) {
                    added.add(line);
                } else {
                    lines.put(line.getId(), line);
                }
            }
        }
        if (deleted != null) {
            for (Long deleteId : deleted) {
                lines.remove(deleteId);
            }
        }
        added.addAll(lines.values());
        return check(context, added, limit, TransactionType.GI.getValue().equals(header.getTransaction())
                ? header.getId() : null);
    }

    @Transactional(readOnly = true)
    public StockLimitResult check(RequestContext context, Collection<? extends BaseTransactionDTO> lines, Limit limit) {
        return check(context, lines, limit, null);
    }

    private StockLimitResult check(RequestContext context, Collection<? extends BaseTransactionDTO> lines,
                                    Limit limit, Long headerId) {
        StockLimitResult.Mode mode = configService.stockLimitMode(context);
        if (lines == null || lines.size() > 10000) {
            throw invalid();
        }
        Set<String> codes = new HashSet<>();
        for (BaseTransactionDTO line : lines) {
            if (line == null || line.getItemCode() == null || line.getItemCode().isBlank()) {
                throw new BusinessException(MessageContext.getMessage("stock_limit.document_item_missing"));
            }
            codes.add(line.getItemCode());
        }
        if (codes.isEmpty()) {
            return new StockLimitResult(mode, List.of());
        }
        Map<String, ItemDTO> items = catalog.items(context, codes);
        Map<Bucket, BigDecimal> demand = new LinkedHashMap<>();
        Map<Bucket, BaseTransactionDTO> first = new LinkedHashMap<>();

        for (BaseTransactionDTO line : lines) {
            if (internalTransfer(line)) {
                continue;
            }
            ItemDTO item = items.get(line.getItemCode());
            if (item == null) {
                throw invalid("stock_limit.item_unavailable", line.getItemCode());
            }
            Integer threshold = limit == Limit.MIN ? item.getMinOnHand() : item.getMaxOnHand();
            if (threshold == null || threshold < 0) {
                continue;
            }
            String warehouseCode = line.getWarehouseCode();
            if (line.getSiteCode() == null || line.getSiteCode().isBlank()) {
                throw invalid("stock_limit.site_missing", line.getItemCode());
            }
            if (warehouseCode == null || warehouseCode.isBlank()) {
                throw invalid("stock_limit.warehouse_missing", line.getItemCode());
            }
            if (line.getQuantity() == null || line.getQuantity().signum() <= 0) {
                throw invalid("stock_limit.quantity_invalid", line.getItemCode());
            }
            Bucket bucket = bucket(line);
            first.putIfAbsent(bucket, line);
            demand.merge(bucket, baseQuantity(context, exchanges, item, line), BigDecimal::add);
        }

        if (demand.isEmpty()) {
            return new StockLimitResult(mode, List.of());
        }

        Map<Bucket, BigDecimal> stock = new LinkedHashMap<>();
        Map<Bucket, BigDecimal> available = new LinkedHashMap<>();
        Map<Bucket, BigDecimal> allocated = new LinkedHashMap<>();
        for (BaseTransactionDTO stockLine : stock(context, codes, headerId)) {
            Bucket key = bucket(stockLine);
            if (demand.containsKey(key)) {
                ItemDTO item = items.get(stockLine.getItemCode());
                stock.merge(key, baseQuantity(context, exchanges, item, stockLine), BigDecimal::add);
                available.merge(key, minimumQuantity(context, exchanges, item, stockLine), BigDecimal::add);
                allocated.merge(key, allocatedQuantity(context, exchanges, item, stockLine), BigDecimal::add);
            }
        }

        List<Violation> violations = new ArrayList<>();
        StockLimitResult result = new StockLimitResult(mode, violations);
        for (Map.Entry<Bucket, BigDecimal> entry : demand.entrySet()) {
            Bucket bucket = entry.getKey();
            BigDecimal quantity = entry.getValue();
            ItemDTO item = items.get(bucket.itemCode());
            Integer threshold = limit == Limit.MIN ? item.getMinOnHand() : item.getMaxOnHand();
            if (threshold == null || threshold < 0) {
                continue;
            }
            BigDecimal onHand = stock.getOrDefault(bucket, BigDecimal.ZERO);
            BigDecimal after = limit == Limit.MIN
                    ? available.getOrDefault(bucket, BigDecimal.ZERO).subtract(quantity) : onHand.add(quantity);
            BigDecimal bound = BigDecimal.valueOf(threshold);
            boolean isViolation = limit == Limit.MIN ? after.compareTo(bound) < 0 : after.compareTo(bound) > 0;
            result.getObservations().add(new Observation(item.getCode(), item.getUnit(), item.getMinOnHand(),
                    item.getMaxOnHand(), onHand, quantity, after, limit, isViolation));
            if (isViolation) {
                BaseTransactionDTO line = first.get(bucket);
                String key = limit == Limit.MIN ? "stock_limit.minimum" : "stock_limit.maximum";
                violations.add(new Violation(line.getCheckId(), line.getId(), mode.name(), bucket.itemCode(), line.getSiteCode(),
                        line.getWarehouseCode(), item.getUnit(), onHand, quantity, after, bound, limit,
                        MessageContext.getMessage(key, new Object[] { bucket.itemCode(), line.getWarehouseCode(),
                                displayQuantity(onHand), displayQuantity(after), displayQuantity(bound),
                                displayQuantity(available.getOrDefault(bucket, BigDecimal.ZERO)),
                                displayQuantity(allocated.getOrDefault(bucket, BigDecimal.ZERO)) }),
                        limit == Limit.MIN ? available.getOrDefault(bucket, BigDecimal.ZERO) : null,
                        limit == Limit.MIN ? allocated.getOrDefault(bucket, BigDecimal.ZERO) : null));
            }
        }
        return result;
    }

    private List<BaseTransactionDTO> stock(RequestContext context, Set<String> codes, Long headerId) {
        return headerId == null ? repo.stock(context, codes, Set.of(), Set.of())
                : repo.stock(context, codes, Set.of(), Set.of(), headerId);
    }

    private static BigDecimal allocatedQuantity(RequestContext context, MdItemExchangeService exchanges,
                                                ItemDTO item, BaseTransactionDTO stock) {
        if (!(stock instanceof Balance balance)) return BigDecimal.ZERO;
        return baseQuantity(context, exchanges, item, BaseTransactionDTO.builder().itemCode(stock.getItemCode())
                .unit(stock.getUnit()).quantity(balance.getAllocated()).build());
    }

    /** Lấy on_hand - allocated + phần giữ của chính GI từ cùng snapshot SQL, không dùng lịch sử. */
    private static BigDecimal minimumQuantity(RequestContext context, MdItemExchangeService exchanges,
                                              ItemDTO item, BaseTransactionDTO stock) {
        if (!(stock instanceof Balance balance)) return baseQuantity(context, exchanges, item, stock);
        BigDecimal quantity = stock.getQuantity().subtract(balance.getAllocated()).add(balance.getOwnQuantity());
        BaseTransactionDTO available = BaseTransactionDTO.builder().itemCode(stock.getItemCode())
                .unit(stock.getUnit()).quantity(quantity).build();
        return baseQuantity(context, exchanges, item, available);
    }

    private static boolean internalTransfer(BaseTransactionDTO line) {
        if (!(line instanceof InvTransactionDTO transfer)) {
            return false;
        }
        // Điều chuyển nội bộ không đổi tổng tồn Item toàn công ty; vẫn kiểm đủ tồn kho nguồn ở nghiệp vụ.
        return TransactionType.TRANSFER.getValue().equals(transfer.getTransaction())
                && (transfer.getToWarehouseId() != null
                    || (transfer.getToWarehouseCode() != null && !transfer.getToWarehouseCode().isBlank()));
    }

    private static BigDecimal baseQuantity(RequestContext context, MdItemExchangeService exchanges,
                                           ItemDTO item, BaseTransactionDTO line) {
        if (item == null || line == null || line.getQuantity() == null) {
            throw invalid();
        }
        String lineUnit = line.getUnit() != null ? line.getUnit() : item.getUnit();
        if (lineUnit == null) {
            throw invalid();
        }
        BigDecimal quantity = line.getQuantity();
        if (quantity.signum() == 0 || Objects.equals(item.getUnit(), lineUnit)) return quantity;
        // Overload nhận Item chỉ tính trong RAM; dùng company của request để chọn chính sách hai chiều.
        BigDecimal converted = exchanges.convertQuantity(context, item.getCode(), lineUnit, item.getUnit(),
                quantity.abs(), item);
        BigDecimal result = quantity.signum() < 0 ? converted.negate() : converted;
        if (result == null) {
            throw invalid();
        }
        return result;
    }

    private static Bucket bucket(BaseTransactionDTO line) {
        if (line == null) {
            return new Bucket(null);
        }
        return new Bucket(line.getItemCode());
    }

    private static String displayQuantity(BigDecimal quantity) {
        // Chỉ làm tròn thông báo; số liệu và phép so ngưỡng giữ nguyên độ chính xác.
        return quantity.setScale(3, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString();
    }

    private static BusinessException invalid() {
        return new BusinessException(MessageContext.getMessage("stock_limit.invalid_source"));
    }

    private static BusinessException invalid(String key, String itemCode) {
        return new BusinessException(MessageContext.getMessage(key, new Object[]{itemCode}));
    }

    private record Bucket(String itemCode) { }
}
