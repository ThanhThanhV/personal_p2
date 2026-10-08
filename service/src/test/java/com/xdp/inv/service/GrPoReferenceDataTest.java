package com.xdp.inv.service;

import com.xdp.inv.model.InvHeader;
import com.xdp.inv.repository.InvHeaderRepo;
import com.xdp.inv.repository.custom.InvTransactionCustomRepo;
import com.xdp.inv.dto.request.GrPoReferenceRequest;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.dto.ItemDTO;
import com.xdp.scm_po.sdk.api.SharedGrHeaderAPI;
import com.xdp.scm_po.sdk.api.SharedGrTransactionAPI;
import com.xdp.scm_po.sdk.api.SharedRefUsagePoAPI;
import com.xdp.scm_po.sdk.dto.GrHeaderDTO;
import com.xdp.scm_po.sdk.dto.GrTransactionDTO;
import com.xdp.scm_po.sdk.dto.RefUsagePoDTO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageRequest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import java.math.BigDecimal;
import java.sql.Connection;
import java.util.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static com.xdp.scm_inv.sdk.utils.ApplicationConstants.*;

/** SQL that chay tren H2 rieng; khong mo ket noi database service/tenant dung chung. */
class GrPoReferenceDataTest {
    final RequestContext context = RequestContext.of(137L, "test");
    final DriverManagerDataSource dataSource = new DriverManagerDataSource("jdbc:h2:mem:grpo_" + UUID.randomUUID()
            + ";MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1", "sa", "");
    final JdbcTemplate jdbc = new JdbcTemplate(dataSource);
    final SharedGrHeaderAPI headers = mock(SharedGrHeaderAPI.class);
    final SharedGrTransactionAPI transactions = mock(SharedGrTransactionAPI.class);
    final SharedRefUsagePoAPI usages = mock(SharedRefUsagePoAPI.class);
    final InvTransactionCustomRepo local = new InvTransactionCustomRepo();
    final GrPoReferenceService service = new GrPoReferenceService(headers, transactions, usages, local, dataSource);
    final GrTransactionDTO source = GrTransactionDTO.builder().id(10L).headerCode("GR-1").itemId(20L)
            .siteId(30L).warehouseId(40L).quantity(BigDecimal.TEN).unit("EA").build();
    BigDecimal official = BigDecimal.ZERO;

    @BeforeEach void schema() {
        ReflectionTestUtils.setField(local, "dbSchema", "grpo_test");
        jdbc.execute("CREATE SCHEMA grpo_test");
        jdbc.execute("CREATE TABLE grpo_test.inv_header(id bigint primary key, company_id bigint, code varchar, trans_type varchar, status int, data varchar, application varchar)");
        jdbc.execute("CREATE TABLE grpo_test.inv_transaction(id bigint primary key, company_id bigint, inv_header_id bigint, ref_id bigint, ref_header_code varchar, item_id bigint, site_id bigint, warehouse_id bigint, quantity decimal, unit varchar, status int)");
        header(1L, 137L, "INV-1", 5, "{\"grPoSourceCode\":\"GR-1\",\"grPoSyncAuto\":false}");
        line(100L, 137L, 1L, "GR-1", "10", 5);
        when(headers.getByCodes(eq(context), anySet())).thenReturn(List.of(GrHeaderDTO.builder().code("GR-1").status(1).build()));
        when(transactions.getByIds(eq(context), anySet())).thenReturn(List.of(source));
        doAnswer(call -> {
            List<RefUsagePoDTO> refs = call.getArgument(1);
            BigDecimal total = refs.stream().map(RefUsagePoDTO::getQuantity).reduce(official, BigDecimal::add);
            if (total.compareTo(BigDecimal.TEN) > 0) throw new BusinessException(ValidationCode.gr_po_reference_invalid);
            return null;
        }).when(usages).validateOther(eq(context), anyList());
    }

    @Test void nhapMuoiChinMuoiVaMuoiMotGiuScopeKhongGhiUsage() throws Exception {
        try (Connection connection = dataSource.getConnection()) {
            for (String quantity : List.of("10", "9", "10")) {
                jdbc.update("UPDATE grpo_test.inv_transaction SET quantity=? WHERE id=100", new BigDecimal(quantity));
                service.validate(connection, context, pushed(), service.receiptLines(connection, context, 1L));
            }
            jdbc.update("UPDATE grpo_test.inv_transaction SET quantity=11 WHERE id=100");
            assertThatThrownBy(() -> service.validate(connection, context, pushed(), service.receiptLines(connection, context, 1L)))
                    .isInstanceOf(BusinessException.class);
        }
        verify(usages, never()).processSaveOther(any(), any());
    }

    @Test void phieuKhacBiChanKhiNguonConNhapHoacPendingVaKeoMotSauDuyetChin() throws Exception {
        header(2L, 137L, "INV-2", 5, "{}");
        line(200L, 137L, 2L, "GR-1", "1", 5);
        InvHeader manual = InvHeader.builder().id(2L).code("INV-2").transType("GR-PO").build();
        try (Connection connection = dataSource.getConnection()) {
            jdbc.update("UPDATE grpo_test.inv_transaction SET quantity=9 WHERE id=100");
            assertThatThrownBy(() -> service.validate(connection, context, manual, service.receiptLines(connection, context, 2L)))
                    .isInstanceOf(BusinessException.class);
            jdbc.update("UPDATE grpo_test.inv_header SET status=2 WHERE id=1");
            assertThatThrownBy(() -> service.validate(connection, context, manual, service.receiptLines(connection, context, 2L)))
                    .isInstanceOf(BusinessException.class);
            jdbc.update("UPDATE grpo_test.inv_header SET status=1 WHERE id=1");
            official = new BigDecimal("9");
            service.validate(connection, context, manual, service.receiptLines(connection, context, 2L));
            jdbc.update("UPDATE grpo_test.inv_transaction SET quantity=2 WHERE id=200");
            assertThatThrownBy(() -> service.validate(connection, context, manual, service.receiptLines(connection, context, 2L)))
                    .isInstanceOf(BusinessException.class);
        }
    }

    @Test void nhapKhacCungNguonCongGopTenantKhacKhongTinh() throws Exception {
        jdbc.update("UPDATE grpo_test.inv_header SET data='{}' WHERE id=1");
        jdbc.update("UPDATE grpo_test.inv_transaction SET quantity=6 WHERE id=100");
        header(2L, 137L, "INV-2", 5, "{}");
        line(200L, 137L, 2L, "GR-1", "5", 5);
        header(3L, 138L, "INV-3", 5, "{}");
        line(300L, 138L, 3L, "GR-1", "100", 5);
        try (Connection connection = dataSource.getConnection()) {
            InvHeader manual = pushed();
            manual.setData(Map.of());
            assertThatThrownBy(() -> service.validate(connection, context, manual, service.receiptLines(connection, context, 1L)))
                    .isInstanceOf(BusinessException.class);
            jdbc.update("UPDATE grpo_test.inv_transaction SET quantity=4 WHERE id=200");
            service.validate(connection, context, manual, service.receiptLines(connection, context, 1L));
        }
    }

    @Test void guiDuyetGhiUsageHuyGoVaRollbackGoiAPIBu() throws Exception {
        TransactionSynchronizationManager.initSynchronization();
        try (Connection connection = dataSource.getConnection()) {
            service.submit(connection, context, pushed());
            verify(usages).processSaveOther(eq(context), anyList());
            TransactionSynchronizationManager.getSynchronizations().forEach(sync -> sync.afterCompletion(TransactionSynchronization.STATUS_ROLLED_BACK));
            verify(usages).releaseOther(eq(context), anyList());
        } finally {
            TransactionSynchronizationManager.clearSynchronization();
        }
        reset(usages);
        TransactionSynchronizationManager.initSynchronization();
        try (Connection connection = dataSource.getConnection()) {
            service.release(connection, context, pushed());
            verify(usages).releaseOther(eq(context), anyList());
            TransactionSynchronizationManager.getSynchronizations().forEach(sync -> sync.afterCompletion(TransactionSynchronization.STATUS_ROLLED_BACK));
            verify(usages).processSaveOther(eq(context), anyList());
        } finally {
            TransactionSynchronizationManager.clearSynchronization();
        }
    }

    @Test void apiScopeMaSaiKhongFallbackVaPhieuGocChiThayNguonCuaNo() {
        InvHeaderRepo repo = mock(InvHeaderRepo.class);
        ItemService items = mock(ItemService.class);
        GrPoReferenceQueryService query = new GrPoReferenceQueryService(repo, headers, transactions, usages, service, items, dataSource);
        when(repo.findByCompanyIdAndCode(137L, "INV-1")).thenReturn(Optional.of(pushed()));
        GrPoReferenceRequest request = new GrPoReferenceRequest();
        request.setReceiptCode("BAD");
        assertThatThrownBy(() -> query.refs(context, request, PageRequest.of(0, 20))).isInstanceOf(BusinessException.class);
        request.setReceiptCode("INV-1");
        request.setGrCode("GR-OTHER");
        assertThatThrownBy(() -> query.lines(context, request, PageRequest.of(0, 20))).isInstanceOf(BusinessException.class);
        verify(headers, never()).inventoryReferences(any(), any(), any(), anyInt(), anyInt());
    }

    @Test void partialPOReferenceBiChanConGRKhongPOHopLe() throws Exception {
        try (Connection connection = dataSource.getConnection()) {
            service.validate(connection, context, pushed(), service.receiptLines(connection, context, 1L));
            source.setRefId(99L);
            assertThatThrownBy(() -> service.validate(connection, context, pushed(), service.receiptLines(connection, context, 1L)))
                    .isInstanceOf(BusinessException.class);
        }
    }

    @Test void manTaoMoiBoQuaPhieuHetLuongVaChoChonNhieuGrConLuong() {
        jdbc.update("UPDATE grpo_test.inv_header SET status=0 WHERE id=1");
        InvHeaderRepo repo = mock(InvHeaderRepo.class);
        ItemService items = mock(ItemService.class);
        var query = new GrPoReferenceQueryService(repo, headers, transactions, usages, service, items, dataSource);
        var second = GrTransactionDTO.builder().id(11L).headerCode("GR-2").itemId(20L)
                .siteId(30L).warehouseId(40L).quantity(BigDecimal.TEN).unit("EA").build();
        var third = GrTransactionDTO.builder().id(12L).headerCode("GR-3").itemId(20L)
                .siteId(30L).warehouseId(40L).quantity(BigDecimal.TEN).unit("EA").build();
        when(headers.inventoryReferences(eq(context), any(), any(), eq(0), eq(200))).thenReturn(List.of(
                GrHeaderDTO.builder().code("GR-1").inventorySynced(true).build(),
                GrHeaderDTO.builder().code("GR-2").syncAuto(true).inventorySynced(true).build(),
                GrHeaderDTO.builder().code("GR-3").syncAuto(false).build()));
        when(transactions.inventoryLines(eq(context), anySet())).thenAnswer(call -> {
            Set<String> codes = call.getArgument(1);
            return List.of(source, second, third).stream().filter(s -> codes.contains(s.getHeaderCode())).toList();
        });
        when(usages.inventoryUsages(eq(context), anySet())).thenReturn(List.of(
                RefUsagePoDTO.builder().sourceTransId(10L).targetCode("INV-OLD").quantity(BigDecimal.TEN).unit("EA").build()));
        when(items.getMapByIds(eq(context), anySet())).thenReturn(Map.of());
        for (String code : Arrays.asList(null, "", "#")) {
            var request = new GrPoReferenceRequest();
            request.setReceiptCode(code);
            var page = query.refs(context, request, PageRequest.of(0, 1));
            assertThat(page.getTotalElements()).isEqualTo(2);
            assertThat(page.getContent()).extracting(GrHeaderDTO::getCode).containsExactly("GR-2");
            request.setGrCode("GR-3");
            assertThat(query.lines(context, request, PageRequest.of(0, 20)).getContent())
                    .singleElement().satisfies(line -> assertThat(line.availableQuantity()).isEqualByComparingTo("10"));
        }
    }

    @Test void legacyPushedScopeVaCallbackThuTatCaNguonKeCaMotNguonLoi() {
        var legacy = InvHeader.builder().id(1L).code("GR-1").transType("GR-PO")
                .application(Application.scm_po_service.getValue()).build();
        service.preserveOrigin(legacy);
        assertThat(legacy.getData()).containsEntry(GR_PO_SOURCE_CODE, "GR-1");
        line(101L, 137L, 1L, "GR-2", "1", 5);
        doThrow(new IllegalStateException("API unavailable")).when(headers).updateInventorySync(context, "GR-1", false);
        TransactionSynchronizationManager.initSynchronization();
        try {
            service.reportApprovalResult(context, pushed());
            TransactionSynchronizationManager.getSynchronizations().forEach(
                    sync -> sync.afterCompletion(TransactionSynchronization.STATUS_ROLLED_BACK));
            verify(headers).updateInventorySync(context, "GR-1", false);
            verify(headers).updateInventorySync(context, "GR-2", false);
        } finally {
            TransactionSynchronizationManager.clearSynchronization();
        }
    }

    InvHeader pushed() {
        return InvHeader.builder().id(1L).code("INV-1").transType("GR-PO").status(5)
                .data(Map.of(GR_PO_SOURCE_CODE, "GR-1", GR_PO_SYNC_AUTO, false)).build();
    }
    void header(Long id, Long cid, String code, int status, String data) {
        jdbc.update("INSERT INTO grpo_test.inv_header VALUES(?,?,?,'GR-PO',?,?,'scm-po-service')", id, cid, code, status, data);
    }
    void line(Long id, Long cid, Long headerId, String gr, String quantity, int status) {
        jdbc.update("INSERT INTO grpo_test.inv_transaction VALUES(?,?,?,10,?,20,30,40,?,'EA',?)", id, cid, headerId, gr, new BigDecimal(quantity), status);
    }
}
