package com.xdp.inv.production.cost;

import com.xdp.inv.production.cost.ProductionCostRepository.Change;
import com.xdp.inv.production.cost.ProductionCostRepository.Header;
import com.xdp.inv.production.cost.ProductionCostRepository.HeaderMatch;
import com.xdp.inv.production.cost.ProductionCostRepository.Line;
import com.xdp.inv.service.RedisLockService.LockKeyBuilder;
import com.xdp.inv.service.RedisLockService;
import com.xdp.inv.service.header.InvHeaderWriter.Patch;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.utils.SnowflakeId;
import com.xdp.scm_inv.sdk.dto.ProductionCostUpdateResult;
import com.xdp.scm_inv.sdk.dto.request.ProductionCostUpdateRequest;
import com.xdp.scm_inv.sdk.dto.request.ProductionTransactionCostRequest;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.TransactionType;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.ProductionCostValidation;
import jakarta.validation.Validator;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Bổ sung giá thành đến muộn từ MRP cho GR-PROD đã duyệt. Phạm vi chỉ gồm giá/tổng tiền chứng từ và snapshot;
 * không gọi lại approval, không ghi số lượng, không tính WAC, không sửa ledger sản xuất hoặc phát GL.
 * Toàn bộ request là một transaction: validate hết, snapshot trước, ghi dòng theo tập, chốt header cuối.
 */
@Service
@RequiredArgsConstructor
public class ProductionCostService {

    private static final int MONEY_SCALE = 6;
    private static final int MONEY_PRECISION = 38;

    private final ProductionCostRepository repository;
    private final RedisLockService locks;
    private final Validator validator;

    private record SourceRef(Long id, String type) {
    }

    /**
     * Redis giữ đến commit/rollback; sau khóa đọc lại header/dòng bằng JDBC FOR UPDATE theo ID tăng dần.
     * Không retry nghiệp vụ khi tranh chấp; client có thể gửi lại payload, giá đã áp dụng đúng sẽ là no-op.
     */
    @Transactional
    public List<ProductionCostUpdateResult> updateCosts(
            RequestContext context, List<ProductionCostUpdateRequest> requests) {
        validate(context, requests);
        RequestContext auditContext = RequestContext.builder().companyId(context.getCompanyId())
                .requester(context.getRequester())
                .requestTime(context.getRequestTime() == null ? Instant.now() : context.getRequestTime()).build();

        List<HeaderMatch> matches = repository.resolveHeaders(auditContext, requests);
        validateMatches(requests, matches);
        List<Long> headerIds = matches.stream().map(HeaderMatch::headerId).distinct().sorted().toList();
        List<String> lockKeys = headerIds.stream().flatMap(id -> Stream.of(
                LockKeyBuilder.invHeader(context.getCompanyId(), id),
                LockKeyBuilder.wmsRequest(context.getCompanyId(), id))).toList();
        locks.acquireItemLocksUntilTransactionCompletion(lockKeys);

        List<Header> headers = repository.lockHeaders(auditContext, headerIds);
        if (headers.size() != headerIds.size()) {
            throw new BusinessException(ProductionCostValidation.CONCURRENT_CHANGE);
        }
        headers.forEach(this::validateHeader);
        List<Line> lines = repository.lockLines(auditContext, headerIds);
        if (lines.size() > ProductionCostRepository.MAX_LOADED_LINES) {
            throw new BusinessException(ProductionCostValidation.LIMIT_EXCEEDED);
        }

        Map<Long, Header> headerById = headers.stream().collect(Collectors.toMap(Header::id, header -> header));
        Map<Integer, Set<Long>> idsByRequest = matches.stream().collect(Collectors.groupingBy(
                HeaderMatch::requestIndex, Collectors.mapping(HeaderMatch::headerId, Collectors.toSet())));
        Map<SourceRef, List<Line>> linesByRef = lines.stream().collect(Collectors.groupingBy(
                line -> new SourceRef(line.refId(), line.refType())));
        Map<Long, Change> changes = new LinkedHashMap<>();
        Set<Long> selectedIds = new HashSet<>();
        Map<Long, Integer> updatedCounts = new HashMap<>();
        Map<Long, Integer> unchangedCounts = new HashMap<>();

        // Vòng xử lý chỉ tra Map/Set, validate và tính tiền; không có query, HTTP hoặc save theo từng dòng.
        for (int index = 0; index < requests.size(); index++) {
            ProductionCostUpdateRequest request = requests.get(index);
            Set<Long> requestHeaderIds = idsByRequest.get(index);
            for (ProductionTransactionCostRequest cost : request.getTransactions()) {
                List<Line> selected = linesByRef.getOrDefault(new SourceRef(cost.getRefId(), cost.getRefType().trim()),
                                List.of()).stream()
                        .filter(line -> requestHeaderIds.contains(line.headerId()))
                        .filter(line -> matchesOrder(request, cost, headerById.get(line.headerId()), line)).toList();
                if (selected.isEmpty()) {
                    throw new BusinessException(ProductionCostValidation.LINE_NOT_FOUND, index + 1, cost.getRefId());
                }
                for (Line line : selected) {
                    if (!selectedIds.add(line.id())) {
                        throw new BusinessException(ProductionCostValidation.DUPLICATE_LINE,
                                headerById.get(line.headerId()).code(), cost.getRefId());
                    }
                    BigDecimal amount = amount(line, cost);
                    if (line.unitCost() != null || line.snapshotExists()) {
                        if (!isSameAppliedCost(line, cost, amount)) {
                            throw new BusinessException(ProductionCostValidation.ALREADY_PRICED,
                                    headerById.get(line.headerId()).code(), cost.getRefId());
                        }
                        unchangedCounts.merge(line.headerId(), 1, Integer::sum);
                        continue;
                    }
                    changes.put(line.id(), new Change(line.id(), line.version() == null ? 0L : line.version(),
                            SnowflakeId.getInstance().nextId(), cost.getUnitCost(), amount, cost));
                    updatedCounts.merge(line.headerId(), 1, Integer::sum);
                }
            }
        }

        Map<Long, BigDecimal> totals = totalAmounts(lines, changes);
        List<Patch> patches = headers.stream().filter(header -> updatedCounts.containsKey(header.id()))
                .map(header -> new Patch(header.id(), header.version(),
                        Map.of("total_amount", checkedMoney(totals.getOrDefault(header.id(), BigDecimal.ZERO)))))
                .toList();

        if (!changes.isEmpty()) {
            List<Change> batch = new ArrayList<>(changes.values());
            // Điểm ghi đầu tiên là snapshot trước sửa. Ba bước cùng transaction, thất bại ở đâu rollback ở đó.
            repository.insertSnapshots(auditContext, SnowflakeId.getInstance().nextId(), batch);
            repository.updateCosts(auditContext, batch);
            repository.updateHeaderTotals(auditContext, patches);
        }

        return headers.stream().filter(header -> updatedCounts.containsKey(header.id())
                        || unchangedCounts.containsKey(header.id()))
                .map(header -> ProductionCostUpdateResult.builder().invHeaderCode(header.code())
                        .updatedTransactions(updatedCounts.getOrDefault(header.id(), 0))
                        .unchangedTransactions(unchangedCounts.getOrDefault(header.id(), 0))
                        .totalAmount(updatedCounts.containsKey(header.id())
                                ? totals.get(header.id()) : header.totalAmount())
                        .build()).toList();
    }

    private void validate(RequestContext context, List<ProductionCostUpdateRequest> requests) {
        if (context == null || context.getCompanyId() == null || context.getCompanyId() <= 0
                || context.getRequester() == null || context.getRequester().isBlank()
                || requests == null || requests.isEmpty()) {
            throw new BusinessException(ProductionCostValidation.INVALID_REQUEST);
        }
        if (requests.size() > ProductionCostUpdateRequest.MAX_REQUESTS) {
            throw new BusinessException(ProductionCostValidation.LIMIT_EXCEEDED);
        }
        int count = 0;
        for (ProductionCostUpdateRequest request : requests) {
            if (request == null || !validator.validate(request).isEmpty()) {
                throw new BusinessException(ProductionCostValidation.INVALID_REQUEST);
            }
            count += request.getTransactions().size();
        }
        if (count > ProductionCostUpdateRequest.MAX_TRANSACTIONS) {
            throw new BusinessException(ProductionCostValidation.LIMIT_EXCEEDED);
        }
    }

    private void validateMatches(List<ProductionCostUpdateRequest> requests, List<HeaderMatch> matches) {
        if (matches.size() > ProductionCostRepository.MAX_HEADERS) {
            throw new BusinessException(ProductionCostValidation.LIMIT_EXCEEDED);
        }
        Set<Integer> found = matches.stream().map(HeaderMatch::requestIndex).collect(Collectors.toSet());
        for (int index = 0; index < requests.size(); index++) {
            if (!found.contains(index)) {
                throw new BusinessException(ProductionCostValidation.HEADER_NOT_FOUND, index + 1);
            }
        }
    }

    private void validateHeader(Header header) {
        if (!TransactionType.GR.getValue().equals(header.transaction())
                || !TransactionType.GR_PROD.getValue().equals(header.transType())
                || !Objects.equals(ApplicationConstants.STATUS_APPROVED, header.status())
                || header.canceled() || header.cancellationExists()
                || ApplicationConstants.RefType.DOCUMENT_CANCEL.getValue().equals(header.refType())) {
            throw new BusinessException(ProductionCostValidation.HEADER_INVALID, header.code());
        }
    }

    private boolean matchesOrder(ProductionCostUpdateRequest request, ProductionTransactionCostRequest cost,
                                 Header header, Line line) {
        Long orderId = line.prdOrdId() == null ? header.productionOrderId() : line.prdOrdId();
        String orderCode = line.prdOrdCode() == null ? header.productionOrderCode() : line.prdOrdCode();
        return matchesText(request.getInvHeaderCode(), header.code())
                && (request.getProductionOrderId() == null || request.getProductionOrderId().equals(orderId))
                && matchesText(request.getProductionOrderCode(), orderCode)
                && (cost.getPrdOrdId() == null || cost.getPrdOrdId().equals(orderId))
                && matchesText(cost.getPrdOrdCode(), orderCode);
    }

    private boolean matchesText(String expected, String actual) {
        return expected == null || expected.isBlank() || expected.trim().equals(actual);
    }

    private BigDecimal amount(Line line, ProductionTransactionCostRequest cost) {
        if (line.quantity() == null || line.quantity().signum() <= 0) {
            throw new BusinessException(ProductionCostValidation.QUANTITY_INVALID, cost.getRefId());
        }
        return checkedMoney(line.quantity().multiply(cost.getUnitCost()));
    }

    private BigDecimal checkedMoney(BigDecimal amount) {
        BigDecimal result = amount.setScale(MONEY_SCALE, RoundingMode.HALF_UP);
        if (result.precision() > MONEY_PRECISION) {
            throw new BusinessException(ProductionCostValidation.AMOUNT_OVERFLOW);
        }
        return result;
    }

    private boolean isSameAppliedCost(Line line, ProductionTransactionCostRequest cost, BigDecimal amount) {
        // Chỉ retry giá do chính API này đã ghi mới no-op; giá có sẵn từ nguồn khác không được ghi đè.
        return line.snapshotExists() && sameMoney(line.unitCost(), cost.getUnitCost())
                && sameMoney(line.appliedUnitCost(), cost.getUnitCost())
                && sameMoney(line.appliedTotalAmount(), amount) && sameMoney(line.totalAmount(), amount);
    }

    private boolean sameMoney(BigDecimal left, BigDecimal right) {
        return left != null && right != null && left.compareTo(right) == 0;
    }

    private Map<Long, BigDecimal> totalAmounts(List<Line> lines, Map<Long, Change> changes) {
        Map<Long, BigDecimal> totals = new HashMap<>();
        for (Line line : lines) {
            Change change = changes.get(line.id());
            BigDecimal amount = change == null ? line.totalAmount() : change.totalAmount();
            // Dòng lịch sử thiếu stored amount chỉ fallback quantity × unitCost; giá còn null đóng góp 0.
            if (amount == null && line.quantity() != null && line.unitCost() != null) {
                amount = checkedMoney(line.quantity().multiply(line.unitCost()));
            }
            totals.merge(line.headerId(), amount == null ? BigDecimal.ZERO : amount, BigDecimal::add);
        }
        return totals;
    }
}
