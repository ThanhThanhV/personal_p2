package com.xdp.inv.controller;

import com.xdp.inv.integration.MdInventoryCatalog;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.xdp.inv.dto.ProductionCostData.Accounting;
import com.xdp.inv.dto.ProductionCostData.Header;
import com.xdp.inv.dto.ProductionCostData.HeaderMatch;
import com.xdp.inv.dto.ProductionCostData.Line;
import com.xdp.inv.repository.ProductionCostRepository;
import com.xdp.inv.service.ProductionCostService;
import com.xdp.inv.service.ProductionCostServiceTest;
import com.xdp.inv.service.RedisLockService;
import com.xdp.lib.exceptions.GlobalExceptionHandler;
import com.xdp.lib.utils.MessageContext;
import com.xdp.lib.utils.StaticContextAccessor;
import com.xdp.scm_inv.sdk.dto.request.ProductionCostUpdateRequest;
import com.xdp.scm_inv.sdk.dto.request.ProductionTransactionCostRequest;
import jakarta.validation.Validation;
import jakarta.validation.ValidatorFactory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.MockedStatic;
import org.springframework.context.support.ResourceBundleMessageSource;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.math.BigDecimal;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** REST thật qua service/validation/message VI; chỉ mock I/O. Assert nội dung mà người dùng thực sự nhận được. */
class ProductionCostErrorContractTest {

    private final ProductionCostRepository repository = mock(ProductionCostRepository.class);
    private final RedisLockService locks = mock(RedisLockService.class);
    private ValidatorFactory validators;
    private MockedStatic<MessageContext> messages;
    private MockedStatic<StaticContextAccessor> beans;
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        ResourceBundleMessageSource source = new ResourceBundleMessageSource();
        source.setBasename("language/message");
        source.setDefaultEncoding("UTF-8");
        Locale locale = Locale.forLanguageTag("vi");
        messages = mockStatic(MessageContext.class);
        messages.when(() -> MessageContext.getMessage(anyString(), any(Object[].class)))
                .thenAnswer(call -> source.getMessage(call.getArgument(0), call.getArgument(1),
                        call.getArgument(0), locale));
        messages.when(() -> MessageContext.getMessage(anyString()))
                .thenAnswer(call -> source.getMessage(call.getArgument(0), null, call.getArgument(0), locale));
        GlobalExceptionHandler handler = mock(GlobalExceptionHandler.class);
        when(handler.getPrefix()).thenReturn("SCM-INV");
        when(handler.getSeparate()).thenReturn("-");
        beans = mockStatic(StaticContextAccessor.class);
        beans.when(() -> StaticContextAccessor.getBean(GlobalExceptionHandler.class)).thenReturn(handler);

        validators = Validation.buildDefaultValidatorFactory();
        ProductionCostService service = new ProductionCostService(repository, locks, validators.getValidator(), mock(MdInventoryCatalog.class));
        mvc = MockMvcBuilders.standaloneSetup(new ProductionCostController(service)).build();
        when(repository.resolveHeaders(any(), anyList())).thenReturn(List.of(new HeaderMatch(0, 1L)));
        when(repository.lockHeaders(any(), anyList())).thenReturn(List.of(header(1)));
        when(repository.lockLines(any(), anyList())).thenReturn(List.of(line("2", "0")));
        when(repository.lockAccountings(any(), anyList())).thenReturn(List.of(
                new Accounting(110L, 11L, 0L, null, "DEBIT", "155", BigDecimal.ZERO, false),
                new Accounting(111L, 11L, 0L, null, "CREDIT", "154", BigDecimal.ZERO, false)));
    }

    @AfterEach
    void tearDown() {
        beans.close();
        messages.close();
        validators.close();
    }

    @Test
    void existingPriceShowsReceiptItemAndBothCostsOnOneCommaSeparatedLine() throws Exception {
        String message = error(List.of(ProductionCostServiceTest.request("1997")), "PROD_COST_007");

        assertThat(message).contains("Phiếu: GR-TEST, Lệnh sản xuất: PRO-88, Hàng: FG-01 - Thành phẩm thử nghiệm, ",
                "Đơn giá hiện tại: 0, Đơn giá bổ sung: 1997, ", "kể cả giá bằng 0", "chưa ghi đè giá",
                "Chưa cập nhật phiếu nào trong lô này");
    }

    @Test
    void knownItemNameIsShownWithoutAMissingCodePlaceholder() throws Exception {
        when(repository.lockLines(any(), anyList())).thenReturn(List.of(new Line(11L, 1L, 0L, 99L,
                "MRP-INV-REQ", null, null, new BigDecimal("2"), BigDecimal.ZERO, BigDecimal.ZERO,
                false, null, null, null, "Thành phẩm thử nghiệm", "BOX", null)));

        String message = error(List.of(ProductionCostServiceTest.request("1997")), "PROD_COST_007");

        assertThat(message).contains("Phiếu: GR-TEST, Lệnh sản xuất: PRO-88, Hàng: Thành phẩm thử nghiệm, ")
                .doesNotContain("chưa xác định -");
    }

    @Test
    void minimalJsonWithoutTypeOrOrderResolvesStoredSourceAndReturnsTheRecalculatedTotal() throws Exception {
        when(repository.lockLines(any(), anyList())).thenReturn(List.of(line("2", null)));

        mvc.perform(post("/inv-header/production-costs").header("cid", "137").header("uid", "cost-error-test")
                        .contentType(MediaType.APPLICATION_JSON).content("""
                                [{"invHeaderCode":"GR-TEST","transactions":[{"unitCost":1997,"refId":99}]}]
                                """))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data[0].invHeaderCode").value("GR-TEST"))
                .andExpect(jsonPath("$.data[0].updatedTransactions").value(1))
                .andExpect(jsonPath("$.data[0].updatedAccountingRows").value(2))
                .andExpect(jsonPath("$.data[0].totalAmount").value(3994));
        verify(repository).insertSnapshots(any(), any(), anyList());
        verify(repository).updateCosts(any(), anyList());
        verify(repository).updateHeaderTotals(any(), anyList());
    }

    @ParameterizedTest
    @ValueSource(strings = {"unitCost", "refId", "selector"})
    void missingRequiredFieldsAreExplainedBeforeAnyIoInsteadOfGuessingAPriceOrSource(String field) throws Exception {
        ProductionCostUpdateRequest request = ProductionCostServiceTest.request("1997");
        request.getTransactions().getFirst().setRefType(null);
        switch (field) {
            case "unitCost" -> request.getTransactions().getFirst().setUnitCost(null);
            case "refId" -> request.getTransactions().getFirst().setRefId(null);
            case "selector" -> request.setInvHeaderCode(null);
            default -> throw new IllegalArgumentException(field);
        }

        String message = error(List.of(request), "PROD_COST_001");

        assertThat(message).contains("Mục phiếu: 1");
        if (!"selector".equals(field)) {
            assertThat(message).contains("Dòng giá: 1");
        }
        verifyNoInteractions(repository, locks);
    }

    @Test
    void ambiguousSourceNamesTheItemsToCheckWithoutTechnicalReferences() throws Exception {
        Line other = new Line(12L, 1L, 0L, 99L, "OTHER-SOURCE", 88L, "PRO-88",
                new BigDecimal("2"),
                null, BigDecimal.ZERO, false, null, null, "FG-02", "Thành phẩm khác", "BOX", null);
        when(repository.lockLines(any(), anyList()))
                .thenReturn(List.of(line(11L, "2", null), line(13L, "3", null), line(14L, "4", null), other));
        ProductionCostUpdateRequest request = ProductionCostServiceTest.request("1997");
        request.getTransactions().getFirst().setRefType(null);

        String message = error(List.of(request), "PROD_COST_012");

        assertThat(message).contains("GR-TEST", "Lệnh sản xuất: PRO-88, ", "Có nhiều dòng nguồn phù hợp",
                "FG-01 - Thành phẩm thử nghiệm", "FG-02 - Thành phẩm khác", "chọn cụ thể phiếu, lệnh sản xuất và hàng");
    }

    @Test
    void legacyLineWithExplicitTypeAndHeaderOrderCanBePricedThroughRest() throws Exception {
        when(repository.lockLines(any(), anyList())).thenReturn(List.of(new Line(11L, 1L, 0L, 99L, null,
                null, null, new BigDecimal("100"), null, BigDecimal.ZERO, false, null, null,
                "FG-01", "Thành phẩm thử nghiệm", "BOX", null)));

        mvc.perform(post("/inv-header/production-costs").header("cid", "137").header("uid", "legacy-test")
                        .contentType(MediaType.APPLICATION_JSON).content(new ObjectMapper().writeValueAsString(
                                List.of(ProductionCostServiceTest.request("3119.6742")))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].updatedTransactions").value(1))
                .andExpect(jsonPath("$.data[0].updatedAccountingRows").value(2))
                .andExpect(jsonPath("$.data[0].totalAmount").value(311967.42));
        verify(repository).insertSnapshots(any(), any(), anyList());
        verify(repository).updateAccountings(any(), anyList());
    }

    @Test
    void nonPositiveQuantityNamesTheItemAndActualQuantityAndUnit() throws Exception {
        when(repository.lockLines(any(), anyList())).thenReturn(List.of(line("-2", null)));

        String message = error(List.of(ProductionCostServiceTest.request("1997")), "PROD_COST_008");

        assertThat(message).contains("GR-TEST", "FG-01 - Thành phẩm thử nghiệm", "-2 BOX", "phải lớn hơn 0");
    }

    @Test
    void missingAccountingPairNamesTheReceiptItemAndActualSidesToFix() throws Exception {
        when(repository.lockLines(any(), anyList())).thenReturn(List.of(line("2", null)));
        when(repository.lockAccountings(any(), anyList())).thenReturn(List.of(
                new Accounting(110L, 11L, 0L, null, "DEBIT", "155", BigDecimal.ZERO, false)));

        String message = error(List.of(ProductionCostServiceTest.request("1997")), "PROD_COST_013");

        assertThat(message).contains("GR-TEST", "FG-01 - Thành phẩm thử nghiệm",
                "1 vế Nợ, 0 vế Có", "đối soát đủ cặp Nợ/Có");
    }

    @Test
    void accountingChangedAfterSnapshotExplainsTheExactAccountAndOldAndRequiredAmounts() throws Exception {
        when(repository.lockLines(any(), anyList())).thenReturn(List.of(line("2", null)));
        when(repository.lockAccountings(any(), anyList())).thenReturn(List.of(
                new Accounting(110L, 11L, 0L, null, "DEBIT", "155", new BigDecimal("100"), true),
                new Accounting(111L, 11L, 0L, null, "CREDIT", "154", new BigDecimal("3994"), true)));

        String message = error(List.of(ProductionCostServiceTest.request("1997")), "PROD_COST_013");

        assertThat(message).contains("GR-TEST", "FG-01 - Thành phẩm thử nghiệm", "Tài khoản: 155",
                "Số tiền hiện tại: 100", "dòng cần là 3994", "đối soát bút toán");
    }

    @Test
    void snapshotConflictShowsPreviouslyAppliedCostAndTheStoredLineValues() throws Exception {
        when(repository.lockLines(any(), anyList())).thenReturn(List.of(new Line(11L, 1L, 1L, 99L,
                "MRP-INV-REQ", 88L, "PRO-88", new BigDecimal("2"), new BigDecimal("2000"),
                new BigDecimal("4000"), true, new BigDecimal("1997"), new BigDecimal("3994"),
                "FG-01", "Thành phẩm thử nghiệm", "BOX", null)));

        String message = error(List.of(ProductionCostServiceTest.request("1997")), "PROD_COST_007");

        assertThat(message).contains("FG-01 - Thành phẩm thử nghiệm", "Đơn giá hiện tại: 2000",
                "Đơn giá bổ sung: 1997", "bổ sung trước đó: 1997; thành tiền: 3994",
                "Thành tiền dòng đang lưu: 4000", "đối chiếu phiếu");
    }

    @Test
    void invalidCostIdentifiesTheSecondEntryFieldValueAndRuleBeforeDatabaseIo() throws Exception {
        ProductionCostUpdateRequest request = ProductionCostServiceTest.request("1997");
        ProductionTransactionCostRequest bad = ProductionCostServiceTest.cost("-5");
        bad.setRefId(100L);
        request.setTransactions(List.of(ProductionCostServiceTest.cost("1997"), bad));

        String message = error(List.of(request), "PROD_COST_001");

        assertThat(message).contains("GR-TEST", "Dòng giá: 2", "Đơn giá: -5",
                "Đơn giá phải lớn hơn 0", "6 chữ số thập phân").doesNotContain("transactions[1]", "unitCost");
        verifyNoInteractions(repository, locks);
    }

    @Test
    void missingSourceIdentifiesTheReceiptAndCostLineWithoutInventingAnItemName() throws Exception {
        ProductionCostUpdateRequest request = ProductionCostServiceTest.request("1997");
        request.getTransactions().getFirst().setRefId(777L);

        String message = error(List.of(request), "PROD_COST_005");

        assertThat(message).contains("GR-TEST", "Dòng giá: 1", "Không tìm thấy dòng hàng phù hợp trên phiếu nhập",
                "Hàng: chưa xác định", "Lệnh sản xuất: PRO-88").doesNotContain("FG-01", "Thành phẩm thử nghiệm");
    }

    @Test
    void emptyNestedEntryPointsToItsPositionWithoutDumpingPayloadObjects() throws Exception {
        ProductionCostUpdateRequest request = ProductionCostServiceTest.request("1997");
        request.setTransactions(Collections.singletonList(null));

        String message = error(List.of(request), "PROD_COST_001");

        assertThat(message).contains("GR-TEST", "Dòng giá: 1", "Danh sách dòng giá", "không rỗng")
                .doesNotContain("<list element>", "ProductionCostUpdateRequest");
        verifyNoInteractions(repository, locks);
    }

    @Test
    void missingSelectorExplainsWhichRequestNeedsReceiptOrOrderInformation() throws Exception {
        ProductionCostUpdateRequest request = ProductionCostServiceTest.request("1997");
        request.setInvHeaderCode(null);

        String message = error(List.of(request), "PROD_COST_001");

        assertThat(message).contains("Mục phiếu: 1", "Cần truyền mã phiếu nhập", "mã lệnh sản xuất");
        verifyNoInteractions(repository, locks);
    }

    @Test
    void unmatchedOrderIsReportedAsAReceiptLineIssueWithTheActualItemToCheck() throws Exception {
        ProductionCostUpdateRequest request = ProductionCostServiceTest.request("1997");
        request.getTransactions().getFirst().setPrdOrdCode("WRONG-ORDER");

        String message = error(List.of(request), "PROD_COST_005");

        assertThat(message).contains("Phiếu: GR-TEST, Lệnh sản xuất: PRO-88, ",
                "FG-01 - Thành phẩm thử nghiệm", "kiểm tra phiếu, lệnh sản xuất và hàng");
    }

    @Test
    void duplicatePriceEntryNamesTheItemAndPositionToRemove() throws Exception {
        when(repository.lockLines(any(), anyList())).thenReturn(List.of(line("2", null)));
        ProductionCostUpdateRequest request = ProductionCostServiceTest.request("1997");
        request.setTransactions(List.of(ProductionCostServiceTest.cost("1997"),
                ProductionCostServiceTest.cost("2000")));

        String message = error(List.of(request), "PROD_COST_006");

        assertThat(message).contains("GR-TEST", "FG-01 - Thành phẩm thử nghiệm", "Dòng giá 2 chọn trùng",
                "Chỉ gửi một đơn giá cho mỗi dòng hàng");
    }

    @Test
    void missingReceiptIncludesItsCodeInsteadOfOnlyAnArrayIndex() throws Exception {
        when(repository.resolveHeaders(any(), anyList())).thenReturn(List.of());
        ProductionCostUpdateRequest request = ProductionCostServiceTest.request("1997");
        request.setInvHeaderCode("GR-MISSING");

        String message = error(List.of(request), "PROD_COST_003");

        assertThat(message).contains("GR-MISSING", "Mục phiếu: 1", "Không tìm thấy phiếu nhập sản xuất đã duyệt",
                "trạng thái phê duyệt/hủy");
    }

    @Test
    void wrongApprovalStateIncludesTheActualStateAndReceipt() throws Exception {
        when(repository.lockHeaders(any(), anyList())).thenReturn(List.of(header(5)));

        String message = error(List.of(ProductionCostServiceTest.request("1997")), "PROD_COST_004");

        assertThat(message).contains("GR-TEST", "Trạng thái phiếu hiện tại", "(5)",
                "phiếu nhập sản xuất đã duyệt");
    }

    @Test
    void overflowNamesTheItemAndQuantityTimesCostThatCausedIt() throws Exception {
        when(repository.lockLines(any(), anyList()))
                .thenReturn(List.of(line("100000000000000000000000000000000", null)));

        String message = error(List.of(ProductionCostServiceTest.request("1997")), "PROD_COST_010");

        assertThat(message).contains("GR-TEST", "FG-01 - Thành phẩm thử nghiệm", "đơn giá bổ sung: 1997",
                "vượt giới hạn", "kiểm tra số lượng và đơn giá");
    }

    @Test
    void multipleReceiptsHaveOneBulletPerLineAndNoPartialWrites() throws Exception {
        twoReceipts("0", "0");

        String message = error(twoRequests(), "PROD_COST_014");

        assertThat(message.lines().toList()).hasSize(2);
        assertThat(message.lines().toList().getFirst()).startsWith("- Phiếu: GR-TEST, Lệnh sản xuất: PRO-88, ")
                .contains("Hàng: FG-01 - Thành phẩm thử nghiệm, Số lượng nhập: 0 BOX");
        assertThat(message.lines().toList().getLast()).startsWith("- Phiếu: GR-SECOND, Lệnh sản xuất: PRO-89, ")
                .contains("Hàng: FG-02 - Thành phẩm thứ hai, Đơn giá hiện tại: 0");
        verify(repository, never()).lockAccountings(any(), anyList());
    }

    @Test
    void missingReceiptsAreListedTogetherBeforeAnyLocks() throws Exception {
        when(repository.resolveHeaders(any(), anyList())).thenReturn(List.of());

        String message = error(twoRequests(), "PROD_COST_014");

        assertThat(message.lines().toList()).hasSize(2);
        assertThat(message).contains("Phiếu: GR-TEST, ", "Phiếu: GR-SECOND, ");
        verifyNoInteractions(locks);
        verify(repository, never()).lockHeaders(any(), anyList());
    }

    @Test
    void invalidCostsOnMultipleReceiptsAreListedBeforeDatabaseIo() throws Exception {
        List<ProductionCostUpdateRequest> requests = twoRequests();
        requests.getFirst().getTransactions().getFirst().setUnitCost(new BigDecimal("-5"));
        requests.getLast().getTransactions().getFirst().setUnitCost(BigDecimal.ZERO);

        String message = error(requests, "PROD_COST_014");

        assertThat(message.lines().toList()).hasSize(2);
        assertThat(message).contains("Phiếu: GR-TEST, ", "Phiếu: GR-SECOND, ", "Đơn giá: -5", "Đơn giá: 0");
        verifyNoInteractions(repository, locks);
    }

    @Test
    void missingAccountingPairsOnMultipleReceiptsAreListedBeforeAllWrites() throws Exception {
        twoReceipts("2", null);
        when(repository.lockAccountings(any(), anyList())).thenReturn(List.of());

        String message = error(twoRequests(), "PROD_COST_014");

        assertThat(message.lines().toList()).hasSize(2).allSatisfy(line ->
                assertThat(line).startsWith("- Phiếu: ").contains("Lệnh sản xuất: ", "Hàng: ", "0 vế Nợ, 0 vế Có"));
    }

    @Test
    void multipleMissingSourcesOnOneReceiptStillIdentifyEachCostEntry() throws Exception {
        ProductionCostUpdateRequest request = ProductionCostServiceTest.request("1997");
        ProductionTransactionCostRequest first = ProductionCostServiceTest.cost("1997");
        ProductionTransactionCostRequest second = ProductionCostServiceTest.cost("1997");
        first.setRefId(97L);
        second.setRefId(98L);
        request.setTransactions(List.of(first, second));

        String message = error(List.of(request), "PROD_COST_014");

        assertThat(message.lines().toList()).hasSize(2);
        assertThat(message).contains("Dòng giá: 1, ", "Dòng giá: 2, ");
    }

    private List<ProductionCostUpdateRequest> twoRequests() {
        ProductionCostUpdateRequest first = ProductionCostServiceTest.request("1997");
        ProductionCostUpdateRequest second = ProductionCostServiceTest.request("1997");
        second.setInvHeaderCode("GR-SECOND");
        second.getTransactions().getFirst().setPrdOrdId(null);
        second.getTransactions().getFirst().setPrdOrdCode(null);
        return List.of(first, second);
    }

    private void twoReceipts(String firstQuantity, String secondPrice) {
        when(repository.resolveHeaders(any(), anyList())).thenReturn(List.of(
                new HeaderMatch(0, 1L), new HeaderMatch(1, 2L)));
        when(repository.lockHeaders(any(), anyList())).thenReturn(List.of(header(1),
                new Header(2L, "GR-SECOND", 0L, "GR", "GR-PROD", 1, false, null,
                        89L, "PRO-89", BigDecimal.ZERO, false)));
        when(repository.lockLines(any(), anyList())).thenReturn(List.of(line(firstQuantity, null),
                new Line(21L, 2L, 0L, 99L, "MRP-INV-REQ", null, null, new BigDecimal("2"),
                        secondPrice == null ? null : new BigDecimal(secondPrice), BigDecimal.ZERO, false, null, null,
                        "FG-02", "Thành phẩm thứ hai", "BOX", null)));
    }

    private String error(List<ProductionCostUpdateRequest> payload, String code) throws Exception {
        MvcResult response = mvc.perform(post("/inv-header/production-costs").header("cid", "137")
                        .header("uid", "cost-error-test").contentType(MediaType.APPLICATION_JSON)
                        .content(new ObjectMapper().writeValueAsString(payload)))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.code").value("SCM-INV-" + code))
                .andExpect(jsonPath("$.title").value("Không thể bổ sung giá nhập sản xuất"))
                .andExpect(jsonPath("$.message").value(containsString("Chưa cập nhật phiếu nào"))).andReturn();
        String message = new ObjectMapper().readTree(response.getResponse().getContentAsString())
                .get("message").asText();
        assertThat(message).doesNotContainPattern("\\{\\d+}")
                .doesNotContain("scm_inv_service", "SELECT ", "UPDATE ", "production_cost.", "MRP-INV-REQ",
                        "OTHER-SOURCE", "refType", "prdOrd", "ID LSX", "nguồn MRP", "WRONG-ORDER");
        if ("PROD_COST_014".equals(code)) {
            assertThat(message).startsWith("- ").contains("\n- ").doesNotContain("\n\n");
        } else {
            assertThat(message).contains(", ").doesNotContain("\n", "\r");
        }
        verify(repository, never()).insertSnapshots(any(), any(), anyList());
        verify(repository, never()).updateCosts(any(), anyList());
        verify(repository, never()).updateHeaderTotals(any(), anyList());
        verify(repository, never()).snapshotAccountings(any(), anyList());
        verify(repository, never()).updateAccountings(any(), anyList());
        return message;
    }

    private Header header(int status) {
        return new Header(1L, "GR-TEST", 3L, "GR", "GR-PROD", status, false, null,
                88L, "PRO-88", BigDecimal.ZERO, false);
    }

    private Line line(String quantity, String unitCost) {
        return line(11L, quantity, unitCost);
    }

    private Line line(Long id, String quantity, String unitCost) {
        return new Line(id, 1L, 0L, 99L, "MRP-INV-REQ", 88L, "PRO-88", new BigDecimal(quantity),
                unitCost == null ? null : new BigDecimal(unitCost), BigDecimal.ZERO, false, null, null,
                "FG-01", "Thành phẩm thử nghiệm", "BOX", null);
    }
}
