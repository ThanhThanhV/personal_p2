package com.xdp.inv.production.cost;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.xdp.inv.production.cost.ProductionCostRepository.Header;
import com.xdp.inv.production.cost.ProductionCostRepository.Accounting;
import com.xdp.inv.production.cost.ProductionCostRepository.HeaderMatch;
import com.xdp.inv.production.cost.ProductionCostRepository.Line;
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
        ProductionCostService service = new ProductionCostService(repository, locks, validators.getValidator());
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
    void existingPriceNamesTheItemReceiptSourceAndBothCostsWithActionableReason() throws Exception {
        String message = error(List.of(ProductionCostServiceTest.request("1997")), "PROD_COST_007");

        assertThat(message).contains("GR-TEST", "FG-01 - Thành phẩm thử nghiệm", "MRP-INV-REQ/99", "PRO-88",
                "đơn giá hiện tại 0", "đơn giá gửi lên 1997", "kể cả giá bằng 0", "không ghi đè giá",
                "Chưa cập nhật phiếu nào trong lô này");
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

        assertThat(message).contains("mục phiếu thứ 1");
        if (!"selector".equals(field)) {
            assertThat(message).contains("dòng giá thứ 1");
        }
        verifyNoInteractions(repository, locks);
    }

    @Test
    void ambiguousSourceNamesBothTypesAndItemsEvenAfterSeveralSplitRowsOfTheFirstType() throws Exception {
        Line other = new Line(12L, 1L, 0L, 99L, "OTHER-SOURCE", 88L, "PRO-88", new BigDecimal("2"),
                null, BigDecimal.ZERO, false, null, null, "FG-02", "Thành phẩm khác", "BOX");
        when(repository.lockLines(any(), anyList()))
                .thenReturn(List.of(line(11L, "2", null), line(13L, "3", null), line(14L, "4", null), other));
        ProductionCostUpdateRequest request = ProductionCostServiceTest.request("1997");
        request.getTransactions().getFirst().setRefType(null);

        String message = error(List.of(request), "PROD_COST_012");

        assertThat(message).contains("GR-TEST", "dòng giá thứ 1", "khớp nhiều loại nguồn",
                "MRP-INV-REQ/99", "OTHER-SOURCE/99", "FG-01 - Thành phẩm thử nghiệm", "FG-02 - Thành phẩm khác",
                "truyền refType đúng loại", "thu hẹp phiếu/LSX");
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

        assertThat(message).contains("GR-TEST", "FG-01 - Thành phẩm thử nghiệm", "MRP-INV-REQ/99",
                "1 vế Nợ, 0 vế Có", "đối soát đủ cặp Nợ/Có");
    }

    @Test
    void accountingChangedAfterSnapshotExplainsTheExactAccountAndOldAndRequiredAmounts() throws Exception {
        when(repository.lockLines(any(), anyList())).thenReturn(List.of(line("2", null)));
        when(repository.lockAccountings(any(), anyList())).thenReturn(List.of(
                new Accounting(110L, 11L, 0L, null, "DEBIT", "155", new BigDecimal("100"), true),
                new Accounting(111L, 11L, 0L, null, "CREDIT", "154", new BigDecimal("3994"), true)));

        String message = error(List.of(ProductionCostServiceTest.request("1997")), "PROD_COST_013");

        assertThat(message).contains("GR-TEST", "FG-01 - Thành phẩm thử nghiệm", "tài khoản 155",
                "số tiền 100", "dòng cần là 3994", "đối soát bút toán");
    }

    @Test
    void snapshotConflictShowsPreviouslyAppliedCostAndTheStoredLineValues() throws Exception {
        when(repository.lockLines(any(), anyList())).thenReturn(List.of(new Line(11L, 1L, 1L, 99L,
                "MRP-INV-REQ", 88L, "PRO-88", new BigDecimal("2"), new BigDecimal("2000"),
                new BigDecimal("4000"), true, new BigDecimal("1997"), new BigDecimal("3994"),
                "FG-01", "Thành phẩm thử nghiệm", "BOX")));

        String message = error(List.of(ProductionCostServiceTest.request("1997")), "PROD_COST_007");

        assertThat(message).contains("FG-01 - Thành phẩm thử nghiệm", "đơn giá hiện tại 2000", "đơn giá gửi lên 1997",
                "áp dụng trước đó có đơn giá 1997", "thành tiền 3994", "đang lưu là 4000", "đối chiếu phiếu");
    }

    @Test
    void invalidCostIdentifiesTheSecondEntryFieldValueAndRuleBeforeDatabaseIo() throws Exception {
        ProductionCostUpdateRequest request = ProductionCostServiceTest.request("1997");
        ProductionTransactionCostRequest bad = ProductionCostServiceTest.cost("-5");
        bad.setRefId(100L);
        request.setTransactions(List.of(ProductionCostServiceTest.cost("1997"), bad));

        String message = error(List.of(request), "PROD_COST_001");

        assertThat(message).contains("GR-TEST", "dòng giá thứ 2", "MRP-INV-REQ/100", "Đơn giá đang là -5",
                "Đơn giá phải lớn hơn 0", "6 chữ số thập phân").doesNotContain("transactions[1]", "unitCost");
        verifyNoInteractions(repository, locks);
    }

    @Test
    void missingSourceReportsTheExactInputAndDoesNotInventAnItemName() throws Exception {
        ProductionCostUpdateRequest request = ProductionCostServiceTest.request("1997");
        request.getTransactions().getFirst().setRefId(777L);

        String message = error(List.of(request), "PROD_COST_005");

        assertThat(message).contains("GR-TEST", "dòng giá thứ 1", "MRP-INV-REQ/777", "PRO-88",
                "chưa xác định được hàng hóa").doesNotContain("FG-01", "Thành phẩm thử nghiệm");
    }

    @Test
    void emptyNestedEntryPointsToItsPositionWithoutDumpingPayloadObjects() throws Exception {
        ProductionCostUpdateRequest request = ProductionCostServiceTest.request("1997");
        request.setTransactions(Collections.singletonList(null));

        String message = error(List.of(request), "PROD_COST_001");

        assertThat(message).contains("GR-TEST", "dòng giá thứ 1", "Danh sách dòng giá", "không rỗng")
                .doesNotContain("<list element>", "ProductionCostUpdateRequest");
        verifyNoInteractions(repository, locks);
    }

    @Test
    void missingSelectorExplainsWhichRequestNeedsReceiptOrOrderInformation() throws Exception {
        ProductionCostUpdateRequest request = ProductionCostServiceTest.request("1997");
        request.setInvHeaderCode(null);

        String message = error(List.of(request), "PROD_COST_001");

        assertThat(message).contains("mục phiếu thứ 1", "Cần truyền mã phiếu nhập", "mã lệnh sản xuất");
        verifyNoInteractions(repository, locks);
    }

    @Test
    void wrongOrderShowsTheActualItemAndOrderOfTheExistingSourceLine() throws Exception {
        ProductionCostUpdateRequest request = ProductionCostServiceTest.request("1997");
        request.getTransactions().getFirst().setPrdOrdCode("WRONG-ORDER");

        String message = error(List.of(request), "PROD_COST_005");

        assertThat(message).contains("WRONG-ORDER", "Các dòng thực tế cùng tham chiếu nguồn",
                "FG-01 - Thành phẩm thử nghiệm", "LSX PRO-88", "kiểm tra lại dòng nguồn");
    }

    @Test
    void duplicatePriceEntryNamesTheItemAndPositionToRemove() throws Exception {
        when(repository.lockLines(any(), anyList())).thenReturn(List.of(line("2", null)));
        ProductionCostUpdateRequest request = ProductionCostServiceTest.request("1997");
        request.setTransactions(List.of(ProductionCostServiceTest.cost("1997"),
                ProductionCostServiceTest.cost("2000")));

        String message = error(List.of(request), "PROD_COST_006");

        assertThat(message).contains("GR-TEST", "FG-01 - Thành phẩm thử nghiệm", "dòng giá thứ 2",
                "bỏ mục trùng/chồng lặp");
    }

    @Test
    void missingReceiptIncludesItsCodeInsteadOfOnlyAnArrayIndex() throws Exception {
        when(repository.resolveHeaders(any(), anyList())).thenReturn(List.of());
        ProductionCostUpdateRequest request = ProductionCostServiceTest.request("1997");
        request.setInvHeaderCode("GR-MISSING");

        String message = error(List.of(request), "PROD_COST_003");

        assertThat(message).contains("GR-MISSING", "mục phiếu thứ 1", "không tìm thấy phiếu GR/GR-PROD",
                "trạng thái phê duyệt/hủy");
    }

    @Test
    void wrongApprovalStateIncludesTheActualStateAndReceipt() throws Exception {
        when(repository.lockHeaders(any(), anyList())).thenReturn(List.of(header(5)));

        String message = error(List.of(ProductionCostServiceTest.request("1997")), "PROD_COST_004");

        assertThat(message).contains("GR-TEST", "loại phiếu GR-PROD", "trạng thái phê duyệt", "(5)",
                "xử lý trạng thái phiếu");
    }

    @Test
    void overflowNamesTheItemAndQuantityTimesCostThatCausedIt() throws Exception {
        when(repository.lockLines(any(), anyList()))
                .thenReturn(List.of(line("100000000000000000000000000000000", null)));

        String message = error(List.of(ProductionCostServiceTest.request("1997")), "PROD_COST_010");

        assertThat(message).contains("GR-TEST", "FG-01 - Thành phẩm thử nghiệm", "nhân đơn giá gửi 1997",
                "vượt giới hạn", "kiểm tra số lượng và đơn giá");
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
                .doesNotContain("scm_inv_service", "SELECT ", "UPDATE ", "production_cost.");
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
                "FG-01", "Thành phẩm thử nghiệm", "BOX");
    }
}
