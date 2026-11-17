package com.xdp.inv.service;

import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.inv.dto.ProductionCostData.Accounting;
import com.xdp.inv.dto.ProductionCostData.AccountingChange;
import com.xdp.inv.dto.ProductionCostData.AccountingPlan;
import com.xdp.inv.dto.ProductionCostData.Change;
import com.xdp.inv.dto.ProductionCostData.Header;
import com.xdp.inv.dto.ProductionCostData.HeaderMatch;
import com.xdp.inv.dto.ProductionCostData.Line;
import com.xdp.inv.dto.ProductionCostData.SourceRef;
import com.xdp.inv.repository.ProductionCostRepository;
import com.xdp.inv.service.RedisLockService.LockKeyBuilder;
import com.xdp.inv.service.header.InvHeaderWriter.Patch;
import com.xdp.inv.utils.ProductionCostErrors;
import com.xdp.inv.utils.ProductionCostErrors.Problems;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.utils.SnowflakeId;
import com.xdp.scm_inv.sdk.dto.ProductionCostUpdateResult;
import com.xdp.scm_inv.sdk.dto.request.ProductionCostUpdateRequest;
import com.xdp.scm_inv.sdk.dto.request.ProductionTransactionCostRequest;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.AccountType;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.TransactionType;
import com.xdp.scm_inv.sdk.utils.ProductionCostValidation;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Path;
import jakarta.validation.Validator;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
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
 * Bổ sung giá thành đến muộn từ MRP cho GR-PROD đã duyệt: giá/tổng tiền chứng từ, Nợ/Có actual và snapshot;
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
    private final MdInventoryCatalog mdCatalog;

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
        Problems problems = new Problems();
        headers.forEach(header -> problems.check(() -> validateHeader(header)));
        problems.throwIfAny();
        List<Line> lines = repository.lockLines(auditContext, headerIds);
        if (lines.size() > ProductionCostRepository.MAX_LOADED_LINES) {
            throw new BusinessException(ProductionCostValidation.LIMIT_EXCEEDED);
        }
        Set<Long> itemIds = lines.stream().map(Line::itemId).filter(Objects::nonNull).collect(Collectors.toSet());
        if (!itemIds.isEmpty()) {
            Map<Long, ItemDTO> items = mdCatalog.itemsByIds(auditContext, itemIds);
            lines = lines.stream().map(line -> {
                if (line.itemId() == null) return line;
                ItemDTO item = items.get(line.itemId());
                return line.withItem(item == null ? null : item.getCode(), item == null ? null : item.getName());
            }).toList();
        }

        Map<Long, Header> headerById = headers.stream()
                .collect(Collectors.toMap(Header::id, header -> header));
        Map<Integer, Set<Long>> idsByRequest = matches.stream().collect(Collectors.groupingBy(
                HeaderMatch::requestIndex,
                Collectors.mapping(HeaderMatch::headerId, Collectors.toSet())));
        Map<Long, List<Line>> linesByRefId = lines.stream().filter(line -> line.refId() != null)
                .collect(Collectors.groupingBy(Line::refId));
        Map<Long, Change> changes = new LinkedHashMap<>();
        Map<Long, BigDecimal> targetAmounts = new LinkedHashMap<>();
        Map<Long, Line> lineById = lines.stream()
                .collect(Collectors.toMap(Line::id, line -> line));
        Set<Long> selectedIds = new HashSet<>();
        Map<Long, Integer> updatedCounts = new HashMap<>();
        Map<Long, Integer> unchangedCounts = new HashMap<>();

        // Vòng xử lý chỉ tra Map/Set, validate và tính tiền; không có query, HTTP hoặc save theo từng dòng.
        for (int index = 0; index < requests.size(); index++) {
            ProductionCostUpdateRequest request = requests.get(index);
            Set<Long> requestHeaderIds = idsByRequest.get(index);
            for (int costIndex = 0; costIndex < request.getTransactions().size(); costIndex++) {
                ProductionTransactionCostRequest cost = request.getTransactions().get(costIndex);
                String requestedType = cost.getRefType() == null || cost.getRefType().isBlank()
                        ? null : cost.getRefType().trim();
                // Thu hẹp đúng phiếu/refId/LSX trước. Dòng legacy thiếu ref_type vẫn có thể thuộc nguồn gửi vào;
                // không sửa metadata để ép khớp, không tìm chéo phiếu hoặc dựa vào trạng thái đã có giá.
                List<Line> candidates = linesByRefId.getOrDefault(cost.getRefId(), List.of()).stream()
                        .filter(line -> requestHeaderIds.contains(line.headerId()))
                        .filter(line -> matchesOrder(request, cost, headerById.get(line.headerId()), line)).toList();
                Set<String> knownTypes = candidates.stream()
                        .map(line -> effectiveRefType(headerById.get(line.headerId()), line))
                        .filter(type -> type != null && !type.isBlank()).collect(Collectors.toSet());
                boolean hasLegacyType = candidates.stream()
                        .anyMatch(line -> effectiveRefType(headerById.get(line.headerId()), line) == null);
                // NULL/rỗng chỉ được đi cùng một loại nguồn rõ ràng. Khi có loại khác cạnh dòng legacy,
                // không biết dòng legacy thuộc loại nào nên dừng cả lô, kể cả đã có dòng khớp exact.
                boolean ambiguous = requestedType == null ? knownTypes.size() > 1
                        : hasLegacyType && knownTypes.stream().anyMatch(type -> !requestedType.equals(type));
                if (ambiguous) {
                    String sourceCandidates = candidates.stream().collect(Collectors.toMap(
                                    line -> new SourceRef(line.refId(),
                                            effectiveRefType(headerById.get(line.headerId()), line)), line -> line,
                                    (first, other) -> first, LinkedHashMap::new))
                            .values().stream().limit(3)
                            .map(line -> ProductionCostErrors.line(headerById.get(line.headerId()), line))
                            .collect(Collectors.joining("; "));
                    problems.add(new BusinessException(ProductionCostValidation.REFERENCE_AMBIGUOUS,
                            sourceCandidates));
                    continue;
                }
                List<Line> selected = candidates.stream()
                        .filter(line -> matchesRefType(requestedType,
                                effectiveRefType(headerById.get(line.headerId()), line))).toList();
                if (selected.isEmpty()) {
                    // Nếu tham chiếu có tồn tại nhưng sai loại/LSX, cho người dùng thấy hàng thực tế để đối chiếu.
                    // Chỉ dùng dòng đã đọc thuộc các phiếu đang chọn; không truy tìm chéo công ty hoặc query thêm.
                    String sourceCandidates = linesByRefId.getOrDefault(cost.getRefId(), List.of()).stream()
                            .filter(line -> requestHeaderIds.contains(line.headerId())).limit(3)
                            .map(line -> ProductionCostErrors.line(headerById.get(line.headerId()), line))
                            .collect(Collectors.joining("; "));
                    String receiptCodes = requestHeaderIds.stream().sorted().limit(3)
                            .map(id -> headerById.get(id).code()).collect(Collectors.joining(", "));
                    problems.add(new BusinessException(ProductionCostValidation.LINE_NOT_FOUND,
                            sourceCandidates.isEmpty()
                                    ? ProductionCostErrors.requestedLine(receiptCodes, request, costIndex, cost)
                                    : sourceCandidates));
                    continue;
                }
                for (Line line : selected) {
                    Header header = headerById.get(line.headerId());
                    String lineContext = ProductionCostErrors.line(header, line);
                    try {
                        if (!selectedIds.add(line.id())) {
                            throw new BusinessException(ProductionCostValidation.DUPLICATE_LINE,
                                    lineContext, ProductionCostErrors.selector(index, request), costIndex + 1);
                        }
                        BigDecimal amount = amount(line, cost, lineContext);
                        if (line.unitCost() != null || line.snapshotExists()) {
                            if (!isSameAppliedCost(line, cost, amount)) {
                                throw new BusinessException(ProductionCostValidation.ALREADY_PRICED,
                                        lineContext, ProductionCostErrors.value(line.unitCost()),
                                        ProductionCostErrors.value(cost.getUnitCost()), pricedReason(line));
                            }
                            targetAmounts.put(line.id(), amount);
                            unchangedCounts.merge(line.headerId(), 1, Integer::sum);
                            continue;
                        }
                        targetAmounts.put(line.id(), amount);
                        changes.put(line.id(), new Change(line.id(),
                                line.version() == null ? 0L : line.version(),
                                SnowflakeId.getInstance().nextId(), cost.getUnitCost(), amount, cost));
                        updatedCounts.merge(line.headerId(), 1, Integer::sum);
                    } catch (BusinessException failure) {
                        problems.add(failure);
                    }
                }
            }
        }
        // Gom các lỗi độc lập của nhiều phiếu/dòng trong cùng pha; chặn toàn lô trước mọi snapshot/UPDATE.
        problems.throwIfAny();

        Map<Long, BigDecimal> totals = totalAmounts(lines, changes, headerById);
        List<Patch> patches = headers.stream().filter(header -> updatedCounts.containsKey(header.id()))
                .map(header -> new Patch(header.id(), header.version(),
                        Map.of("total_amount", checkedMoney(totals.getOrDefault(header.id(), BigDecimal.ZERO),
                                ProductionCostErrors.message("header_total_context", header.code())))))
                .toList();

        // Hai pha đọc độc lập: chọn dòng/tính tiền trong RAM, rồi khóa toàn bộ accounting của tập đã chọn.
        // Retry giá bản cũ vẫn đi qua pha này để sửa Nợ/Có còn thiếu, không tăng version giá/header lần nữa.
        List<Accounting> accountings = repository.lockAccountings(auditContext,
                targetAmounts.keySet().stream().sorted().toList());
        if (accountings.size() > ProductionCostRepository.MAX_ACCOUNTING_ROWS) {
            throw new BusinessException(ProductionCostValidation.LIMIT_EXCEEDED);
        }
        AccountingPlan accountingPlan = planAccounting(
                targetAmounts, lineById, headerById, accountings);
        Map<Long, Long> accountingCounts = accountingPlan.updates().stream().collect(Collectors.groupingBy(
                change -> lineById.get(change.transactionId()).headerId(), Collectors.counting()));

        // Validate hết trước điểm ghi. Snapshot giá và kế toán đều phải xong trước UPDATE đầu tiên;
        // lỗi ghi Nợ/Có hoặc header cuối rollback cả snapshot, giá và tiền của toàn lô.
        if (!changes.isEmpty()) {
            List<Change> batch = new ArrayList<>(changes.values());
            repository.insertSnapshots(auditContext, SnowflakeId.getInstance().nextId(), batch);
        }
        if (!accountingPlan.snapshots().isEmpty()) {
            repository.snapshotAccountings(auditContext, accountingPlan.snapshots());
        }
        if (!changes.isEmpty()) {
            repository.updateCosts(auditContext, new ArrayList<>(changes.values()));
        }
        if (!accountingPlan.updates().isEmpty()) {
            repository.updateAccountings(auditContext, accountingPlan.updates());
        }
        if (!patches.isEmpty()) {
            repository.updateHeaderTotals(auditContext, patches);
        }

        return headers.stream().filter(header -> updatedCounts.containsKey(header.id())
                        || unchangedCounts.containsKey(header.id()))
                .map(header -> ProductionCostUpdateResult.builder().invHeaderCode(header.code())
                        .updatedTransactions(updatedCounts.getOrDefault(header.id(), 0))
                        .unchangedTransactions(unchangedCounts.getOrDefault(header.id(), 0))
                        .updatedAccountingRows(accountingCounts.getOrDefault(header.id(), 0L).intValue())
                        .totalAmount(updatedCounts.containsKey(header.id())
                                ? totals.get(header.id()) : header.totalAmount())
                        .build()).toList();
    }

    private void validate(RequestContext context, List<ProductionCostUpdateRequest> requests) {
        if (context == null || context.getCompanyId() == null || context.getCompanyId() <= 0
                || context.getRequester() == null || context.getRequester().isBlank()
                || requests == null || requests.isEmpty()) {
            throw ProductionCostErrors.invalid(ProductionCostErrors.message("payload_context"),
                    ProductionCostErrors.message("context_required"));
        }
        if (requests.size() > ProductionCostUpdateRequest.MAX_REQUESTS) {
            throw new BusinessException(ProductionCostValidation.LIMIT_EXCEEDED);
        }
        int count = 0;
        Problems problems = new Problems();
        for (int index = 0; index < requests.size(); index++) {
            ProductionCostUpdateRequest request = requests.get(index);
            if (request == null) {
                problems.add(ProductionCostErrors.invalid(ProductionCostErrors.selector(index, null),
                        ProductionCostErrors.message("request_required")));
                continue;
            }
            if (!request.isSelectorPresent()) {
                problems.add(ProductionCostErrors.invalid(ProductionCostErrors.selector(index, request),
                        ProductionCostErrors.message("selector_required")));
                continue;
            }
            Set<ConstraintViolation<ProductionCostUpdateRequest>> violations = validator.validate(request);
            if (!violations.isEmpty()) {
                // Gom lỗi theo đường dẫn ổn định; không trả nguyên violation/payload hoặc lỗi kỹ thuật JVM.
                for (ConstraintViolation<ProductionCostUpdateRequest> violation : violations.stream()
                        .sorted(Comparator.comparing(item -> item.getPropertyPath().toString())).toList()) {
                    problems.add(invalidField(index, request, violation));
                }
            }
            if (request.getTransactions() != null) {
                count += request.getTransactions().size();
            }
        }
        problems.throwIfAny();
        if (count > ProductionCostUpdateRequest.MAX_TRANSACTIONS) {
            throw new BusinessException(ProductionCostValidation.LIMIT_EXCEEDED);
        }
    }

    private void validateMatches(List<ProductionCostUpdateRequest> requests, List<HeaderMatch> matches) {
        if (matches.size() > ProductionCostRepository.MAX_HEADERS) {
            throw new BusinessException(ProductionCostValidation.LIMIT_EXCEEDED);
        }
        Set<Integer> found = matches.stream().map(HeaderMatch::requestIndex).collect(Collectors.toSet());
        Problems problems = new Problems();
        for (int index = 0; index < requests.size(); index++) {
            if (!found.contains(index)) {
                problems.add(new BusinessException(ProductionCostValidation.HEADER_NOT_FOUND,
                        ProductionCostErrors.selector(index, requests.get(index))));
            }
        }
        problems.throwIfAny();
    }

    private void validateHeader(Header header) {
        if (!TransactionType.GR.getValue().equals(header.transaction())
                || !TransactionType.GR_PROD.getValue().equals(header.transType())
                || !Objects.equals(ApplicationConstants.STATUS_APPROVED, header.status())
                || header.canceled() || header.cancellationExists()
                || ApplicationConstants.RefType.DOCUMENT_CANCEL.getValue().equals(header.refType())) {
            throw new BusinessException(ProductionCostValidation.HEADER_INVALID, header.code(),
                    ProductionCostErrors.headerReason(header));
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

    /** Dòng thiếu loại nguồn thì đọc header để đối chiếu; tuyệt đối không gán lại metadata vào row/request. */
    private String effectiveRefType(Header header, Line line) {
        String type = line.refType() == null || line.refType().isBlank() ? header.refType() : line.refType();
        return type == null || type.isBlank() ? null : type.trim();
    }

    private boolean matchesRefType(String expected, String actual) {
        return expected == null || actual == null || expected.equals(actual);
    }

    private BigDecimal amount(Line line, ProductionTransactionCostRequest cost, String lineContext) {
        if (line.quantity() == null || line.quantity().signum() <= 0) {
            throw new BusinessException(ProductionCostValidation.QUANTITY_INVALID, lineContext,
                    ProductionCostErrors.value(line.quantity()), ProductionCostErrors.value(line.unit()));
        }
        return checkedMoney(line.quantity().multiply(cost.getUnitCost()), ProductionCostErrors.message(
                "line_amount_context", lineContext, ProductionCostErrors.value(line.quantity()),
                ProductionCostErrors.value(cost.getUnitCost())));
    }

    private BigDecimal checkedMoney(BigDecimal amount, String location) {
        BigDecimal result = amount.setScale(MONEY_SCALE, RoundingMode.HALF_UP);
        if (result.precision() > MONEY_PRECISION) {
            throw new BusinessException(ProductionCostValidation.AMOUNT_OVERFLOW,
                    location, ProductionCostErrors.value(result));
        }
        return result;
    }

    private boolean isSameAppliedCost(Line line, ProductionTransactionCostRequest cost,
                                      BigDecimal amount) {
        // Chỉ retry giá do chính API này đã ghi mới no-op; giá có sẵn từ nguồn khác không được ghi đè.
        return line.snapshotExists() && sameMoney(line.unitCost(), cost.getUnitCost())
                && sameMoney(line.appliedUnitCost(), cost.getUnitCost())
                && sameMoney(line.appliedTotalAmount(), amount) && sameMoney(line.totalAmount(), amount);
    }

    private boolean sameMoney(BigDecimal left, BigDecimal right) {
        return left != null && right != null && left.compareTo(right) == 0;
    }

    private Map<Long, BigDecimal> totalAmounts(List<Line> lines, Map<Long, Change> changes,
                                               Map<Long, Header> headers) {
        Map<Long, BigDecimal> totals = new HashMap<>();
        for (Line line : lines) {
            Change change = changes.get(line.id());
            BigDecimal amount = change == null ? line.totalAmount() : change.totalAmount();
            // Dòng lịch sử thiếu stored amount chỉ fallback quantity × unitCost; giá còn null đóng góp 0.
            if (amount == null && line.quantity() != null && line.unitCost() != null) {
                amount = checkedMoney(line.quantity().multiply(line.unitCost()),
                        ProductionCostErrors.line(headers.get(line.headerId()), line));
            }
            totals.merge(line.headerId(), amount == null ? BigDecimal.ZERO : amount, BigDecimal::add);
        }
        return totals;
    }

    private String pricedReason(Line line) {
        if (line.snapshotExists()) {
            return ProductionCostErrors.message("snapshot_conflict", ProductionCostErrors.value(line.appliedUnitCost()),
                    ProductionCostErrors.value(line.appliedTotalAmount()),
                    ProductionCostErrors.value(line.totalAmount()));
        }
        return ProductionCostErrors.message("price_exists");
    }

    private BusinessException invalidField(int index, ProductionCostUpdateRequest request,
                                         ConstraintViolation<ProductionCostUpdateRequest> violation) {
        Integer entryIndex = null;
        String field = "transactions";
        for (Path.Node node : violation.getPropertyPath()) {
            if (node.getIndex() != null) {
                entryIndex = node.getIndex();
            }
            if (node.getName() != null && !node.getName().startsWith("<")) {
                field = node.getName();
            }
        }
        String location = ProductionCostErrors.selector(index, request);
        if (entryIndex != null && request.getTransactions() != null) {
            location += ", " + ProductionCostErrors.entry(entryIndex, request.getTransactions().get(entryIndex));
        }
        // Chỉ các field contract đã biết mới có nhãn/quy tắc; giá trị collection không đưa nguyên vào thông báo.
        String rule = switch (field) {
            case "unitCost" -> "rule.unit_cost";
            case "refId", "productionOrderId", "prdOrdId" -> "rule.positive_id";
            case "refType" -> "rule.ref_type";
            case "invHeaderCode", "productionOrderCode", "prdOrdCode" -> "rule.code";
            default -> "rule.transactions";
        };
        Object invalidValue = violation.getInvalidValue();
        String value = invalidValue instanceof List<?> values
                ? Integer.toString(values.size()) : ProductionCostErrors.value(invalidValue);
        return ProductionCostErrors.invalid(location, ProductionCostErrors.message("invalid_field",
                ProductionCostErrors.message("field." + field), value, ProductionCostErrors.message(rule)));
    }

    /** Kiểm tra cặp Nợ/Có và lập kế hoạch tiền từ dữ liệu đã khóa, không có I/O. */
    private static AccountingPlan planAccounting(Map<Long, BigDecimal> amounts, Map<Long, Line> lines,
                                                  Map<Long, Header> headers, List<Accounting> accountings) {
        Map<Long, List<Accounting>> byTransaction = accountings.stream()
                .collect(Collectors.groupingBy(Accounting::transactionId));
        List<AccountingChange> snapshots = new ArrayList<>();
        List<AccountingChange> updates = new ArrayList<>();
        Problems problems = new Problems();
        for (Map.Entry<Long, BigDecimal> target : amounts.entrySet()) {
            problems.check(() -> planAccountingLine(target, lines, headers, byTransaction, snapshots, updates));
        }
        problems.throwIfAny();
        return new AccountingPlan(List.copyOf(snapshots), List.copyOf(updates));
    }

    /** Các kế hoạch tạm chỉ được sử dụng khi mọi dòng đều hợp lệ; một lỗi cũng chặn toàn bộ pha ghi. */
    private static void planAccountingLine(Map.Entry<Long, BigDecimal> target, Map<Long, Line> lines,
                                           Map<Long, Header> headers, Map<Long, List<Accounting>> byTransaction,
                                           List<AccountingChange> snapshots, List<AccountingChange> updates) {
        Line line = lines.get(target.getKey());
        String location = ProductionCostErrors.line(headers.get(line.headerId()), line);
        List<Accounting> pair = byTransaction.getOrDefault(line.id(), List.of());
        long debits = pair.stream().filter(row -> AccountType.DEBIT.name().equalsIgnoreCase(row.type())).count();
        long credits = pair.stream().filter(row -> AccountType.CREDIT.name().equalsIgnoreCase(row.type())).count();
        // GR actual hiện ghi một cặp theo inv_transaction. Nhiều vế hoặc row gắn lô cần phân bổ riêng,
        // không được nhân toàn bộ thành tiền dòng vào mọi row và làm tăng tổng Nợ/Có.
        if (pair.size() != 2 || debits != 1 || credits != 1) {
            throw invalidAccounting(location, "accounting_pair", debits, credits, pair.size());
        }
        for (Accounting row : pair) {
            if (row.lotTransactionId() != null || row.account() == null || row.account().isBlank()) {
                throw invalidAccounting(location, "accounting_structure", ProductionCostErrors.value(row.type()),
                        ProductionCostErrors.value(row.account()));
            }
            boolean sameAmount = row.amount() != null && row.amount().compareTo(target.getValue()) == 0;
            // Cho phép retry bản API cũ để bổ sung accounting lần đầu. Đã chụp/cập nhật kế toán rồi mà
            // tiền lại khác thì phải đối soát, giữ cùng nguyên tắc không ghi đè giá đã chốt của bước 1.
            if (row.snapshotCaptured() && !sameAmount) {
                throw invalidAccounting(location, "accounting_conflict", row.type(), row.account(),
                        ProductionCostErrors.value(row.amount()), ProductionCostErrors.value(target.getValue()));
            }
            AccountingChange change = new AccountingChange(row.id(), row.transactionId(),
                    row.version() == null ? 0L : row.version(), target.getValue());
            if (!row.snapshotCaptured()) {
                snapshots.add(change);
            }
            if (!sameAmount) {
                updates.add(change);
            }
        }
    }

    private static BusinessException invalidAccounting(String location, String reason, Object... arguments) {
        return new BusinessException(ProductionCostValidation.ACCOUNTING_INVALID, location,
                ProductionCostErrors.message(reason, arguments));
    }
}
