package com.xdp.inv.handler.sync_calculation.adjust;

import com.xdp.inv.integration.MdInventoryCatalog;

import com.xdp.inv.integration.MdItemExchangeService;

import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.xdp.inv.dto.request.InvRequest;
import com.xdp.inv.handler.sync_calculation.CalculationResult;
import com.xdp.inv.handler.sync_calculation.common.CalculationBusiness;
import com.xdp.inv.service.*;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.math.MathContext;
import java.time.Instant;
import java.util.*;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Kiểm tra contract và tính tồn kiểm kê; fixture độc lập, không ghi DB beta. */
class AuditAdjustmentFlowTest {
    private final JsonMapper mapper = JsonMapper.builder().addModule(new JavaTimeModule()).build();

    @Test
    void payloadV2NhanDuHaiDongVaNgayInstant() throws Exception {
        InvRequest request = mapper.readValue("""
                {"header":{"transCode":"IN008","transaction":"ADJ-OUT","type":"AUDIT",
                 "refCode":"AUDIT-20261001_00003","period":"202610",
                 "transDate":"2026-10-16T00:00:00+07:00","documentDate":"2026-10-16T00:00:00+07:00"},
                 "item":{"showError":false,"transactions":[
                  {"itemCode":"1101002","lotCode":"LOT-1101002-01-10-2026-00002","siteCode":"NM02",
                   "warehouseCode":"WH","quantity":10,"unit":"KG","unitCost":9500,"totalAmount":95000,"debit":"EXPENSE"},
                  {"itemCode":"1101002","lotCode":"LOT-1101002-01-10-2026-00003","siteCode":"NM02",
                   "warehouseCode":"WH","quantity":10,"unit":"KG","unitCost":9000,"totalAmount":90000,"debit":"EXPENSE"}]}}
                """, InvRequest.class);
        assertThat(request.getHeader().getTransDate()).isEqualTo(Instant.parse("2026-10-15T17:00:00Z"));
        assertThat(request.getHeader().getType()).isEqualTo("AUDIT");
        assertThat(request.getItem().isShowError()).isFalse();
        assertThat(request.getItem().getTransactions()).hasSize(2);
        assertThat(request.getItem().getTransactions().stream().map(InvTransactionDTO::getTotalAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add)).isEqualByComparingTo("185000");
        assertThat(request.getItem().getTransactions()).allSatisfy(row -> {
            assertThat(row.getQuantity()).isEqualByComparingTo("10");
            assertThat(row.getDebit()).isEqualTo("EXPENSE");
        });
    }

    @Test
    void payloadCuKhongDuocMapThanhHeaderHayChiTietV2() throws Exception {
        InvRequest request = mapper.readValue("""
                {"transCode":"IN008","type":"AUDIT","lotTransactionDTOs":[{"auditId":689451480787200,"differentQuantity":-10}]}
                """, InvRequest.class);
        assertThat(request.getHeader()).isNull();
        assertThat(request.getItem()).isNull();
    }

    @Test
    void instantKhongNhanOffsetThieuDauHaiCham() {
        assertThatThrownBy(() -> mapper.readValue("""
                {"header":{"transDate":"2026-10-16T00:00:00+0700"}}
                """, InvRequest.class)).isInstanceOf(com.fasterxml.jackson.databind.exc.InvalidFormatException.class);
    }

    @Test
    void duyetGiamHaiLoPhaiDongBoTonKhoSiteVaLichSu() {
        Fixture f = new Fixture();
        f.calculate();
        assertThat(f.result.getLots()).extracting(LotMasterDTO::getAvailable)
                .usingComparatorForType(BigDecimal::compareTo, BigDecimal.class)
                .containsExactlyInAnyOrder(new BigDecimal("220"), new BigDecimal("120"));
        assertThat(f.result.getLots().stream().map(LotMasterDTO::getTotalAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add)).isEqualByComparingTo("3170000");
        assertThat(f.result.getItemWarehouses()).singleElement().satisfies(warehouse -> {
            assertThat(warehouse.getOnHand()).isEqualByComparingTo("340");
            assertThat(warehouse.getAvailable()).isEqualByComparingTo("340");
            assertThat(warehouse.getAllocated()).isEqualByComparingTo("0");
        });
        assertThat(f.result.getItemSites()).singleElement().satisfies(site -> {
            assertThat(site.getAvailable()).isEqualByComparingTo("340");
            assertThat(site.getAverageCost()).isCloseTo(new BigDecimal("3170000")
                    .divide(new BigDecimal("340"), MathContext.DECIMAL128), within(new BigDecimal("0.000000000001")));
        });
        assertThat(f.result.getLotHistories()).hasSize(2);
        assertThat(f.result.getItemWarehouseHistories()).hasSize(2);
        assertThat(f.result.getItemSiteHistories()).hasSize(1);
    }

    @Test
    void khongDuTonLoPhaiChanTruocKhiGhiBatch() {
        Fixture f = new Fixture();
        f.rows.getFirst().setQuantity(new BigDecimal("231"));
        assertThatThrownBy(f::calculate).isInstanceOf(BusinessException.class);
        assertThat(f.result.getLots()).isNullOrEmpty();
        assertThat(f.result.getItemWarehouses()).isNullOrEmpty();
    }

    @Test
    void tonDangGiuPhaiDuocBaoToanKhiKiemKeGiam() {
        Fixture f = new Fixture();
        f.warehouse.setAllocated(new BigDecimal("30"));
        f.warehouse.setAvailable(new BigDecimal("330"));
        f.calculate();
        assertThat(f.warehouse.getOnHand()).isEqualByComparingTo("340");
        assertThat(f.warehouse.getAllocated()).isEqualByComparingTo("30");
        assertThat(f.warehouse.getAvailable()).isEqualByComparingTo("310");
    }

    @Test
    void khongDuKhaDungSauKhiTruPhanGiuPhaiChan() {
        Fixture f = new Fixture();
        f.warehouse.setAllocated(new BigDecimal("350"));
        f.warehouse.setAvailable(BigDecimal.TEN);
        assertThatThrownBy(f::calculate).isInstanceOf(BusinessException.class);
        assertThat(f.result.getItemWarehouses()).isEmpty();
    }

    @Test
    void tonLoDuNhungTonKhoThieuVanPhaiChan() {
        Fixture f = new Fixture();
        f.warehouse.setOnHand(BigDecimal.TEN);
        f.warehouse.setAvailable(BigDecimal.TEN);
        assertThatThrownBy(f::calculate).isInstanceOf(BusinessException.class);
    }

    @Test
    void thieuBucketKhoKhongDuocTaoTonAm() {
        Fixture f = new Fixture();
        f.warehouseMap.clear();
        assertThatThrownBy(f::calculate).isInstanceOf(BusinessException.class);
    }

    @Test
    void thieuMotLoKhongDuocDuyetMotPhan() {
        Fixture f = new Fixture();
        f.lotMap.remove(2L);
        assertThatThrownBy(f::calculate).isInstanceOf(BusinessException.class);
        assertThat(f.result.getLots()).isEmpty();
    }

    @Test
    void loiKhongThrowVanPhaiTraErrorVaKhongCoBatchDeLuu() {
        Fixture f = new Fixture();
        f.rows.getFirst().setQuantity(new BigDecimal("231"));
        ReflectionTestUtils.invokeMethod(f.handler, "processCalculation", f.context, f.header, f.result, false, false);
        assertThat(f.result.getValidate()).containsEntry("status", "error");
        assertThat(f.result.getLots()).isEmpty();
        assertThat(f.result.getItemWarehouses()).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"", " "})
    void thieuDonViPhaiChanTruocTinhTon(String unit) {
        Fixture f = new Fixture();
        f.rows.getFirst().setUnit(unit);
        assertThatThrownBy(f::calculate).isInstanceOf(BusinessException.class);
        assertThat(f.result.getLots()).isEmpty();
    }

    @Test
    void kiemKeTangCongDuHaiLoKhoVaSite() {
        Fixture f = new Fixture();
        f.header.setTransaction("ADJ-IN");
        f.calculate();
        assertThat(f.warehouse.getOnHand()).isEqualByComparingTo("380");
        assertThat(f.result.getItemSites().getFirst().getAvailable()).isEqualByComparingTo("380");
        assertThat(f.result.getLots()).extracting(LotMasterDTO::getAvailable)
                .usingComparatorForType(BigDecimal::compareTo, BigDecimal.class)
                .containsExactlyInAnyOrder(new BigDecimal("240"), new BigDecimal("140"));
    }

    @Test
    void giamHetTonDongLoVaKhoVeKhong() {
        Fixture f = new Fixture();
        f.rows.getFirst().setQuantity(new BigDecimal("230"));
        f.rows.getLast().setQuantity(new BigDecimal("130"));
        f.calculate();
        assertThat(f.warehouse.getOnHand()).isEqualByComparingTo("0");
        assertThat(f.result.getLots()).allSatisfy(lot -> assertThat(lot.getAvailable()).isEqualByComparingTo("0"));
        assertThat(f.result.getItemSites().getFirst().getAverageCost()).isEqualByComparingTo("0");
    }

    @Test
    void haiDongCungLoPhaiCongDonKhongDuocGhiDeMovement() {
        Fixture f = new Fixture();
        f.rows.getLast().setLotId(1L);
        f.rows.getLast().setUnitCost(new BigDecimal("9500"));
        f.lotMap.remove(2L);
        f.calculate();
        assertThat(f.result.getLots()).singleElement().satisfies(lot ->
                assertThat(lot.getAvailable()).isEqualByComparingTo("210"));
        assertThat(f.warehouse.getOnHand()).isEqualByComparingTo("340");
        assertThat(f.result.getItemSites().getFirst().getAvailable()).isEqualByComparingTo("340");
        assertThat(f.result.getLotHistories()).hasSize(2);
        assertThat(f.result.getItemWarehouseHistories()).hasSize(2);
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void thieuTaiKhoanPhaiBaoLoiKhongTaoHachToan(boolean showError) {
        InvAccountingService accounting = new InvAccountingService(null, null, null, mock(AccountUsageValidator.class));
        com.xdp.inv.dto.response.RefTransactionResponse refs = new com.xdp.inv.dto.response.RefTransactionResponse();
        Map<Long, List<InfoMessageDTO>> errors = new HashMap<>();
        InvTransactionDTO row = InvTransactionDTO.builder().id(1L).checkId(1L).build();
        if (showError) {
            assertThat(accounting.processInvAccounting(RequestContext.of(137L, "test"),
                    "ADJ-OUT", row, refs, true, errors)).isFalse();
            assertThat(errors.get(1L)).singleElement().satisfies(error -> assertThat(error.getField()).isEqualTo("debit"));
        } else {
            assertThatThrownBy(() -> accounting.processInvAccounting(RequestContext.of(137L, "test"),
                    "ADJ-OUT", row, refs, false, errors)).isInstanceOf(BusinessException.class);
        }
        assertThat(refs.getInvAccountingDTOs()).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"ADJ-IN", "ADJ-OUT"})
    void khongDuocDuyetLaiPhieuDaDuyet(String transaction) {
        AdjustCalculationHandler handler = new AdjustCalculationHandler();
        InvHeaderDTO header = InvHeaderDTO.builder().id(100L).transaction(transaction).type("AUDIT").build();
        assertThatThrownBy(() -> handler.calculate(RequestContext.of(137L, "test"),
                com.xdp.scm_inv.sdk.utils.ApplicationConstants.STATUS_APPROVED, header, true))
                .isInstanceOf(BusinessException.class);
    }

    @ParameterizedTest
    @CsvSource({"AUDIT,ADJ-IN", "AUDIT,ADJ-OUT", "DIRECT,ADJ-IN", "DIRECT,ADJ-OUT", "INVOICE,ADJ-IN", "INVOICE,ADJ-OUT"})
    void caBaLoaiTangGiamGiuDungCachTinhQuantityVaAmount(String type, String transaction) {
        Fixture f = new Fixture();
        f.header.setType(type);
        f.header.setTransaction(transaction);
        // Tiền điều chỉnh trực tiếp/hóa đơn khác qty*cost: kiểm kê không được áp công thức sang hai loại này.
        f.rows.getFirst().setTotalAmount(new BigDecimal("100000"));
        f.rows.getLast().setTotalAmount(new BigDecimal("92000"));
        f.calculate();
        boolean increase = transaction.equals("ADJ-IN");
        BigDecimal closingQty = new BigDecimal(increase ? "380" : "340");
        BigDecimal movementAmount = new BigDecimal(type.equals("AUDIT") ? "185000" : "192000");
        BigDecimal closingAmount = new BigDecimal("3355000").add(increase ? movementAmount : movementAmount.negate());
        assertThat(f.warehouse.getOnHand()).isEqualByComparingTo(closingQty);
        assertThat(f.result.getItemSites()).singleElement().satisfies(site -> {
            assertThat(site.getAvailable()).isEqualByComparingTo(closingQty);
            assertThat(site.getAverageCost()).isCloseTo(closingAmount.divide(closingQty, MathContext.DECIMAL128),
                    within(new BigDecimal("0.000000000001")));
        });
        assertThat(f.result.getLots()).extracting(LotMasterDTO::getAvailable)
                .usingComparatorForType(BigDecimal::compareTo, BigDecimal.class)
                .containsExactlyInAnyOrder(new BigDecimal(increase ? "240" : "220"), new BigDecimal(increase ? "140" : "120"));
        assertThat(f.result.getLotHistories()).hasSize(2);
        assertThat(f.result.getItemWarehouseHistories()).hasSize(2);
        assertThat(f.result.getItemSiteHistories()).hasSize(1);
    }

    @ParameterizedTest
    @CsvSource({"DIRECT,ADJ-IN", "DIRECT,ADJ-OUT", "INVOICE,ADJ-IN", "INVOICE,ADJ-OUT"})
    void dieuChinhChiGiaTriKhongDuocBiGuardKiemKeChan(String type, String transaction) {
        Fixture f = new Fixture();
        f.header.setType(type);
        f.header.setTransaction(transaction);
        f.rows.forEach(row -> { row.setQuantity(BigDecimal.ZERO); row.setTotalAmount(new BigDecimal("1000")); });
        // Điều chỉnh giá trị không xuất quantity; không dùng rule yêu cầu bucket nguồn của kiểm kê giảm.
        f.warehouseMap.clear();
        f.calculate();
        assertThat(f.result.getValidate()).containsEntry("status", "success");
        assertThat(f.result.getLots()).extracting(LotMasterDTO::getAvailable)
                .usingComparatorForType(BigDecimal::compareTo, BigDecimal.class)
                .containsExactlyInAnyOrder(new BigDecimal("230"), new BigDecimal("130"));
        assertThat(f.result.getItemWarehouses().getFirst().getOnHand()).isEqualByComparingTo("0");
        assertThat(f.result.getItemSites().getFirst().getAvailable()).isEqualByComparingTo("360");
        BigDecimal closingAmount = new BigDecimal("3355000").add(new BigDecimal(transaction.equals("ADJ-IN") ? "2000" : "-2000"));
        assertThat(f.result.getItemSites().getFirst().getAverageCost()).isCloseTo(
                closingAmount.divide(new BigDecimal("360"), MathContext.DECIMAL128), within(new BigDecimal("0.000000000001")));
    }

    private static class Fixture {
        final AdjustCalculationHandler handler = new AdjustCalculationHandler();
        final RequestContext context = RequestContext.of(137L, "audit-test");
        final List<LotTransactionDTO> rows = List.of(row(1L, "9500"), row(2L, "9000"));
        final CalculationResult result = CalculationResult.builder()
                .validate(new HashMap<>(Map.of("status", "success"))).lotTransactions(rows).build();
        final InvHeaderDTO header = InvHeaderDTO.builder().id(100L).companyId(137L)
                .code("ADJ-TEST").transaction("ADJ-OUT").type("AUDIT").period("202610")
                .transDate(Instant.parse("2026-10-15T17:00:00Z")).build();
        final Map<Long, LotMasterDTO> lotMap = new HashMap<>(Map.of(
                1L, lot(1L, "230", "9500"), 2L, lot(2L, "130", "9000")));
        final ItemWarehouseDTO warehouse = ItemWarehouseDTO.builder().id(10L).companyId(137L)
                .itemId(500L).siteId(100L).warehouseId(200L).unit("KG")
                .onHand(new BigDecimal("360")).available(new BigDecimal("360")).allocated(BigDecimal.ZERO).build();
        final Map<String, ItemWarehouseDTO> warehouseMap = new HashMap<>(Map.of(
                CalculationBusiness.buildKeyItemWarehouse(lotMap.get(1L)), warehouse));

        Fixture() {
            ConfigService config = mock(ConfigService.class);
            LotService lots = mock(LotService.class);
            ItemWarehouseService warehouses = mock(ItemWarehouseService.class);
            ItemSiteService sites = mock(ItemSiteService.class);
            MdItemExchangeService mdItemExchangeService = mock(MdItemExchangeService.class);
            ReflectionTestUtils.setField(handler, "mdCatalog", mock(MdInventoryCatalog.class));
            ReflectionTestUtils.setField(handler, "configService", config);
            ReflectionTestUtils.setField(handler, "lotService", lots);
            ReflectionTestUtils.setField(handler, "itemWarehouseService", warehouses);
            ReflectionTestUtils.setField(handler, "itemSiteService", sites);
            ReflectionTestUtils.setField(handler, "mdItemExchangeService", mdItemExchangeService);
            when(lots.getLotMasterDTOByIds(eq(context), anySet())).thenReturn(lotMap);
            when(warehouses.getItemWarehouseDTOByIdsMap(eq(context), anySet(), anySet(), anySet(), anySet()))
                    .thenReturn(warehouseMap);
            ItemSiteDTO site = ItemSiteDTO.builder().id(20L).companyId(137L).itemId(500L).siteId(100L).unit("KG")
                    .available(new BigDecimal("360")).averageCost(new BigDecimal("3355000")
                            .divide(new BigDecimal("360"), MathContext.DECIMAL128)).build();
            when(sites.getItemSiteDTOByIdsMap(eq(context), anySet(), anySet())).thenReturn(new HashMap<>(Map.of(
                    new CalculationBusiness.ItemSiteKey("KG", 500L, 100L).toKey(), site)));
        }

        void calculate() {
            // Chạy logic tính toán thật, chỉ mock dữ liệu đọc; không gọi bước lưu hay phát sự kiện.
            ReflectionTestUtils.invokeMethod(handler, "processCalculation", context, header, result, false, true);
        }

        static LotTransactionDTO row(Long id, String cost) {
            return LotTransactionDTO.builder().id(id).invTransactionId(id + 1000).lotId(id)
                    .itemId(500L).siteId(100L).warehouseId(200L).unit("KG").unitBase("KG")
                    .quantity(BigDecimal.TEN).unitCost(new BigDecimal(cost)).unitCostAtTime(new BigDecimal(cost))
                    .totalAmount(new BigDecimal(cost).multiply(BigDecimal.TEN)).pricingMethod("FIFO").build();
        }

        static LotMasterDTO lot(Long id, String qty, String cost) {
            return LotMasterDTO.builder().id(id).companyId(137L).code("LOT-" + id).status(1)
                    .itemId(500L).siteId(100L).warehouseId(200L).unit("KG")
                    .quantity(new BigDecimal(qty)).available(new BigDecimal(qty)).unitCost(new BigDecimal(cost))
                    .totalAmount(new BigDecimal(qty).multiply(new BigDecimal(cost))).build();
        }
    }
}
