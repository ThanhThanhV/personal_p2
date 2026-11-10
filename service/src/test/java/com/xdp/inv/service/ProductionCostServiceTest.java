package com.xdp.inv.service;

import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.inv.dto.ProductionCostData.Accounting;
import com.xdp.inv.dto.ProductionCostData.AccountingChange;
import com.xdp.inv.dto.ProductionCostData.AccountingPlan;
import com.xdp.inv.dto.ProductionCostData.Change;
import com.xdp.inv.dto.ProductionCostData.Header;
import com.xdp.inv.dto.ProductionCostData.HeaderMatch;
import com.xdp.inv.dto.ProductionCostData.Line;
import com.xdp.inv.repository.ProductionCostRepository;
import com.xdp.inv.service.RedisLockService;
import com.xdp.inv.service.header.InvHeaderWriter.Patch;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.ProductionCostUpdateResult;
import com.xdp.scm_inv.sdk.dto.request.ProductionCostUpdateRequest;
import com.xdp.scm_inv.sdk.dto.request.ProductionTransactionCostRequest;
import com.xdp.scm_inv.sdk.utils.ProductionCostValidation;
import jakarta.validation.Validation;
import jakarta.validation.ValidatorFactory;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.atMostOnce;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

public class ProductionCostServiceTest {

    private static final ValidatorFactory VALIDATORS = Validation.buildDefaultValidatorFactory();
    private final ProductionCostRepository repository = mock(ProductionCostRepository.class);
    private final RedisLockService locks = mock(RedisLockService.class);
    private final ProductionCostService service = new ProductionCostService(
            repository, locks, VALIDATORS.getValidator(), mock(MdInventoryCatalog.class));
    private final RequestContext context = RequestContext.builder().companyId(137L).requester("costing")
            .requestTime(Instant.parse("2026-10-30T03:00:00Z")).build();

    @AfterAll
    static void closeValidators() {
        VALIDATORS.close();
    }

    @Test
    void snapshotsPrecedeBatchUpdatesAndHeaderTotalIncludesUnselectedLines() {
        fixture(header("GR", "GR-PROD", 1, false, false), List.of(
                line(11L, 99L, "2.5", null, null), line(12L, 100L, "3", "7", "21")));

        List<ProductionCostUpdateResult> results = service.updateCosts(context, List.of(request("1997")));

        assertThat(results).singleElement().satisfies(result -> {
            assertThat(result.getUpdatedTransactions()).isEqualTo(1);
            assertThat(result.getTotalAmount()).isEqualByComparingTo("5013.5");
            assertThat(result.getUpdatedAccountingRows()).isEqualTo(2);
        });
        ArgumentCaptor<List<Change>> changes = changeCaptor();
        InOrder order = inOrder(repository, locks);
        order.verify(repository).resolveHeaders(any(), anyList());
        order.verify(locks).acquireItemLocksUntilTransactionCompletion(anyList());
        order.verify(repository).lockHeaders(any(), anyList());
        order.verify(repository).lockLines(any(), anyList());
        order.verify(repository).lockAccountings(any(), anyList());
        order.verify(repository).insertSnapshots(any(), any(), changes.capture());
        order.verify(repository).snapshotAccountings(any(), anyList());
        order.verify(repository).updateCosts(any(), anyList());
        order.verify(repository).updateAccountings(any(), anyList());
        order.verify(repository).updateHeaderTotals(any(), anyList());
        assertThat(changes.getValue()).singleElement().satisfies(change -> {
            assertThat(change.totalAmount()).isEqualByComparingTo("4992.5");
            assertThat(change.version()).isEqualTo(0L);
        });
        ArgumentCaptor<List<Patch>> patches = patchCaptor();
        verify(repository).updateHeaderTotals(any(), patches.capture());
        assertThat(patches.getValue()).singleElement().satisfies(patch -> {
            assertThat(patch.version()).isEqualTo(3L);
            assertThat(patch.fields()).containsOnlyKeys("total_amount");
        });
    }

    @Test
    void allSplitRowsForTheSameSourceArePricedAndRoundedUsingReceiptQuantity() {
        fixture(header("GR", "GR-PROD", 1, false, false), List.of(
                line(11L, 99L, "0.5", null, null), line(12L, 99L, "2", null, null)));

        List<ProductionCostUpdateResult> results = service.updateCosts(context, List.of(request("1.000001")));

        assertThat(results.getFirst().getUpdatedTransactions()).isEqualTo(2);
        assertThat(results.getFirst().getTotalAmount()).isEqualByComparingTo("2.500003");
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {" ", "\t "})
    void omittedOrBlankTypeResolvesEverySplitRowWithoutMutatingTheInput(String refType) {
        fixture(header("GR", "GR-PROD", 1, false, false), List.of(
                sourceLine(11L, "STORED-SOURCE", 88L), sourceLine(12L, "STORED-SOURCE", 88L)));
        ProductionCostUpdateRequest request = request("1997");
        request.getTransactions().getFirst().setRefType(refType);

        List<ProductionCostUpdateResult> results = service.updateCosts(context, List.of(request));

        assertThat(results.getFirst().getUpdatedTransactions()).isEqualTo(2);
        assertThat(results.getFirst().getTotalAmount()).isEqualByComparingTo("7988");
        ArgumentCaptor<List<Change>> changes = changeCaptor();
        verify(repository).insertSnapshots(any(), any(), changes.capture());
        assertThat(changes.getValue()).extracting(Change::id).containsExactly(11L, 12L);
        assertThat(request.getTransactions().getFirst().getRefType()).isEqualTo(refType);
    }

    @Test
    void missingTypeWithMultipleStoredTypesRejectsAllRowsBeforeAnyWrite() {
        fixture(header("GR", "GR-PROD", 1, false, false), List.of(
                sourceLine(11L, "MRP-INV-REQ", 88L), sourceLine(12L, "OTHER-SOURCE", 88L)));
        ProductionCostUpdateRequest request = request("1997");
        request.getTransactions().getFirst().setRefType(null);

        expectError(ProductionCostValidation.REFERENCE_AMBIGUOUS, List.of(request));

        noWrites();
    }

    @Test
    void optionalTypeIsInferredAfterOrderFilteringAndExplicitTypeSelectsOnlyItsSource() {
        fixture(header("GR", "GR-PROD", 1, false, false), List.of(
                sourceLine(11L, "MRP-INV-REQ", 88L), sourceLine(12L, "OTHER-SOURCE", 89L)));
        ProductionCostUpdateRequest inferred = request("1997");
        inferred.getTransactions().getFirst().setRefType(null);
        ProductionCostUpdateRequest explicit = request("1997");
        explicit.getTransactions().getFirst().setRefType(" OTHER-SOURCE ");
        explicit.getTransactions().getFirst().setPrdOrdId(null);
        explicit.getTransactions().getFirst().setPrdOrdCode(null);

        assertThat(service.updateCosts(context, List.of(inferred)).getFirst().getUpdatedTransactions()).isEqualTo(1);
        assertThat(service.updateCosts(context, List.of(explicit)).getFirst().getUpdatedTransactions()).isEqualTo(1);
        ArgumentCaptor<List<Change>> changes = changeCaptor();
        verify(repository, times(2)).insertSnapshots(any(), any(), changes.capture());
        assertThat(changes.getAllValues().getFirst()).extracting(Change::id).containsExactly(11L);
        assertThat(changes.getAllValues().getLast()).extracting(Change::id).containsExactly(12L);
    }

    @Test
    void aSingleLegacySourceWithoutStoredTypeCanBeMatchedWithoutInventingMetadata() {
        fixture(header("GR", "GR-PROD", 1, false, false), List.of(sourceLine(11L, null, 88L)));
        ProductionCostUpdateRequest request = request("1997");
        request.getTransactions().getFirst().setRefType(null);

        assertThat(service.updateCosts(context, List.of(request)).getFirst().getUpdatedTransactions()).isEqualTo(1);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {" ", "\t "})
    void explicitTypeFindsLegacyRowsWithMissingStoredTypeAndFallsBackToTheHeaderOrder(String storedType) {
        Line legacy = new Line(11L, 1L, 0L, 99L, storedType, null, null,
                new BigDecimal("100"),
                null, BigDecimal.ZERO, false, null, null, "FG-01", "Thành phẩm thử nghiệm", "BOX", null);
        fixture(header("GR", "GR-PROD", 1, false, false), List.of(legacy));
        ProductionCostUpdateRequest request = request("3119.6742");

        List<ProductionCostUpdateResult> result = service.updateCosts(context, List.of(request));

        assertThat(result).singleElement().satisfies(receipt -> {
            assertThat(receipt.getUpdatedTransactions()).isEqualTo(1);
            assertThat(receipt.getUpdatedAccountingRows()).isEqualTo(2);
            assertThat(receipt.getTotalAmount()).isEqualByComparingTo("311967.420000");
        });
        assertThat(request.getTransactions().getFirst().getRefType()).isEqualTo("MRP-INV-REQ");
        ArgumentCaptor<List<Change>> changes = changeCaptor();
        verify(repository).insertSnapshots(any(), any(), changes.capture());
        assertThat(changes.getValue()).singleElement()
                .satisfies(change -> assertThat(change.request().getRefType()).isEqualTo("MRP-INV-REQ"));
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"MRP-INV-REQ"})
    void typedAndLegacySplitRowsAreBothUpdatedWhenOnlyOneKnownTypeExists(String requestedType) {
        fixture(header("GR", "GR-PROD", 1, false, false), List.of(
                sourceLine(11L, null, 88L), sourceLine(12L, "MRP-INV-REQ", 88L)));
        ProductionCostUpdateRequest request = request("1997");
        request.getTransactions().getFirst().setRefType(requestedType);

        assertThat(service.updateCosts(context, List.of(request))).singleElement().satisfies(receipt -> {
            assertThat(receipt.getUpdatedTransactions()).isEqualTo(2);
            assertThat(receipt.getUpdatedAccountingRows()).isEqualTo(4);
            assertThat(receipt.getTotalAmount()).isEqualByComparingTo("7988");
        });
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"MRP-INV-REQ", "OTHER-SOURCE"})
    void conflictingKnownTypesAlongsideLegacyRowsRejectAllChangesEvenWithAnExactMatch(String requestedType) {
        fixture(header("GR", "GR-PROD", 1, false, false), List.of(sourceLine(11L, null, 88L),
                sourceLine(12L, "MRP-INV-REQ", 88L), sourceLine(13L, "OTHER-SOURCE", 88L)));
        ProductionCostUpdateRequest request = request("1997");
        request.getTransactions().getFirst().setRefType(requestedType);

        expectError(ProductionCostValidation.REFERENCE_AMBIGUOUS, List.of(request));

        noWrites();
    }

    @Test
    void explicitTypeDoesNotAssignALegacyRowToAnotherKnownSourceOrIgnoreAMismatchedOrder() {
        fixture(header("GR", "GR-PROD", 1, false, false), List.of(
                sourceLine(11L, null, 88L), sourceLine(12L, "OTHER-SOURCE", 88L)));
        expectError(ProductionCostValidation.REFERENCE_AMBIGUOUS, List.of(request("1997")));
        fixture(header("GR", "GR-PROD", 1, false, false), List.of(sourceLine(11L, null, 89L)));
        expectError(ProductionCostValidation.LINE_NOT_FOUND, List.of(request("1997")));
        noWrites();
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {" ", "\t "})
    void missingLineTypeUsesHeaderTypeAndNullableOrderFieldsDoNotBlockPricing(String storedType) {
        fixture(headerWithSource("MRP-INV-REQ"), List.of(sourceLine(11L, storedType, 88L)));
        ProductionCostUpdateRequest request = request("1997");
        request.getTransactions().getFirst().setPrdOrdId(null);
        request.getTransactions().getFirst().setPrdOrdCode(null);

        assertThat(service.updateCosts(context, List.of(request))).singleElement().satisfies(receipt -> {
            assertThat(receipt.getUpdatedTransactions()).isEqualTo(1);
            assertThat(receipt.getUpdatedAccountingRows()).isEqualTo(2);
        });
    }

    @Test
    void aKnownHeaderTypeMustMatchWhenLineTypeIsMissing() {
        fixture(headerWithSource("OTHER-SOURCE"), List.of(sourceLine(11L, null, 88L)));

        expectError(ProductionCostValidation.LINE_NOT_FOUND, List.of(request("1997")));

        noWrites();
    }

    @Test
    void storedLineTypeHasPriorityOverHeaderAndOmittedTypeStillRejectsDifferentEffectiveSources() {
        fixture(headerWithSource("OTHER-SOURCE"), List.of(sourceLine(11L, "MRP-INV-REQ", 88L)));
        assertThat(service.updateCosts(context, List.of(request("1997"))).getFirst().getUpdatedTransactions())
                .isEqualTo(1);

        fixture(headerWithSource("MRP-INV-REQ"), List.of(sourceLine(11L, null, 88L),
                sourceLine(12L, "OTHER-SOURCE", 88L)));
        ProductionCostUpdateRequest request = request("1997");
        request.getTransactions().getFirst().setRefType(null);
        expectError(ProductionCostValidation.REFERENCE_AMBIGUOUS, List.of(request));
    }

    @ParameterizedTest
    @ValueSource(ints = {2, 3, 4, 5})
    void nonApprovedHeadersFailBeforeReadingOrWritingLines(int status) {
        fixture(header("GR", "GR-PROD", status, false, false), List.of());

        expectError(ProductionCostValidation.HEADER_INVALID, List.of(request("1997")));

        verify(repository, never()).lockLines(any(), anyList());
        noWrites();
    }

    @Test
    void wrongTypeCanceledAndPendingCancellationAreRejected() {
        for (Header header : List.of(header("GI", "GR-PROD", 1, false, false),
                header("GR", "GR-PO", 1, false, false), header("GR", "GR-PROD", 1, true, false),
                header("GR", "GR-PROD", 1, false, true))) {
            fixture(header, List.of());
            expectError(ProductionCostValidation.HEADER_INVALID, List.of(request("1997")));
        }
        noWrites();
    }

    @ParameterizedTest
    @ValueSource(strings = {"0", "-1", "1.0000001", "100000000000000000000000000000000"})
    void invalidCostFailsBeforeAnyDatabaseOrLockIo(String price) {
        expectError(ProductionCostValidation.INVALID_REQUEST, List.of(request(price)));
        verifyNoInteractions(repository, locks);
    }

    @Test
    void emptySelectorsAndNullNestedEntriesFailAtTheServiceBoundary() {
        ProductionCostUpdateRequest request = request("1997");
        request.setInvHeaderCode(null);
        expectError(ProductionCostValidation.INVALID_REQUEST, List.of(request));
        request.setProductionOrderId(88L);
        List<ProductionTransactionCostRequest> entries = new ArrayList<>();
        entries.add(null);
        request.setTransactions(entries);
        expectError(ProductionCostValidation.INVALID_REQUEST, List.of(request));
        verifyNoInteractions(repository, locks);
    }

    @Test
    void wrongOrderAndReferenceDoNotMatchEvenIfReceiptMatches() {
        fixture(header("GR", "GR-PROD", 1, false, false), List.of(line(11L, 99L, "2", null, null)));
        ProductionCostUpdateRequest request = request("1997");
        request.getTransactions().getFirst().setPrdOrdId(777L);
        expectError(ProductionCostValidation.LINE_NOT_FOUND, List.of(request));
        request.getTransactions().getFirst().setPrdOrdId(88L);
        request.getTransactions().getFirst().setRefType("OTHER");
        expectError(ProductionCostValidation.LINE_NOT_FOUND, List.of(request));
        noWrites();
    }

    @Test
    void duplicateTargetAndMissingSecondSourceRejectTheWholeBatchBeforeSnapshots() {
        fixture(header("GR", "GR-PROD", 1, false, false), List.of(line(11L, 99L, "2", null, null)));
        ProductionCostUpdateRequest request = request("1997");
        request.setTransactions(List.of(cost("1997"), cost("1997")));
        expectError(ProductionCostValidation.DUPLICATE_LINE, List.of(request));
        ProductionTransactionCostRequest missing = cost("1997");
        missing.setRefId(123L);
        request.setTransactions(List.of(cost("1997"), missing));
        expectError(ProductionCostValidation.LINE_NOT_FOUND, List.of(request));
        noWrites();
    }

    @Test
    void storedZeroCostIsAlreadyPricedAndCannotBeSilentlyOverwritten() {
        fixture(header("GR", "GR-PROD", 1, false, false), List.of(line(11L, 99L, "2", "0", "0")));
        expectError(ProductionCostValidation.ALREADY_PRICED, List.of(request("1997")));
        noWrites();
    }

    @Test
    void samePriceFromAnEarlierSnapshotIsANoOpButDifferentPriceFails() {
        Line alreadyApplied = new Line(11L, 1L, 1L, 99L, "MRP-INV-REQ", 88L,
                "PRO-88", new BigDecimal("2"),
                new BigDecimal("1997"), new BigDecimal("3994"), true, new BigDecimal("1997"), new BigDecimal("3994"),
                "FG-01", "Thành phẩm thử nghiệm", "BOX", null);
        fixture(header("GR", "GR-PROD", 1, false, false), List.of(alreadyApplied));

        List<ProductionCostUpdateResult> result = service.updateCosts(context, List.of(request("1997.0")));

        assertThat(result.getFirst().getUpdatedTransactions()).isZero();
        assertThat(result.getFirst().getUnchangedTransactions()).isEqualTo(1);
        expectError(ProductionCostValidation.ALREADY_PRICED, List.of(request("1998")));
        noWrites();
    }

    @Test
    void quantityAndAmountOverflowRejectBeforeSnapshots() {
        fixture(header("GR", "GR-PROD", 1, false, false), List.of(line(11L, 99L, "0", null, null)));
        expectError(ProductionCostValidation.QUANTITY_INVALID, List.of(request("1997")));
        fixture(header("GR", "GR-PROD", 1, false, false),
                List.of(line(11L, 99L, "100000000000000000000000000000000", null, null)));
        expectError(ProductionCostValidation.AMOUNT_OVERFLOW, List.of(request("1997")));
        noWrites();
    }

    @Test
    void unresolvedSelectorFailsWithoutAcquiringLocks() {
        when(repository.resolveHeaders(any(), anyList())).thenReturn(List.of());
        expectError(ProductionCostValidation.HEADER_NOT_FOUND, List.of(request("1997")));
        verifyNoInteractions(locks);
        noWrites();
    }

    @Test
    void batchLimitsFailBeforeAnyIoAndOversizedResolvedDataFailsBeforeWriting() {
        expectError(ProductionCostValidation.LIMIT_EXCEEDED, Collections.nCopies(101, request("1997")));
        ProductionCostUpdateRequest first = request("1997");
        first.setTransactions(Collections.nCopies(600, cost("1997")));
        expectError(ProductionCostValidation.LIMIT_EXCEEDED, List.of(first, first));
        verifyNoInteractions(repository, locks);

        fixture(header("GR", "GR-PROD", 1, false, false),
                Collections.nCopies(10001, line(11L, 99L, "1", null, null)));
        expectError(ProductionCostValidation.LIMIT_EXCEEDED, List.of(request("1997")));
        noWrites();
    }

    @Test
    void bothSidesUseActualLineAmountAndSnapshotsPreserveTheirOriginalNullAndZero() {
        Accounting debit = account(110L, "DEBIT", null, false);
        Accounting credit = account(111L, "CREDIT", "0", false);

        AccountingPlan plan = plan(List.of(debit, credit));

        assertThat(plan.snapshots()).extracting(AccountingChange::id).containsExactly(110L, 111L);
        assertThat(plan.updates()).hasSize(2).allSatisfy(change -> {
            assertThat(change.amount()).isEqualByComparingTo("3994");
            assertThat(change.version()).isEqualTo(3L);
        });
        assertThat(debit.amount()).isNull();
        assertThat(credit.amount()).isZero();
    }

    @Test
    void correctPreviouslyCapturedPairIsANoOp() {
        AccountingPlan plan = plan(List.of(
                account(110L, "DEBIT", "3994.000000", true), account(111L, "CREDIT", "3994", true)));

        assertThat(plan.updates()).isEmpty();
        assertThat(plan.snapshots()).isEmpty();
    }

    @Test
    void uncapturedCorrectPairStillGetsABeforeSnapshotWithoutIncreasingAccountingVersions() {
        AccountingPlan plan = plan(List.of(
                account(110L, "debit", "3994", false), account(111L, "credit", "3994", false)));

        assertThat(plan.snapshots()).hasSize(2);
        assertThat(plan.updates()).isEmpty();
    }

    @Test
    void aSingleStaleSideCanBeRepairedWithoutTouchingTheAlreadyCorrectSide() {
        AccountingPlan plan = plan(List.of(
                account(110L, "DEBIT", "3994", false), account(111L, "CREDIT", "0", false)));

        assertThat(plan.snapshots()).hasSize(2);
        assertThat(plan.updates()).extracting(AccountingChange::id).containsExactly(111L);
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 1, 3})
    void missingOrSplitPairsAreRejectedInsteadOfMultiplyingTheFullAmount(int count) {
        List<Accounting> rows = List.of(account(110L, "DEBIT", "0", false),
                account(111L, "CREDIT", "0", false), account(112L, "DEBIT", "0", false));

        expectInvalid(rows.subList(0, count));
    }

    @Test
    void unknownSideAndPreviouslyCapturedConflictingAmountAreRejected() {
        expectInvalid(List.of(account(110L, "OTHER", "0", false), account(111L, "CREDIT", "0", false)));
        expectInvalid(List.of(account(110L, "DEBIT", "10", true), account(111L, "CREDIT", "3994", true)));
    }

    private void fixture(Header header, List<Line> lines) {
        when(repository.resolveHeaders(any(), anyList())).thenReturn(List.of(new HeaderMatch(0, 1L)));
        when(repository.lockHeaders(any(), anyList())).thenReturn(List.of(header));
        when(repository.lockLines(any(), anyList())).thenReturn(lines);
        when(repository.lockAccountings(any(), anyList())).thenAnswer(call -> {
            List<Long> transactionIds = call.getArgument(1);
            return lines.stream().filter(line -> transactionIds.contains(line.id()))
                    .flatMap(line -> Stream.of(
                            accounting(line.id() * 10, line.id(), "DEBIT", line.totalAmount(), line.snapshotExists()),
                            accounting(line.id() * 10 + 1, line.id(), "CREDIT", line.totalAmount(),
                                    line.snapshotExists())))
                    .toList();
        });
    }

    private Header header(String transaction, String type, int status,
                                        boolean canceled, boolean cancellation) {
        return new Header(1L, "GR-TEST", 3L, transaction, type, status, canceled, null,
                88L, "PRO-88", BigDecimal.ZERO, cancellation);
    }

    private Header headerWithSource(String refType) {
        return new Header(1L, "GR-TEST", 3L, "GR", "GR-PROD", 1, false, refType,
                88L, "PRO-88", BigDecimal.ZERO, false);
    }

    private Line line(Long id, Long refId, String quantity, String unitCost, String amount) {
        return new Line(id, 1L, 0L, refId, "MRP-INV-REQ", null, null, new BigDecimal(quantity),
                unitCost == null ? null : new BigDecimal(unitCost), amount == null ? null : new BigDecimal(amount),
                false, null, null, "FG-01", "Thành phẩm thử nghiệm", "BOX", null);
    }

    private Line sourceLine(Long id, String refType, Long orderId) {
        return new Line(id, 1L, 0L, 99L, refType, orderId, "PRO-" + orderId, new BigDecimal("2"),
                null, null, false, null, null, "FG-01", "Thành phẩm thử nghiệm", "BOX", null);
    }

    private Accounting accounting(Long id, Long transactionId, String type, BigDecimal amount,
                                                    boolean captured) {
        return new Accounting(id, transactionId, 0L, null, type, "155", amount, captured);
    }

    public static ProductionCostUpdateRequest request(String price) {
        ProductionCostUpdateRequest request = new ProductionCostUpdateRequest();
        request.setInvHeaderCode("GR-TEST");
        request.setTransactions(List.of(cost(price)));
        return request;
    }

    public static ProductionTransactionCostRequest cost(String price) {
        ProductionTransactionCostRequest cost = new ProductionTransactionCostRequest();
        cost.setRefId(99L);
        cost.setRefType("MRP-INV-REQ");
        cost.setPrdOrdId(88L);
        cost.setPrdOrdCode("PRO-88");
        cost.setUnitCost(new BigDecimal(price));
        return cost;
    }

    private void expectError(ProductionCostValidation validation, List<ProductionCostUpdateRequest> requests) {
        assertThatThrownBy(() -> service.updateCosts(context, requests)).isInstanceOfSatisfying(BusinessException.class,
                failure -> assertThat(failure.getCode()).isEqualTo(validation.getCode()));
    }

    private void noWrites() {
        verify(repository, never()).insertSnapshots(any(), any(), anyList());
        verify(repository, never()).updateCosts(any(), anyList());
        verify(repository, never()).updateHeaderTotals(any(), anyList());
        verify(repository, never()).snapshotAccountings(any(), anyList());
        verify(repository, never()).updateAccountings(any(), anyList());
    }

    private ArgumentCaptor<List<Change>> changeCaptor() {
        return ArgumentCaptor.captor();
    }

    private ArgumentCaptor<List<Patch>> patchCaptor() {
        return ArgumentCaptor.captor();
    }

    private AccountingPlan plan(List<Accounting> accountings) {
        fixture(header("GR", "GR-PROD", 1, false, false), List.of(line(11L, 99L, "2", null, null)));
        when(repository.lockAccountings(any(), anyList())).thenReturn(accountings);

        service.updateCosts(context, List.of(request("1997")));

        ArgumentCaptor<List<AccountingChange>> snapshots = ArgumentCaptor.captor();
        ArgumentCaptor<List<AccountingChange>> updates = ArgumentCaptor.captor();
        verify(repository, atMostOnce()).snapshotAccountings(any(), snapshots.capture());
        verify(repository, atMostOnce()).updateAccountings(any(), updates.capture());
        return new AccountingPlan(
                snapshots.getAllValues().isEmpty() ? List.of() : snapshots.getValue(),
                updates.getAllValues().isEmpty() ? List.of() : updates.getValue());
    }

    private Accounting account(Long id, String type, String amount, boolean captured) {
        return new Accounting(id, 11L, 3L, null, type, "DEBIT".equalsIgnoreCase(type) ? "155" : "154",
                amount == null ? null : new BigDecimal(amount), captured);
    }

    private void expectInvalid(List<Accounting> accountings) {
        assertThatThrownBy(() -> plan(accountings)).isInstanceOfSatisfying(BusinessException.class,
                failure -> assertThat(failure.getCode())
                        .isEqualTo(ProductionCostValidation.ACCOUNTING_INVALID.getCode()));
        noWrites();
    }
}
