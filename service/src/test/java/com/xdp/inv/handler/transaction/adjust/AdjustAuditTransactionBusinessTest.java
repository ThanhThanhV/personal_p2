package com.xdp.inv.handler.transaction.adjust;

import com.xdp.inv.dto.request.AuditAdjustmentOptionsRequest;
import com.xdp.inv.dto.request.InvRequest;
import com.xdp.inv.dto.response.AuditAdjustmentHeaderOption;
import com.xdp.inv.dto.response.AuditAdjustmentTransactionOption;
import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.inv.integration.MdItemExchangeService;
import com.xdp.inv.model.*;
import com.xdp.inv.repository.*;
import com.xdp.inv.repository.custom.AuditAdjustmentOptionsCustomRepo;
import com.xdp.inv.service.*;
import com.xdp.inv.service.external.ExecuteErpMdService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.utils.MessageContext;
import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.md.sdk.dto.SiteDTO;
import com.xdp.md.sdk.dto.WarehouseDTO;
import com.xdp.md.sdk.dto.WarehouseLocationDTO;
import com.xdp.scm_inv.sdk.dto.*;
import com.xdp.scm_inv.sdk.dto.erp.*;
import com.xdp.scm_inv.sdk.dto.request.TransactionRequest;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.InOrder;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.math.BigDecimal;
import java.text.MessageFormat;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.locks.ReentrantLock;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Kiem han muc va ke thua tham chieu; chi mock bien doc du lieu, khong mock validation. */
class AdjustAuditTransactionBusinessTest {
    final RequestContext context = RequestContext.of(137L, "audit-test");
    final InvAuditRepo audits = mock(InvAuditRepo.class);
    final InvAuditDetailRepo details = mock(InvAuditDetailRepo.class);
    final InvTransactionRepo transactions = mock(InvTransactionRepo.class);
    final LotMasterRepo lots = mock(LotMasterRepo.class);
    final MdItemExchangeService mdItemExchangeService = mock(MdItemExchangeService.class);
    final ExecuteErpMdService md = mock(ExecuteErpMdService.class);
    final RedisLockService locks = mock(RedisLockService.class);
    final AuditAdjustmentOptionsCustomRepo optionsRepo = mock(AuditAdjustmentOptionsCustomRepo.class);
    final MdInventoryCatalog mdCatalog = mock(MdInventoryCatalog.class);
    final AccountUsageValidator accounts = new AccountUsageValidator(md);
    final AdjustAuditTransactionBusiness business = new AdjustAuditTransactionBusiness(
            audits, details, transactions, lots, mdItemExchangeService, md, accounts, locks, optionsRepo, mdCatalog);

    @BeforeEach
    void setup() {
        when(mdCatalog.references(eq(context), anyCollection())).thenReturn(
                new MdInventoryCatalog.CatalogReferences(Map.of(), Map.of(), Map.of(), Map.of()));
        when(audits.findByCompanyIdAndCodeIn(eq(137L), anyCollection())).thenAnswer(call -> {
            Collection<String> codes = call.getArgument(1);
            return List.of(audit(10L), audit(20L)).stream().filter(audit -> codes.contains(audit.getCode())).toList();
        });
        when(details.findByCompanyIdAndAuditIdInOrderById(eq(137L), anyCollection()))
                .thenReturn(List.of(detail(11L, 10L), detail(21L, 20L)));
        when(lots.findByCompanyIdAndIdIn(eq(137L), anySet())).thenAnswer(call -> List.of(lot()).stream());
        when(mdItemExchangeService.loadMdItemsWithExchanges(eq(context), anySet())).thenReturn(Map.of(1L,
                ItemDTO.builder().id(1L).code("ITEM").unit("KG").accountId("INV").build()));
        when(md.getActiveLeafAccounts(context)).thenReturn(List.of(
                AccountRefDTO.builder().accountCode("INV").build(), AccountRefDTO.builder().accountCode("EXP").build()));
        when(md.getTransByCode(context, "IN008")).thenReturn(TransCoaDTO.builder().items(List.of(
                AccountRefDTO.builder().accountCode("EXP")
                        .accountRefType(ApplicationConstants.AccountType.DEBIT.getValue()).build())).build());
    }

    @Test
    void pickerChanBoLocNhieuSaiTruocKhiQuery() {
        var request = options();
        request.setItemIds(Set.of(-1L));
        assertThatThrownBy(() -> business.findDetailOptions(context, request)).isInstanceOf(BusinessException.class);
        request.setItemIds(Set.of()); request.setSiteIds(java.util.stream.LongStream.rangeClosed(1, 101)
                .boxed().collect(Collectors.toSet()));
        assertThatThrownBy(() -> business.findDetailOptions(context, request)).isInstanceOf(BusinessException.class);
        request.setSiteIds(Set.of()); request.setWarehouseCodes(Set.of(" "));
        assertThatThrownBy(() -> business.findDetailOptions(context, request)).isInstanceOf(BusinessException.class);
        verifyNoInteractions(optionsRepo, details, audits, transactions);
    }

    @Test
    void nhieuAuditKeThuaGiaTaiKhoanVaTaiQueryMotLanTruocLoop() {
        var rows = List.of(row(11L, "AUDIT-10", 2), row(21L, "AUDIT-20", 3));
        assertThat(business.prepare(context, request(rows), null)).isEmpty();
        assertThat(rows).allSatisfy(row -> {
            assertThat(row.getLotId()).isEqualTo(4L);
            assertThat(row.getRefCode()).isNull();
            assertThat(row.getRefId()).isNotNull();
            assertThat(row.getRefHeaderCode()).startsWith("AUDIT-");
            assertThat(row.getDebit()).isEqualTo("EXP");
            assertThat(row.getCredit()).isEqualTo("INV");
            assertThat(row.getTotalAmount()).isEqualByComparingTo(row.getQuantity().multiply(new BigDecimal("9500")));
        });
        InOrder order = inOrder(locks, transactions);
        order.verify(locks).acquireItemLocksUntilTransactionCompletion(anyList());
        order.verify(transactions).findAuditAdjustmentUsage(eq(137L), eq(List.of(10L, 20L)), eq(-1L));
        verify(details, times(1)).findByCompanyIdAndAuditIdInOrderById(eq(137L), anyCollection());
        verify(md, times(1)).getTransByCode(context, "IN008");
        verify(mdItemExchangeService, times(1)).loadMdItemsWithExchanges(eq(context), eq(Set.of(1L)));
        verify(mdItemExchangeService, never()).convertQuantity(any(RequestContext.class), anyLong(), anyString(), anyString(), any());
    }

    @ParameterizedTest
    @ValueSource(longs = {44L, 55L})
    void dieuChinhPhaiThuocViTriHeaderKiemKeKhiLuuVaGuiDuyet(long auditLocation) {
        var source = audit(10L); source.setLocationId(auditLocation);
        var lot = lot(); lot.setLocationId(44L);
        when(audits.findByCompanyIdAndCodeIn(eq(137L), anyCollection())).thenReturn(List.of(source));
        when(lots.findByCompanyIdAndIdIn(eq(137L), anySet())).thenAnswer(call -> List.of(lot).stream());
        var input = row(11L, "AUDIT-10", 1);
        var errors = business.prepare(context, request(List.of(input)), null);
        if (auditLocation == 44L) {
            assertThat(errors).isEmpty(); assertThat(input.getLocationId()).isEqualTo(44L);
        } else assertThat(errors).containsKey(-1L);
        var saved = InvTransaction.builder().id(100L).refType("AUDIT").refId(11L).refHeaderCode("AUDIT-10")
                .itemId(1L).lotId(4L).siteId(2L).warehouseId(3L).locationId(44L).quantity(BigDecimal.ONE)
                .unit("KG").unitCost(new BigDecimal("9500")).totalAmount(new BigDecimal("9500"))
                .debit("EXP").credit("INV").status(5).build();
        when(transactions.findByCompanyIdAndInvHeaderId(137L, 90L)).thenAnswer(call -> List.of(saved).stream());
        var header = InvHeader.builder().id(90L).type("AUDIT").transaction("ADJ-OUT").transCode("IN008").build();
        if (auditLocation == 44L) assertThatCode(() -> business.validatePersisted(context, header)).doesNotThrowAnyException();
        else assertThatThrownBy(() -> business.validatePersisted(context, header)).isInstanceOf(BusinessException.class);
    }

    @Test
    void congDongTrungNguonVaTruCaApprovedPending() {
        var approved = usage(11L, 1, 4); var pending = usage(11L, 2, 3);
        when(transactions.findAuditAdjustmentUsage(anyLong(), anyCollection(), anyLong())).thenReturn(List.of(approved, pending));
        var rows = List.of(row(11L, "AUDIT-10", 2), row(11L, "AUDIT-10", 2), row(21L, "AUDIT-20", 1));
        var errors = business.prepare(context, request(rows), null);
        assertThat(errors.keySet()).containsExactly(-1L, -2L);
    }

    @Test
    void nhapDaKeoChiChoKeoTiepPhanConLaiVaKiemLaiGuiDuyet() {
        var usages = List.of(usage(11L, 5, 6), usage(11L, 2, 2));
        when(transactions.findAuditAdjustmentUsage(anyLong(), anyCollection(), anyLong()))
                .thenReturn(usages);
        assertThat(business.prepare(context, request(List.of(row(11L, "AUDIT-10", 2))), null)).isEmpty();
        assertThat(business.prepare(context, request(List.of(row(11L, "AUDIT-10", 3))), null)).containsKey(-1L);

        var saved = InvTransaction.builder().id(100L).refType("AUDIT").refId(11L).refHeaderCode("AUDIT-10")
                .itemId(1L).lotId(4L).siteId(2L).warehouseId(3L).quantity(new BigDecimal("3"))
                .unit("KG").unitCost(new BigDecimal("9500")).totalAmount(new BigDecimal("28500"))
                .debit("EXP").credit("INV").status(5).build();
        when(transactions.findByCompanyIdAndInvHeaderId(137L, 90L)).thenAnswer(call -> List.of(saved).stream());
        assertThatThrownBy(() -> business.validatePersisted(context,
                InvHeader.builder().id(90L).type("AUDIT").transaction("ADJ-OUT").status(5).build()))
                .isInstanceOf(BusinessException.class);
        verify(transactions).findAuditAdjustmentUsage(eq(137L), anyCollection(), eq(90L));
    }

    @Test
    void hetHanMucBaoTheoRowKhiLuuVaChiRoPhieuChiemLuongKhiGuiDuyet() {
        var draft = usage(11L, 5, 2); when(draft.getHeaderCode()).thenReturn("ADJ-DRAFT");
        var reopened = usage(11L, 6, 1); when(reopened.getHeaderCode()).thenReturn("ADJ-DRAFT");
        var pending = usage(11L, 2, 3); when(pending.getHeaderCode()).thenReturn("ADJ-PENDING");
        var approved = usage(11L, 1, 4); when(approved.getHeaderCode()).thenReturn("ADJ-APPROVED");
        when(transactions.findAuditAdjustmentUsage(eq(137L), anyCollection(), anyLong()))
                .thenReturn(List.of(draft, reopened, pending, approved));
        var bundle = ResourceBundle.getBundle("language/message_vi");
        try (var messages = mockStatic(MessageContext.class)) {
            messages.when(() -> MessageContext.getMessage(anyString(), any(Object[].class)))
                    .thenAnswer(call -> MessageFormat.format(bundle.getString(call.getArgument(0)),
                            (Object[]) call.getArgument(1)));
            var errors = business.prepare(context,
                    request(List.of(row(11L, "AUDIT-10", 1), row(21L, "AUDIT-20", 1))), null);
            assertThat(errors).containsOnlyKeys(-1L);
            var message = errors.get(-1L).getFirst();
            assertThat(message.getField()).isEqualTo("quantity");
            assertThat(message.getMessage()).contains("AUDIT-10", "Dòng 11", "lô LOT", "còn 0",
                    "ADJ-DRAFT (nháp/mở lại: 3 KG", "ADJ-PENDING (nháp/mở lại: 0 KG, chờ duyệt: 3 KG",
                    "ADJ-APPROVED (nháp/mở lại: 0 KG, chờ duyệt: 0 KG, đã duyệt: 4 KG");
            // Gui duyet/phieu cho duyet phai check lai, khong tin ket qua picker truoc do.
            var saved = InvTransaction.builder().id(100L).refType("AUDIT").refId(11L).refHeaderCode("AUDIT-10")
                    .itemId(1L).lotId(4L).siteId(2L).warehouseId(3L).quantity(BigDecimal.ONE)
                    .unit("KG").unitCost(new BigDecimal("9500")).totalAmount(new BigDecimal("9500"))
                    .debit("EXP").credit("INV").status(5).build();
            when(transactions.findByCompanyIdAndInvHeaderId(137L, 90L)).thenAnswer(call -> List.of(saved).stream());
            for (int status : new int[]{5, 2}) {
                assertThatThrownBy(() -> business.validatePersisted(context,
                        InvHeader.builder().id(90L).type("AUDIT").transaction("ADJ-OUT")
                                .transCode("IN008").status(status).build()))
                        .isInstanceOf(BusinessException.class).hasMessage(message.getMessage());
            }
            verify(transactions, times(2)).findAuditAdjustmentUsage(eq(137L), anyCollection(), eq(90L));
        }
    }

    @Test
    void selectorQuyDoiDuLieuCuTheoBatchTruocQueryChiTietKhongKhoaRedis() {
        var used = usage(11L, 2, 1);
        when(used.getUnit()).thenReturn("TON"); when(used.getQuantity()).thenReturn(new BigDecimal("0.004"));
        when(transactions.findAuditAdjustmentUsage(anyLong(), anyCollection(), anyLong())).thenReturn(List.of(used));
        when(optionsRepo.findNonCanonicalUsage(eq(context), any())).thenReturn(List.of(
                new AuditAdjustmentOptionsCustomRepo.NonCanonicalUsage(100L, 11L, "TON", new BigDecimal("0.004"), "ADJ-OTHER", "AUDIT-10")));
        when(mdItemExchangeService.convertQuantity(eq(context), eq("ITEM"), eq("TON"), eq("KG"), any(), any(ItemDTO.class)))
                .thenReturn(new BigDecimal("4"));
        var request = options();
        when(optionsRepo.findDetails(eq(context), any(AuditAdjustmentOptionsRequest.class), anyMap())).thenReturn(List.of());
        business.findDetailOptions(context, request);
        verify(optionsRepo).findDetails(eq(context), argThat(selected -> selected.getAuditCodes().equals(request.getAuditCodes())
                        && selected.getDirection().equals(request.getDirection())), argThat(map ->
                map.size() == 1 && map.get(100L).compareTo(new BigDecimal("4")) == 0));
        verify(mdItemExchangeService, times(1)).loadMdItemsWithExchanges(eq(context), anySet());
        verifyNoInteractions(locks);
    }

    @Test
    void selectorResolvesMdCodesBeforeUsageAndQueryAndKeepsExactQuantities() {
        stubOptionReferences();
        AuditAdjustmentOptionsRequest request = options();
        request.setItemCode("EM-A");
        request.setSiteCode("WRONG");
        request.setSiteCodes(Set.of(" s1 "));
        request.setWarehouseCode(" w1 ");
        request.setLocationCode("l1");
        BigDecimal remaining = new BigDecimal("6.123456");
        AuditAdjustmentTransactionOption raw = new AuditAdjustmentTransactionOption("AUDIT", "AUDIT-10", null,
                11L, 10L, 1L, 14L, "LOT-10", 2L, 3L, 4L, "KG", new BigDecimal("9500.123456"),
                new BigDecimal("-10"), BigDecimal.ONE, BigDecimal.ONE, new BigDecimal("1.876544"), remaining, Set.of("ADJ-OLD"));
        when(optionsRepo.findDetails(eq(context), any(), anyMap())).thenReturn(List.of(raw));

        List<AuditAdjustmentTransactionOption> rows = business.findDetailOptions(context, request);

        assertThat(rows).singleElement().satisfies(row -> {
            assertThat(row.itemCode()).isEqualTo("ITEM-A");
            assertThat(row.itemName()).isEqualTo("Tên MD");
            assertThat(row.siteCode()).isEqualTo("S1");
            assertThat(row.warehouseCode()).isEqualTo("W1");
            assertThat(row.locationCode()).isEqualTo("L1");
            assertThat(row.remainingQuantity()).isSameAs(remaining);
            assertThat(row.unitCost()).isEqualByComparingTo("9500.123456");
            assertThat(row.refCode()).isNull();
            assertThat(row.usedDocumentCodes()).containsExactly("ADJ-OLD");
        });
        verify(optionsRepo).findNonCanonicalUsage(eq(context), argThat(selected ->
                selected.getItemIds().equals(Set.of(1L)) && selected.getSiteIds().equals(Set.of(2L))
                        && selected.getWarehouseIds().equals(Set.of(3L)) && selected.getLocationIds().equals(Set.of(4L))
                        && selected.getItemCode() == null && selected.getSiteCodes().isEmpty()));
        assertThat(request.getItemCode()).isEqualTo("EM-A");
        assertThat(request.getSiteCodes()).containsExactly(" s1 ");
        verify(mdCatalog).references(eq(context), argThat(dimensions -> dimensions.size() == 2));
    }

    @Test
    void selectorKeepsIdPriorityAndWildcardAndNeverDropsAnUnmatchedMdCodeFilter() {
        stubOptionReferences();
        AuditAdjustmentOptionsRequest missing = options();
        missing.setItemCode("missing");
        business.findDetailOptions(context, missing);
        verify(optionsRepo).findDetails(eq(context), argThat(selected -> selected.getItemIds().equals(Set.of(-1L))), anyMap());

        AuditAdjustmentOptionsRequest selected = options();
        selected.setItemId(1L);
        selected.setItemIds(Set.of(9L));
        selected.setItemCodes(Set.of("WRONG"));
        selected.setSiteCode("WRONG");
        selected.setSiteCodes(Set.of("#", "S1"));
        business.findDetailOptions(context, selected);
        verify(optionsRepo).findDetails(eq(context), argThat(resolved -> resolved.getItemIds().equals(Set.of(1L, 9L))
                && resolved.getSiteIds().isEmpty()), anyMap());
    }

    @ParameterizedTest
    @ValueSource(strings = {"ITEM", "item", "%", "_"})
    void selectorItemCodeKeepsLiteralCaseSensitivePosition(String code) {
        stubOptionReferences();
        AuditAdjustmentOptionsRequest request = options();
        request.setItemCode(code);

        business.findDetailOptions(context, request);

        Set<Long> expected = "ITEM".equals(code) ? Set.of(1L) : Set.of(-1L);
        verify(optionsRepo).findDetails(eq(context), argThat(resolved -> resolved.getItemIds().equals(expected)), anyMap());
    }

    @Test
    void selectorHeaderMapsAuditLocationWithoutChangingCountOrPage() {
        stubOptionReferences();
        PageRequest page = PageRequest.of(0, 1);
        when(optionsRepo.findHeaders(eq(context), any(), eq(page), anyMap())).thenReturn(new PageImpl<>(List.of(
                new AuditAdjustmentHeaderOption(10L, "AUDIT-10", "Kiểm kê", "2026-11", 2L, 3L, 5L, 2)), page, 3));

        Page<AuditAdjustmentHeaderOption> result = business.findHeaderOptions(context, options(), page);

        assertThat(result.getTotalElements()).isEqualTo(3);
        assertThat(result.getContent()).singleElement().satisfies(row -> {
            assertThat(row.locationCode()).isEqualTo("AUDIT-LOC");
            assertThat(row.locationName()).isEqualTo("Vị trí kiểm kê MD");
            assertThat(row.eligibleDetailCount()).isEqualTo(2);
        });
    }

    private void stubOptionReferences() {
        when(optionsRepo.findDimensions(eq(context), any())).thenReturn(List.<Object[]>of(new Object[]{1L, 2L, 3L, 4L, 5L}));
        when(mdCatalog.references(eq(context), anyCollection())).thenReturn(new MdInventoryCatalog.CatalogReferences(
                Map.of(1L, ItemDTO.builder().id(1L).code("ITEM-A").name("Tên MD").build()),
                Map.of(2L, SiteDTO.builder().id(2L).code("S1").build()),
                Map.of(3L, WarehouseDTO.builder().id(3L).siteId(2L).code("W1").build()),
                Map.of(4L, WarehouseLocationDTO.builder().id(4L).warehouseId(3L).code("L1").build(),
                        5L, WarehouseLocationDTO.builder().id(5L).warehouseId(3L).code("AUDIT-LOC")
                                .name("Vị trí kiểm kê MD").build())));
    }

    @Test
    void selectorThamChieuHongPhaiBaoLoiKhongBoQuaDeDemThieu() {
        var used = usage(null, 5, 1);
        when(optionsRepo.findNonCanonicalUsage(eq(context), any())).thenReturn(List.of(
                new AuditAdjustmentOptionsCustomRepo.NonCanonicalUsage(100L, null, "KG", BigDecimal.ONE, "ADJ-OTHER", "AUDIT-10")));
        when(transactions.findAuditAdjustmentUsage(anyLong(), anyCollection(), anyLong())).thenReturn(List.of(used));
        assertThatThrownBy(() -> business.findDetailOptions(context, options()))
                .isInstanceOf(BusinessException.class);
        verify(optionsRepo, never()).findDetails(any(), any(), anyMap());
    }

    @Test
    void selectorHeaderSizeVuotGioiHanVaChiTietKhongChonPhieuBiChanTruocQuery() {
        var request = options();
        assertThatThrownBy(() -> business.findHeaderOptions(context, request, PageRequest.of(0, 101)))
                .isInstanceOf(BusinessException.class);
        request.setAuditCodes(Set.of());
        assertThatThrownBy(() -> business.findDetailOptions(context, request))
                .isInstanceOf(BusinessException.class);
        verifyNoInteractions(optionsRepo, details, audits, transactions);
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 2, 5, 6, 7, 8, 99})
    void callbackKhongDuocTuYChuyenTrangThaiDeNhaHanMuc(int status) {
        assertThatThrownBy(() -> AdjustAuditTransactionBusiness.validateCompletionStatus(status))
                .isInstanceOf(BusinessException.class);
    }

    @ParameterizedTest
    @ValueSource(ints = {1, 3, 4})
    void callbackHoTroDuyetTuChoiHuy(int status) {
        assertThatCode(() -> AdjustAuditTransactionBusiness.validateCompletionStatus(status)).doesNotThrowAnyException();
    }

    @Test
    void giaLuongLeDongNhatTienScaleDBKhiLuuVaGuiDuyet() {
        var detail = detail(11L, 10L); detail.setUnitCost(new BigDecimal("0.123456"));
        when(details.findByCompanyIdAndAuditIdInOrderById(eq(137L), anyCollection())).thenReturn(List.of(detail));
        var input = row(11L, "AUDIT-10", 1); input.setQuantity(new BigDecimal("0.123456"));
        assertThat(business.prepare(context, request(List.of(input)), null)).isEmpty();
        assertThat(input.getTotalAmount()).isEqualByComparingTo("0.015241");
        var saved = InvTransaction.builder().id(100L).refType("AUDIT").refId(11L).refHeaderCode("AUDIT-10")
                .itemId(1L).lotId(4L).siteId(2L).warehouseId(3L).quantity(input.getQuantity()).unit("KG")
                .unitCost(input.getUnitCost()).totalAmount(input.getTotalAmount()).debit("EXP").credit("INV").status(5).build();
        when(transactions.findByCompanyIdAndInvHeaderId(137L, 90L)).thenAnswer(call -> List.of(saved).stream());
        assertThatCode(() -> business.validatePersisted(context, InvHeader.builder().id(90L).type("AUDIT")
                .transaction("ADJ-OUT").transCode("IN008").status(5).build())).doesNotThrowAnyException();
    }

    @Test
    void quantityKhongLuuChinhXacDuocPhaiBaoLoiTheoRowTruocPersist() {
        var input = row(11L, "AUDIT-10", 1); input.setQuantity(new BigDecimal("0.0000004"));
        assertThat(business.prepare(context, request(List.of(input)), null)).containsKey(-1L);
    }

    @ParameterizedTest
    @ValueSource(strings = {"ADJ-IN", "ADJ-OUT"})
    void saiChieuTangGiamBiChanTheoRowKhiLuuVaThrowKhiGuiPheDuyet(String direction) {
        var source = detail(11L, 10L);
        source.setDiscrepancy(new BigDecimal("ADJ-IN".equals(direction) ? "-10" : "10"));
        when(details.findByCompanyIdAndAuditIdInOrderById(eq(137L), anyCollection())).thenReturn(List.of(source));
        var request = request(List.of(row(11L, "AUDIT-10", 1)));
        request.getHeader().setTransType(direction);
        assertThat(business.prepare(context, request, null)).containsKey(-1L);

        var saved = InvTransaction.builder().id(100L).refType("AUDIT").refId(11L).refHeaderCode("AUDIT-10")
                .itemId(1L).lotId(4L).siteId(2L).warehouseId(3L).quantity(BigDecimal.ONE).unit("KG")
                .unitCost(new BigDecimal("9500")).totalAmount(new BigDecimal("9500"))
                .debit("EXP").credit("INV").status(5).build();
        when(transactions.findByCompanyIdAndInvHeaderId(137L, 90L)).thenAnswer(call -> List.of(saved).stream());
        for (int status : new int[]{5, 2}) {
            assertThatThrownBy(() -> business.validatePersisted(context, InvHeader.builder().id(90L).type("AUDIT")
                    .transaction(direction).status(status).build())).isInstanceOf(BusinessException.class)
                    .hasMessage(com.xdp.inv.utils.ValidateUtils.resolveMessage(
                            ApplicationConstants.ValidationCode.inv_audit_validate_direction,
                            "AUDIT-10", 11L, source.getDiscrepancy(),
                            "ADJ-IN".equals(direction) ? "ADJ-OUT" : "ADJ-IN", direction));
        }
    }

    @Test
    void snapshotPhaiDocTienDaLuuKhongDungGetterTinhLaiDeCheDuLieuSai() {
        var saved = InvTransaction.builder().id(100L).refType("AUDIT").refId(11L).refHeaderCode("AUDIT-10")
                .itemId(1L).lotId(4L).siteId(2L).warehouseId(3L).quantity(BigDecimal.ONE).unit("KG")
                .unitCost(new BigDecimal("9500")).totalAmount(new BigDecimal("9000"))
                .debit("EXP").credit("INV").status(5).build();
        when(transactions.findByCompanyIdAndInvHeaderId(137L, 90L)).thenAnswer(call -> List.of(saved).stream());
        assertThatThrownBy(() -> business.validatePersisted(context, InvHeader.builder().id(90L).type("AUDIT")
                .transaction("ADJ-OUT").status(5).build())).isInstanceOf(BusinessException.class);
    }

    @Test
    void haiPhieuCungKeoPhaiDoiCommitVaPhieuSauBiChanVuotHanMuc() throws Exception {
        var redis = mock(RedissonClient.class);
        var redisLock = mock(RLock.class);
        var localLock = new ReentrantLock();
        var secondAttempt = new CountDownLatch(1);
        var attempts = new AtomicInteger();
        when(redis.getLock(anyString())).thenReturn(redisLock);
        when(redisLock.tryLock(anyLong(), eq(TimeUnit.SECONDS))).thenAnswer(call -> {
            if (attempts.incrementAndGet() == 2) secondAttempt.countDown();
            return localLock.tryLock(call.getArgument(0, Long.class), TimeUnit.SECONDS);
        });
        when(redisLock.isHeldByCurrentThread()).thenAnswer(call -> localLock.isHeldByCurrentThread());
        doAnswer(call -> { localLock.unlock(); return null; }).when(redisLock).unlock();
        AdjustAuditTransactionBusiness concurrentBusiness = new AdjustAuditTransactionBusiness(audits, details, transactions, lots,
                mdItemExchangeService, md, accounts, new RedisLockService(redis), optionsRepo, mdCatalog);
        var committed = new AtomicReference<List<InvTransactionRepo.AuditAdjustmentUsage>>(List.of());
        var savedUsage = usage(11L, 5, 6);
        when(transactions.findAuditAdjustmentUsage(anyLong(), anyCollection(), anyLong()))
                .thenAnswer(call -> committed.get());
        var firstValidated = new CountDownLatch(1);
        var allowCommit = new CountDownLatch(1);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var first = executor.submit(() -> {
                beginTransaction();
                try {
                    var result = concurrentBusiness.prepare(context, request(List.of(row(11L, "AUDIT-10", 6))), null);
                    firstValidated.countDown();
                    if (!allowCommit.await(5, TimeUnit.SECONDS)) throw new AssertionError("Khong nhan duoc lenh commit");
                    committed.set(List.of(savedUsage));
                    return result;
                } finally { completeTransaction(); }
            });
            try {
                assertThat(firstValidated.await(5, TimeUnit.SECONDS)).isTrue();
                var second = executor.submit(() -> {
                    beginTransaction();
                    try { return concurrentBusiness.prepare(context, request(List.of(row(11L, "AUDIT-10", 6))), null); }
                    finally { completeTransaction(); }
                });
                assertThat(secondAttempt.await(5, TimeUnit.SECONDS)).isTrue();
                assertThat(second.isDone()).isFalse();
                allowCommit.countDown();
                assertThat(first.get(5, TimeUnit.SECONDS)).isEmpty();
                assertThat(second.get(5, TimeUnit.SECONDS)).containsKey(-1L);
                assertThat(committed.get()).containsExactly(savedUsage);
            } finally { allowCommit.countDown(); }
        }
    }

    private void beginTransaction() {
        TransactionSynchronizationManager.initSynchronization();
        TransactionSynchronizationManager.setActualTransactionActive(true);
    }

    private void completeTransaction() {
        TransactionSynchronizationManager.getSynchronizations().forEach(sync ->
                sync.afterCompletion(TransactionSynchronization.STATUS_COMMITTED));
        TransactionSynchronizationManager.clearSynchronization();
        TransactionSynchronizationManager.setActualTransactionActive(false);
    }

    private AuditAdjustmentOptionsRequest options() {
        var request = new AuditAdjustmentOptionsRequest(); request.setDirection("ADJ-OUT"); request.setAuditCodes(Set.of("AUDIT-10", "AUDIT-20")); return request;
    }

    @ParameterizedTest
    @ValueSource(strings = {"ITEM", "LOT", "AUDIT", "DIRECTION", "ALIAS"})
    void khongAmThamDoiThamChieuSai(String mismatch) {
        var row = row(11L, "AUDIT-10", 1);
        switch (mismatch) {
            case "ITEM" -> row.setItemId(999L);
            case "LOT" -> row.setLotId(999L);
            case "AUDIT" -> row.setRefHeaderCode("AUDIT-20");
            case "DIRECTION" -> row.setRefId(21L);
            case "ALIAS" -> row.setAuditDetailId(999L);
        }
        assertThat(business.prepare(context, request(List.of(row, row(21L, "AUDIT-20", 1))), null)).containsKey(-1L);
    }

    @Test
    void refTypeThieuTraLoiTheoRowKhongQueryDb() {
        var row = row(11L, "AUDIT-10", 1); row.setRefType(null);
        assertThat(business.prepare(context, request(List.of(row)), null)).containsKey(-1L);
        verifyNoInteractions(audits, details, transactions);
    }

    @ParameterizedTest
    @ValueSource(ints = {0, -1, 11})
    void chanQuantityZeroAmVaVuotHanMuc(int quantity) {
        assertThat(business.prepare(context,
                request(List.of(row(11L, "AUDIT-10", quantity))), null)).containsKey(-1L);
    }

    @Test
    void auditKhongTonTaiTraDungRowVaKhongDoiDongHopLe() {
        var errors = business.prepare(context,
                request(List.of(row(11L, "NOT-FOUND", 1), row(21L, "AUDIT-20", 1))), null);
        assertThat(errors.keySet()).containsExactly(-1L);
    }

    @Test
    void auditChuaDuyetKhongDuocDieuChinh() {
        var pendingAudit = audit(10L); pendingAudit.setStatus(2);
        when(audits.findByCompanyIdAndCodeIn(eq(137L), anyCollection())).thenReturn(List.of(pendingAudit));
        assertThat(business.prepare(context, request(List.of(row(11L, "AUDIT-10", 1))), null)).containsKey(-1L);
    }

    @Test
    void quyDoiNhieuDongChiDungItemPreloadKhongQueryTungDong() {
        when(mdItemExchangeService.convertQuantity(eq(context), eq("ITEM"), eq("TON"), eq("KG"), any(), any(ItemDTO.class)))
                .thenAnswer(call -> ((BigDecimal) call.getArgument(4)).multiply(new BigDecimal("1000")));
        var first = row(11L, "AUDIT-10", 1); first.setUnit("TON"); first.setQuantity(new BigDecimal("0.002"));
        var second = row(21L, "AUDIT-20", 1); second.setUnit("TON"); second.setQuantity(new BigDecimal("0.003"));
        assertThat(business.prepare(context, request(List.of(first, second)), null)).isEmpty();
        assertThat(first.getQuantity()).isEqualByComparingTo("2");
        assertThat(second.getQuantity()).isEqualByComparingTo("3");
        verify(mdItemExchangeService, times(1)).loadMdItemsWithExchanges(eq(context), eq(Set.of(1L)));
        verify(mdItemExchangeService, never()).convertQuantity(any(RequestContext.class), anyLong(), anyString(), anyString(), any());
    }

    @Test
    void tangKeThuaTaiKhoanNoHangHoaCoDieuChinh() {
        var excess = detail(11L, 10L); excess.setDiscrepancy(new BigDecimal("10"));
        when(details.findByCompanyIdAndAuditIdInOrderById(eq(137L), anyCollection())).thenReturn(List.of(excess));
        when(md.getTransByCode(context, "IN008")).thenReturn(TransCoaDTO.builder().items(List.of(
                AccountRefDTO.builder().accountCode("EXP")
                        .accountRefType(ApplicationConstants.AccountType.CREDIT.getValue()).build())).build());
        var row = row(11L, "AUDIT-10", 1);
        var request = request(List.of(row)); request.getHeader().setTransType("ADJ-IN");
        assertThat(business.prepare(context, request, null)).isEmpty();
        assertThat(row.getDebit()).isEqualTo("INV");
        assertThat(row.getCredit()).isEqualTo("EXP");
    }

    @ParameterizedTest
    @ValueSource(strings = {"ADJ-IN", "ADJ-OUT"})
    void noCoFEGuiBiGhiDeVaDongDaLuuSaiBiChanKhiGuiDuyet(String direction) {
        boolean increase = "ADJ-IN".equals(direction);
        var detail = detail(11L, 10L);
        detail.setDiscrepancy(new BigDecimal(increase ? "10" : "-10"));
        when(details.findByCompanyIdAndAuditIdInOrderById(eq(137L), anyCollection()))
                .thenReturn(List.of(detail));
        when(md.getTransByCode(context, "IN008")).thenReturn(TransCoaDTO.builder().items(List.of(
                AccountRefDTO.builder().accountCode("EXP")
                        .accountRefType(increase ? ApplicationConstants.AccountType.CREDIT.getValue()
                                : ApplicationConstants.AccountType.DEBIT.getValue()).build())).build());
        var input = row(11L, "AUDIT-10", 1);
        input.setDebit("FE-DEBIT"); input.setCredit("FE-CREDIT");
        var request = request(List.of(input)); request.getHeader().setTransType(direction);
        assertThat(business.prepare(context, request, null)).isEmpty();
        assertThat(input.getDebit()).isEqualTo(increase ? "INV" : "EXP");
        assertThat(input.getCredit()).isEqualTo(increase ? "EXP" : "INV");

        var saved = InvTransaction.builder().id(100L).refType("AUDIT").refId(11L).refHeaderCode("AUDIT-10")
                .itemId(1L).lotId(4L).siteId(2L).warehouseId(3L).quantity(BigDecimal.ONE).unit("KG")
                .unitCost(new BigDecimal("9500")).totalAmount(new BigDecimal("9500"))
                .debit("FE-DEBIT").credit("FE-CREDIT").status(5).build();
        when(transactions.findByCompanyIdAndInvHeaderId(137L, 90L)).thenAnswer(call -> List.of(saved).stream());
        var header = InvHeader.builder().id(90L).type("AUDIT").transaction(direction)
                .transCode("IN008").status(5).build();
        assertThatThrownBy(() -> business.validatePersisted(context, header))
                .isInstanceOf(BusinessException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"ADJ-IN", "ADJ-OUT"})
    void taiKhoanKhongDuocHachToanBaoDungNguyenNhanKhiLuuGuiVaDuyet(String direction) {
        boolean increase = "ADJ-IN".equals(direction);
        long detailId = 690923638325248L;
        var source = detail(detailId, 10L);
        source.setDiscrepancy(new BigDecimal(increase ? "10" : "-10"));
        when(details.findByCompanyIdAndAuditIdInOrderById(eq(137L), anyCollection()))
                .thenReturn(List.of(source));
        when(mdItemExchangeService.loadMdItemsWithExchanges(eq(context), anySet())).thenReturn(Map.of(1L,
                ItemDTO.builder().id(1L).code("ITEM").unit("KG").accountId("156").build()));
        when(md.getTransByCode(context, "IN008")).thenReturn(TransCoaDTO.builder().items(List.of(
                AccountRefDTO.builder().accountCode("33810000000")
                        .accountRefType(increase ? ApplicationConstants.AccountType.CREDIT.getValue()
                                : ApplicationConstants.AccountType.DEBIT.getValue()).build())).build());
        when(md.getActiveLeafAccounts(context)).thenReturn(List.of(
                AccountRefDTO.builder().accountCode("156").build(),
                AccountRefDTO.builder().accountCode("3381").build()));
        var input = row(detailId, "AUDIT-10", 1);
        input.setDebit("FE-DEBIT"); input.setCredit("FE-CREDIT");
        var request = request(List.of(input, row(detailId, "AUDIT-10", 1))); request.getHeader().setTransType(direction);
        var bundle = ResourceBundle.getBundle("language/message_vi");
        try (var messages = mockStatic(MessageContext.class)) {
            messages.when(() -> MessageContext.getMessage(anyString(), any(Object[].class)))
                    .thenAnswer(call -> MessageFormat.format(bundle.getString(call.getArgument(0)),
                            (Object[]) call.getArgument(1)));
            var errors = business.prepare(context, request, null);
            assertThat(errors).containsOnlyKeys(-1L, -2L);
            assertThat(errors.get(-2L).getFirst().getMessage()).contains("(dòng 2):", "mã chi tiết là " + detailId);
            var message = errors.get(-1L).getFirst();
            assertThat(message.getField()).isEqualTo("accounting");
            assertThat(message.getMessage()).contains("(dòng 1):", "AUDIT-10", "33810000000", "mã chi tiết là " + detailId)
                    .contains("chưa có trong danh sách được phép hạch toán", "Vui lòng kiểm tra danh mục tài khoản")
                    .doesNotContain("không khớp", "690,923", "690.923", "công ty", "FE-DEBIT", "FE-CREDIT");
            assertThat(input.getDebit()).isEqualTo(increase ? "156" : "33810000000");
            assertThat(input.getCredit()).isEqualTo(increase ? "33810000000" : "156");
            var saved = InvTransaction.builder().id(100L).refType("AUDIT").refId(detailId)
                    .refHeaderCode("AUDIT-10").itemId(1L).lotId(4L).siteId(2L).warehouseId(3L)
                    .quantity(BigDecimal.ONE).unit("KG").unitCost(input.getUnitCost())
                    .totalAmount(input.getTotalAmount()).debit(input.getDebit()).credit(input.getCredit()).status(5).build();
            when(transactions.findByCompanyIdAndInvHeaderId(137L, 90L))
                    .thenAnswer(call -> List.of(saved).stream());
            for (int status : new int[]{5, 2}) {
                assertThatThrownBy(() -> business.validatePersisted(context,
                        InvHeader.builder().id(90L).type("AUDIT").transaction(direction)
                                .transCode("IN008").status(status).build()))
                        .isInstanceOf(BusinessException.class).hasMessage(message.getMessage());
            }
            // Khi MD tra du tai khoan, giu nguyen cau hinh va cho phep luu/gui duyet.
            when(md.getActiveLeafAccounts(context)).thenReturn(List.of(
                    AccountRefDTO.builder().accountCode("156").build(),
                    AccountRefDTO.builder().accountCode("33810000000").build()));
            assertThat(business.prepare(context, request, null)).isEmpty();
            assertThatCode(() -> business.validatePersisted(context,
                    InvHeader.builder().id(90L).type("AUDIT").transaction(direction)
                            .transCode("IN008").status(2).build())).doesNotThrowAnyException();
        }
    }

    @Test
    void thieuHoacMoHoTaiKhoanCauHinhBaoLoiTheoDong() {
        when(md.getTransByCode(context, "IN008")).thenReturn(TransCoaDTO.builder().items(List.of(
                AccountRefDTO.builder().accountCode("EXP")
                        .accountRefType(ApplicationConstants.AccountType.DEBIT.getValue()).build(),
                AccountRefDTO.builder().accountCode("INV")
                        .accountRefType(ApplicationConstants.AccountType.DEBIT.getValue()).build())).build());
        assertThat(business.prepare(context, request(List.of(row(11L, "AUDIT-10", 1))), null)).containsKey(-1L);
    }

    @Test
    void taiKhoanHangLayTheoItemDTOMaHandlerDungKhongLayBanDongBoCu() {
        var input = row(11L, "AUDIT-10", 1);
        assertThat(business.prepare(context, request(List.of(input)), null)).isEmpty();
        assertThat(input.getDebit()).isEqualTo("EXP");
        assertThat(input.getCredit()).isEqualTo("INV");
    }

    @Test
    void duLieuCuKhongResolveDuocPhaiChanKhongBoQuaHanMuc() {
        var unresolved = usage(null, 1, 4);
        when(transactions.findAuditAdjustmentUsage(anyLong(), anyCollection(), anyLong()))
                .thenReturn(List.of(unresolved));
        assertThatThrownBy(() -> business.prepare(context,
                request(List.of(row(11L, "AUDIT-10", 1), row(21L, "AUDIT-20", 1))), null))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    void suaGiuLaiDongCuVaLoaiChinhHeaderKhoiUsage() {
        var old = InvTransaction.builder().id(100L).companyId(137L).refType("AUDIT").refId(11L)
                .refHeaderCode("AUDIT-10").itemId(1L).lotId(4L).siteId(2L).warehouseId(3L)
                .quantity(new BigDecimal("9")).unit("KG").unitCost(new BigDecimal("9500"))
                .totalAmount(new BigDecimal("85500")).debit("EXP").credit("INV").status(1).build();
        when(transactions.findByCompanyIdAndInvHeaderId(137L, 90L)).thenAnswer(call -> List.of(old).stream());
        var request = request(List.of(row(11L, "AUDIT-10", 2), row(21L, "AUDIT-20", 1)));
        assertThat(business.prepare(context, request, InvHeader.builder().id(90L).build())).containsKey(-1L);
        verify(transactions).findAuditAdjustmentUsage(eq(137L), anyCollection(), eq(90L));
    }

    @ParameterizedTest
    @ValueSource(strings = {"service", "asset"})
    void serviceVaAssetBiChanKhiLuuGuiDuyetVaDuyetDieuChinhKiemKe(String type) {
        when(mdItemExchangeService.loadMdItemsWithExchanges(eq(context), anySet())).thenReturn(Map.of(1L,
                ItemDTO.builder().id(1L).code("ITEM").unit("KG").status(1).itemType(type).build()));
        InvRequest input = request(List.of(row(11L, "AUDIT-10", 1)));
        assertThat(business.prepare(context, input, null)).containsKey(-1L);
        InvTransaction saved = InvTransaction.builder().id(100L).refType("AUDIT").refId(11L)
                .refHeaderCode("AUDIT-10").itemId(1L).lotId(4L).siteId(2L).warehouseId(3L)
                .quantity(BigDecimal.ONE).unit("KG").unitCost(new BigDecimal("9500"))
                .totalAmount(new BigDecimal("9500")).debit("EXP").credit("INV").status(5).build();
        when(transactions.findByCompanyIdAndInvHeaderId(137L, 90L)).thenAnswer(call -> List.of(saved).stream());
        for (int status : List.of(5, 2)) {
            assertThatThrownBy(() -> business.validatePersisted(context, InvHeader.builder().id(90L)
                    .type("AUDIT").transaction("ADJ-OUT").status(status).build()))
                    .isInstanceOfSatisfying(BusinessException.class, error ->
                            assertThat(error.getCode()).isEqualTo("6413"));
        }
        verify(mdItemExchangeService, times(3)).loadMdItemsWithExchanges(eq(context), anySet());
        verify(mdItemExchangeService, never()).convertQuantity(anyLong(), any(), any(), any(), any(ItemDTO.class));
    }

    @ParameterizedTest
    @ValueSource(strings = {"service", "asset"})
    void loiLoaiHangDungMaTuDtoKhiMapEntityThieuItem(String type) {
        when(mdItemExchangeService.loadMdItemsWithExchanges(eq(context), anySet())).thenReturn(Map.of(1L,
                ItemDTO.builder().id(1L).code("ITEM").unit("KG").status(1).itemType(type).build()));

        InvRequest input = request(List.of(row(11L, "AUDIT-10", 1)));
        input.getItem().setShowError(false);
        var bundle = ResourceBundle.getBundle("language/message_vi");
        String expected = MessageFormat.format(bundle.getString(
                ApplicationConstants.ValidationCode.item_validate_non_inventory_type.getMsg()), "ITEM");
        try (var messages = mockStatic(MessageContext.class)) {
            messages.when(() -> MessageContext.getMessage(anyString(), any(Object[].class)))
                    .thenAnswer(call -> MessageFormat.format(bundle.getString(call.getArgument(0)),
                            (Object[]) call.getArgument(1)));
            assertThatThrownBy(() -> business.prepare(context, input, null))
                    .isInstanceOfSatisfying(BusinessException.class, error -> {
                        assertThat(error.getCode()).isEqualTo("6413");
                        assertThat(error.getMessage()).isEqualTo(expected);
                    });
            input.getItem().setShowError(true);
            assertThat(business.prepare(context, input, null).get(-1L)).singleElement().satisfies(message -> {
                assertThat(message.getField()).isEqualTo("item");
                assertThat(message.getMessage()).isEqualTo(expected);
            });
        }
        verify(mdItemExchangeService, times(2)).loadMdItemsWithExchanges(eq(context), eq(Set.of(1L)));
    }

    private InvRequest request(List<InvTransactionDTO> rows) {
        return InvRequest.builder().header(InvHeaderDTO.builder().type("AUDIT").transType("ADJ-OUT")
                .transCode("IN008").build()).item(TransactionRequest.<InvTransactionDTO>builder()
                .transactions(rows).showError(true).build()).build();
    }
    private InvTransactionDTO row(Long detailId, String code, int quantity) {
        return InvTransactionDTO.builder().refType("AUDIT").refHeaderCode(code).refId(detailId)
                .unit("KG").quantity(BigDecimal.valueOf(quantity)).build();
    }
    private InvAudit audit(long id) {
        return InvAudit.builder().id(id).code("AUDIT-" + id).companyId(137L).siteId(2L).warehouseId(3L).status(1).build();
    }
    private InvAuditDetail detail(long id, long auditId) {
        return InvAuditDetail.builder().id(id).auditId(auditId).itemId(1L).lotId(4L).unit("KG")
                .discrepancy(new BigDecimal("-10")).unitCost(new BigDecimal("9500")).build();
    }
    private LotMaster lot() {
        return LotMaster.builder().id(4L).itemId(1L).companyId(137L).code("LOT").siteId(2L).warehouseId(3L).build();
    }
    private InvTransactionRepo.AuditAdjustmentUsage usage(Long detailId, int status, int quantity) {
        var usage = mock(InvTransactionRepo.AuditAdjustmentUsage.class);
        when(usage.getDetailId()).thenReturn(detailId); when(usage.getStatus()).thenReturn(status);
        when(usage.getAuditId()).thenReturn(detailId == null ? null : (detailId == 11L ? 10L : 20L));
        when(usage.getItemId()).thenReturn(1L); when(usage.getLotCode()).thenReturn("LOT");
        when(usage.getUnit()).thenReturn("KG"); when(usage.getQuantity()).thenReturn(BigDecimal.valueOf(quantity));
        when(usage.getHeaderCode()).thenReturn("ADJ-OTHER");
        return usage;
    }
}
