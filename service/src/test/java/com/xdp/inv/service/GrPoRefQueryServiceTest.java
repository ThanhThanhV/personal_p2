package com.xdp.inv.service;

import com.xdp.inv.integration.MdInventoryCatalog;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.xdp.inv.dto.request.GrPoRefRequest;
import com.xdp.inv.dto.response.GrPoLineResponse;
import com.xdp.inv.model.InvHeader;
import com.xdp.inv.repository.InvHeaderRepo;
import com.xdp.lib.dto.PageResponse;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_po.sdk.api.SharedGrHeaderAPI;
import com.xdp.scm_po.sdk.api.SharedGrTransactionAPI;
import com.xdp.scm_po.sdk.dto.GrHeaderDTO;
import com.xdp.scm_po.sdk.dto.GrInvLineDTO;
import com.xdp.scm_po.sdk.dto.GrTransactionDTO;
import com.xdp.scm_po.sdk.dto.RefUsagePoDTO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;

import java.math.BigDecimal;
import java.sql.Connection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.LongStream;
import javax.sql.DataSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anySet;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

/** Unit test scope va kha dung, khong tao database H2 hay goi service runtime. */
class GrPoRefQueryServiceTest {

    private final RequestContext context = RequestContext.of(137L, "tester");
    private final InvHeaderRepo receipts = mock(InvHeaderRepo.class);
    private final SharedGrHeaderAPI headers = mock(SharedGrHeaderAPI.class);
    private final SharedGrTransactionAPI transactions = mock(SharedGrTransactionAPI.class);
    private final GrPoRefService references = mock(GrPoRefService.class);
    private final MdInventoryCatalog items = mock(MdInventoryCatalog.class);
    private final DataSource dataSource = mock(DataSource.class);
    private final Connection connection = mock(Connection.class);
    private final GrPoRefQueryService query = new GrPoRefQueryService(
            receipts, headers, transactions, references, items, dataSource);

    @BeforeEach
    void setUp() throws Exception {
        when(dataSource.getConnection()).thenReturn(connection);
        when(items.itemsWithExchangesByIds(eq(context), anySet())).thenReturn(Map.of());
        when(references.otherDrafts(eq(connection), eq(context), any(), anySet(), anySet(), anyBoolean()))
                .thenReturn(List.of());
    }

    @Test
    void bodyRongGuiSnapshotVaNhanTrangTuPOKhongQuetNguon() throws Exception {
        GrPoRefRequest request = new ObjectMapper().readValue("{}", GrPoRefRequest.class);
        when(headers.inventoryReferencePage(eq(context), any(), eq(0), eq(1)))
                .thenReturn(new com.xdp.lib.dto.PageResponse<>(new org.springframework.data.domain.PageImpl<>(
                        List.of(GrHeaderDTO.builder().code("GR-1").build()), PageRequest.of(0, 1), 10)));
        Page<GrHeaderDTO> result = query.refs(context, request, PageRequest.of(0, 1));
        assertThat(result.getTotalElements()).isEqualTo(10);
        assertThat(result.getContent()).extracting(GrHeaderDTO::getCode).containsExactly("GR-1");
        verify(headers).inventoryReferencePage(eq(context), org.mockito.ArgumentMatchers.argThat(search ->
                search.getGrCode() == null && search.getReceiptCode() == null && search.getDrafts().isEmpty()), eq(0), eq(1));
        verifyNoInteractions(receipts, transactions);
    }

    @Test
    void refsGiuDuHaiMuoiPhieuVaTotalDaLocTuPO() {
        List<GrHeaderDTO> eligible = java.util.stream.LongStream.rangeClosed(9, 28)
                .<GrHeaderDTO>mapToObj(id -> GrHeaderDTO.builder().id(id).code("GR-" + id).build()).toList();
        when(headers.inventoryReferencePage(eq(context), any(), eq(0), eq(20)))
                .thenReturn(new PageResponse<>(new PageImpl<>(eligible, PageRequest.of(0, 20), 92)));

        Page<GrHeaderDTO> result = query.refs(context, new GrPoRefRequest(), PageRequest.of(0, 20));
        assertThat(result.getContent()).containsExactlyElementsOf(eligible);
        assertThat(result.getTotalElements()).isEqualTo(92);
        assertThat(result.getTotalPages()).isEqualTo(5);
        verify(headers).inventoryReferencePage(eq(context), any(), eq(0), eq(20));
        verifyNoMoreInteractions(headers);
        verifyNoInteractions(transactions, items);
    }

    @Test
    void linesThemOwnKhongLocLaiHayDoiTotalTrangPO() {
        List<GrInvLineDTO> eligible = java.util.stream.LongStream.rangeClosed(9, 28)
                .mapToObj(id -> new GrInvLineDTO(GrTransactionDTO.builder().id(id)
                        .headerCode("GR-1").itemId(20L).quantity(BigDecimal.TEN).unit("EA").build(),
                        new BigDecimal("9"), BigDecimal.ZERO, BigDecimal.ONE)).toList();
        when(transactions.inventoryLinePage(eq(context), any(), eq(0), eq(20)))
                .thenReturn(new PageResponse<>(new PageImpl<>(eligible, PageRequest.of(0, 20), 92)));
        GrPoRefRequest request = new GrPoRefRequest();
        request.setGrCode("GR-1");

        Page<GrPoLineResponse> result = query.lines(context, request, PageRequest.of(0, 20));
        assertThat(result.getContent()).hasSize(20);
        assertThat(result.getContent()).extracting(row -> row.source().getId())
                .containsExactlyElementsOf(eligible.stream().map(row -> row.source().getId()).toList());
        assertThat(result.getContent()).allSatisfy(row -> {
            assertThat(row.availableQuantity()).isEqualByComparingTo("1");
            assertThat(row.ownQuantity()).isEqualByComparingTo("0");
        });
        assertThat(result.getTotalElements()).isEqualTo(92);
        verify(transactions).inventoryLinePage(eq(context), any(), eq(0), eq(20));
        verifyNoMoreInteractions(transactions);
        verifyNoInteractions(headers);
        verify(items).itemsWithExchangesByIds(eq(context), anySet());
    }

    @Test
    void linesGiuThongTinItemSiteWarehouseVaSoLuongTotal() {
        GrTransactionDTO source = GrTransactionDTO.builder().id(10L).headerCode("GR-1")
                .itemId(20L).itemCode("ITEM-1").itemName("Hang mau")
                .siteId(30L).siteCode("SITE-1").siteName("Nha may 1")
                .warehouseId(40L).warehouseCode("WH-1").warehouseName("Kho 1")
                .quantity(BigDecimal.TEN).unit("EA").build();
        when(transactions.inventoryLinePage(eq(context), any(), eq(0), eq(20)))
                .thenReturn(new PageResponse<>(new PageImpl<>(List.of(
                        new GrInvLineDTO(source, new BigDecimal("6"), BigDecimal.ONE, new BigDecimal("3"))),
                        PageRequest.of(0, 20), 25)));
        GrPoRefRequest request = new GrPoRefRequest();
        request.setGrCode("GR-1");

        Page<GrPoLineResponse> result = query.lines(context, request, PageRequest.of(0, 20));
        assertThat(result.getTotalElements()).isEqualTo(25);
        assertThat(result.getContent()).singleElement().satisfies(row -> {
            assertThat(row.source()).isSameAs(source);
            assertThat(row.source().getItemName()).isEqualTo("Hang mau");
            assertThat(row.source().getSiteName()).isEqualTo("Nha may 1");
            assertThat(row.source().getWarehouseName()).isEqualTo("Kho 1");
            assertThat(row.availableQuantity()).isEqualByComparingTo("3");
            assertThat(row.usedQuantity()).isEqualByComparingTo("6");
            assertThat(row.draftQuantity()).isEqualByComparingTo("1");
            assertThat(row.ownQuantity()).isEqualByComparingTo("0");
        });
    }

    @Test
    void bodyRongKhongTheLayDongKhiChuaChonGR() {
        assertThatThrownBy(() -> query.lines(context, new GrPoRefRequest(), PageRequest.of(0, 20)))
                .isInstanceOf(BusinessException.class);
        verifyNoInteractions(headers, transactions, dataSource);
    }

    @Test
    void scopeVaSnapshotReservedGuiTuDBKhongTuPayload() throws Exception {
        InvHeader receipt = InvHeader.builder().id(1L).code("INV-1").build();
        when(receipts.findByCompanyIdAndCode(137L, "INV-1")).thenReturn(Optional.of(receipt));
        when(references.supports(receipt)).thenReturn(true);
        when(references.sourceCode(receipt)).thenReturn("GR-1");
        when(headers.inventoryReferencePage(eq(context), any(), eq(0), eq(20)))
                .thenReturn(new com.xdp.lib.dto.PageResponse<>(org.springframework.data.domain.Page.empty(PageRequest.of(0, 20))));
        GrPoRefRequest request = new GrPoRefRequest();
        request.setReceiptCode(" INV-1 ");
        request.setKeyword("GR-OTHER");
        query.refs(context, request, PageRequest.of(0, 20));
        verify(headers).inventoryReferencePage(eq(context), org.mockito.ArgumentMatchers.argThat(search ->
                "GR-1".equals(search.getGrCode()) && "INV-1".equals(search.getReceiptCode())
                        && search.getKeyword() == null), eq(0), eq(20));
        request.setGrCode("GR-OTHER");
        assertThatThrownBy(() -> query.lines(context, request, PageRequest.of(0, 20)))
                .isInstanceOf(BusinessException.class);
        verifyNoInteractions(transactions);
    }

    @Test
    void linesGiuSoLieuPOVaThemOwnKhongTruHaiLan() throws Exception {
        InvHeader receipt = InvHeader.builder().id(1L).code("INV-1").build();
        when(receipts.findByCompanyIdAndCode(137L, "INV-1")).thenReturn(Optional.of(receipt));
        when(references.supports(receipt)).thenReturn(true);
        when(references.sourceCode(receipt)).thenReturn("GR-1");
        when(references.receiptLines(connection, context, 1L)).thenReturn(List.of());
        when(references.toUsages(List.of())).thenReturn(List.of(RefUsagePoDTO.builder()
                .sourceTransId(10L).quantity(new BigDecimal("9")).unit("EA").build()));
        GrTransactionDTO source = GrTransactionDTO.builder().id(10L).headerCode("GR-1").itemId(20L)
                .quantity(BigDecimal.TEN).unit("EA").build();
        when(transactions.inventoryLinePage(eq(context), any(), eq(0), eq(20))).thenReturn(
                new com.xdp.lib.dto.PageResponse<>(new org.springframework.data.domain.PageImpl<>(List.of(
                        new com.xdp.scm_po.sdk.dto.GrInvLineDTO(source, BigDecimal.ONE, BigDecimal.ZERO,
                                new BigDecimal("9"))), PageRequest.of(0, 20), 1)));
        GrPoRefRequest request = new GrPoRefRequest();
        request.setReceiptCode("INV-1");
        request.setGrCode(" GR-1 ");
        assertThat(query.lines(context, request, PageRequest.of(0, 20)).getContent()).singleElement().satisfies(row -> {
            assertThat(row.availableQuantity()).isEqualByComparingTo("9");
            assertThat(row.ownQuantity()).isEqualByComparingTo("9");
            assertThat(row.usedQuantity()).isEqualByComparingTo("1");
        });
        verify(items).itemsWithExchangesByIds(eq(context), anySet());
    }

    @Test
    void loiPOKhongTraTrangRong() {
        when(headers.inventoryReferencePage(eq(context), any(), eq(0), eq(20)))
                .thenThrow(new BusinessException("PO unavailable"));
        assertThatThrownBy(() -> query.refs(context, new GrPoRefRequest(), PageRequest.of(0, 20)))
                .isInstanceOf(BusinessException.class).hasMessageContaining("PO unavailable");
    }

    @ParameterizedTest
    @ValueSource(ints = {990, 1000})
    void linesNhanTrangLonBangMotLanGoiPO(int size) throws Exception {
        PageRequest page = PageRequest.of(0, size);
        List<GrInvLineDTO> sources = LongStream.rangeClosed(1, size)
                .mapToObj(id -> new GrInvLineDTO(GrTransactionDTO.builder().id(id).itemId(id)
                        .unit("EA").quantity(BigDecimal.TEN).build(),
                        BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.TEN)).toList();
        when(transactions.inventoryLinePage(eq(context), any(), eq(0), eq(size)))
                .thenReturn(new PageResponse<>(new PageImpl<>(sources, page, size + 10L)));
        GrPoRefRequest request = new GrPoRefRequest();
        request.setGrCode("GR-1");

        Page<GrPoLineResponse> result = query.lines(context, request, page);

        assertThat(result.getContent()).hasSize(size);
        assertThat(result.getTotalElements()).isEqualTo(size + 10L);
        assertThat(result.getSize()).isEqualTo(size);
        assertThat(result.getContent()).allSatisfy(row -> {
            assertThat(row.availableQuantity()).isEqualByComparingTo("10");
            assertThat(row.ownQuantity()).isEqualByComparingTo("0");
        });
        verify(transactions).inventoryLinePage(eq(context), any(), eq(0), eq(size));
        verifyNoMoreInteractions(transactions);
        verify(references).otherDrafts(eq(connection), eq(context), any(), eq(Set.of("GR-1")),
                anySet(), eq(false));
        verifyNoInteractions(headers, receipts);
    }

    @Test
    void linesChanQuaMotNghinUnpagedVaOffsetTranTruocIO() {
        GrPoRefRequest request = new GrPoRefRequest();
        request.setGrCode("GR-1");
        for (Pageable page : List.of(PageRequest.of(0, 1001), Pageable.unpaged(),
                PageRequest.of(Integer.MAX_VALUE, 1000))) {
            assertThatThrownBy(() -> query.lines(context, request, page)).isInstanceOf(BusinessException.class);
        }
        verifyNoInteractions(headers, transactions, receipts, dataSource);
    }

    @Test
    void maKhoSaiKhongFallbackVaSizeQuaLonBiChan() {
        GrPoRefRequest request = new GrPoRefRequest();
        request.setReceiptCode("UNKNOWN");
        assertThatThrownBy(() -> query.refs(context, request, PageRequest.of(0, 20)))
                .isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> query.refs(context, new GrPoRefRequest(), PageRequest.of(0, 201)))
                .isInstanceOf(BusinessException.class);
        verifyNoInteractions(headers, transactions, dataSource);
    }
}
