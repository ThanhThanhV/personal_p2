package com.xdp.inv.service;

import com.xdp.inv.dto.request.InvRequest;
import com.xdp.inv.dto.response.InvResponse;
import com.xdp.inv.handler.transaction.TransactionProcessor;
import com.xdp.inv.model.InvHeader;
import com.xdp.inv.repository.InvHeaderRepo;
import com.xdp.inv.repository.LotTransactionRepo;
import com.xdp.inv.serial.orchestration.SerialFacade;
import com.xdp.inv.service.header.InvHeaderWriter;
import com.xdp.inv.service.support.SupportService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.utils.StaticContextAccessor;
import com.xdp.md.sdk.dto.TransactionTypeDTO;
import com.xdp.md.sdk.shared.TransactionTypeSharedService;
import com.xdp.md.sdk.shared.UnitSharedService;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.dto.InfoMessageDTO;
import com.xdp.scm_inv.sdk.dto.request.TransactionRequest;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.*;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.annotation.AnnotationTransactionAttributeSource;
import org.springframework.transaction.interceptor.TransactionInterceptor;

import javax.sql.DataSource;
import java.sql.Connection;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class InvHeaderSingleWriteTest {
    @Mock
    InvHeaderRepo repo;
    @Mock
    InvHeaderWriter writer;
    @Mock
    LotTransactionRepo lotTransactionRepo;
    @Mock
    UnitSharedService unitSharedService;
    @Mock
    TransactionTypeSharedService transactionTypeSharedService;
    @Mock
    TransactionTypeMappingService mapping;
    @Mock
    SupportService support;
    @Mock
    SerialFacade serial;
    @Mock
    TransactionProcessor details;
    @Mock
    ReceiptExpiryService receiptExpiryService;
    @Mock
    GiDoReferenceService giDoReferences;
    @Spy
    @InjectMocks
    InvHeaderService service;

    final RequestContext context = RequestContext.of(137L, "tester");
    InvHeaderDTO dto;

    @BeforeEach
    void setup() {
        Instant now = Instant.parse("2026-10-22T08:00:00Z");
        dto = InvHeaderDTO.builder().code("GR-TEST").transCode("IN001").transType("GR-INT")
                .transaction("GR").type("INV-08").requestSourceType("DIRECT")
                .transDate(now).documentDate(now).documentNo("DOC-TEST").period("202610")
                .currency("VND").totalAmount(new BigDecimal("9999")).build();
    }

    void bindType() {
        TransactionTypeDTO type = new TransactionTypeDTO();
        type.setType("GR-INT");
        when(transactionTypeSharedService.getByCode(137L, "tester", "IN001")).thenReturn(type);
    }

    InvRequest request() {
        TransactionRequest<InvTransactionDTO> rows = new TransactionRequest<>();
        rows.setTransactions(List.of(InvTransactionDTO.builder().id(-1L).build()));
        return InvRequest.builder().header(dto).item(rows).build();
    }

    @Test
    void createV2ChiInsertSauKhiChiTietChotTongTien() {
        bindType();
        doReturn("GR-TEST").when(service).generateCode(context, dto);
        doReturn("DOC-TEST").when(service).generateDocumentNo(context, dto);
        when(details.process(eq(context), eq("GR-INT"), any(), any())).thenAnswer(call -> {
            call.<InvHeader>getArgument(2).setTotalAmount(new BigDecimal("120"));
            return Map.of();
        });
        try (MockedStatic<StaticContextAccessor> beans = mockStatic(StaticContextAccessor.class)) {
            beans.when(() -> StaticContextAccessor.getBean(TransactionProcessor.class)).thenReturn(details);
            service.createV2(context, request());
        }
        ArgumentCaptor<InvHeader> finalHeader = ArgumentCaptor.forClass(InvHeader.class);
        InOrder order = inOrder(details, receiptExpiryService, writer, serial);
        order.verify(details).process(eq(context), eq("GR-INT"), any(), any());
        order.verify(receiptExpiryService).validateDraft(eq(context), any(), eq(false), eq(false));
        order.verify(writer).insert(eq(context), finalHeader.capture());
        // Serial import hiện kiểm tra header từ DB, chạy sau final INSERT trong cùng transaction.
        order.verify(serial).create(context, dto);
        assertThat(finalHeader.getValue().getTotalAmount()).isEqualByComparingTo("120");
        assertThat(dto.getTotalAmount()).isEqualByComparingTo("120");
        verify(writer, never()).update(any(), any());
        verify(repo, never()).save(any());
        verify(repo, never()).updateTotalAmount(anyLong(), anyLong());
    }

    @Test
    void updateV2ChiGhiSnapshotSauChiTietVaKhongDungJpaSave() {
        bindType();
        InvHeader old = InvHeader.builder().id(10L).companyId(137L).code(dto.getCode()).transCode(dto.getTransCode())
                .transType("GR-INT").transaction("GR").status(ApplicationConstants.STATUS_NEW).version(4L).build();
        when(repo.findByCompanyIdAndId(137L, 10L)).thenReturn(Optional.of(old));
        when(details.process(eq(context), eq("GR-INT"), eq(old), any())).thenAnswer(call -> {
            old.setTotalAmount(new BigDecimal("120"));
            return Map.of();
        });
        try (MockedStatic<StaticContextAccessor> beans = mockStatic(StaticContextAccessor.class)) {
            beans.when(() -> StaticContextAccessor.getBean(TransactionProcessor.class)).thenReturn(details);
            service.updateV2(context, 10L, request());
        }
        InOrder order = inOrder(writer, details, lotTransactionRepo, receiptExpiryService, serial);
        order.verify(writer).snapshot(old);
        order.verify(details).process(eq(context), eq("GR-INT"), eq(old), any());
        order.verify(lotTransactionRepo).flush();
        order.verify(receiptExpiryService).validateDraft(context, old, false, false);
        order.verify(writer).update(context, old);
        order.verify(serial).update(context, dto);
        assertThat(old.getTotalAmount()).isEqualByComparingTo("120");
        verify(repo, never()).save(any());
        verify(repo, never()).updateTotalAmount(anyLong(), anyLong());
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void headerOnlySaveRechecksCurrentStockLimitsBeforeWriting(boolean blocked) {
        bindType();
        InvHeader old = InvHeader.builder().id(10L).companyId(137L).code(dto.getCode()).transCode(dto.getTransCode())
                .transType("GR-INT").transaction("GR").status(ApplicationConstants.STATUS_NEW).version(4L).build();
        when(repo.findByCompanyIdAndId(137L, 10L)).thenReturn(Optional.of(old));
        StockLimitService limits = mock(StockLimitService.class);
        IllegalStateException failure = new IllegalStateException("Max changed");
        if (blocked) doThrow(failure).when(limits).validateDocument(context, old);
        try (MockedStatic<StaticContextAccessor> beans = mockStatic(StaticContextAccessor.class)) {
            beans.when(() -> StaticContextAccessor.getBean(StockLimitService.class)).thenReturn(limits);
            InvRequest request = InvRequest.builder().header(dto).build();
            if (blocked) assertThatThrownBy(() -> service.updateV2(context, 10L, request)).isSameAs(failure);
            else service.updateV2(context, 10L, request);
        }
        verify(limits).validateDocument(context, old);
        if (blocked) verify(writer, never()).update(any(), any());
        else verify(writer).update(context, old);
        verifyNoInteractions(details);
    }

    @Test
    void loiChiTietKhongInsertHeaderTam() {
        bindType();
        doReturn("GR-TEST").when(service).generateCode(context, dto);
        doReturn("DOC-TEST").when(service).generateDocumentNo(context, dto);
        IllegalStateException failure = new IllegalStateException("detail failed");
        when(details.process(any(), anyString(), any(), any())).thenThrow(failure);
        try (MockedStatic<StaticContextAccessor> beans = mockStatic(StaticContextAccessor.class)) {
            beans.when(() -> StaticContextAccessor.getBean(TransactionProcessor.class)).thenReturn(details);
            assertThatThrownBy(() -> service.createV2(context, request())).isSameAs(failure);
        }
        verifyNoInteractions(writer, serial);
        verify(repo, never()).save(any());
    }

    @Test
    void posChiChuanBiHeaderDeCalculationInsertTrangThaiCuoi() {
        dto.setStatus(ApplicationConstants.STATUS_APPROVED);
        when(details.process(any(), anyString(), any(), any())).thenAnswer(call -> {
            call.<InvHeader>getArgument(2).setTotalAmount(new BigDecimal("120"));
            return Map.of();
        });
        InvHeader header;
        try (MockedStatic<StaticContextAccessor> beans = mockStatic(StaticContextAccessor.class)) {
            beans.when(() -> StaticContextAccessor.getBean(TransactionProcessor.class)).thenReturn(details);
            header = service.prepareInvHeaderForPos(context, dto, request().getItem(), "GR-INT");
        }
        assertThat(header.getStatus()).isEqualTo(ApplicationConstants.STATUS_APPROVED);
        assertThat(header.getTotalAmount()).isEqualByComparingTo("120");
        assertThat(dto.isNew()).isTrue();
        assertThat(InvHeaderWriter.toDTO(header, true).isNew()).isTrue();
        verifyNoInteractions(writer);
        verify(repo, never()).save(any());
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void collectedRowErrorsRollbackTheRequestAndStopHeaderAndSerialWrites(boolean update) throws Exception {
        bindType();
        if (update) {
            InvHeader old = InvHeader.builder().id(10L).companyId(137L).code(dto.getCode())
                    .transCode(dto.getTransCode()).transType("GR-INT").transaction("GR")
                    .status(ApplicationConstants.STATUS_NEW).build();
            when(repo.findByCompanyIdAndId(137L, 10L)).thenReturn(Optional.of(old));
        } else {
            doReturn("GR-TEST").when(service).generateCode(context, dto);
            doReturn("DOC-TEST").when(service).generateDocumentNo(context, dto);
        }

        Map<Long, List<InfoMessageDTO>> errors = Map.of(7L,
                List.of(InfoMessageDTO.builder().field("item").message("Hàng hóa bị trùng tại kho đã chọn").build()));
        when(details.process(eq(context), eq("GR-INT"), any(), any())).thenReturn(errors);
        InvRequest request = request();
        request.getItem().setShowError(true);

        DataSource source = mock(DataSource.class);
        Connection connection = mock(Connection.class);
        when(source.getConnection()).thenReturn(connection);
        when(connection.getAutoCommit()).thenReturn(true);
        ProxyFactory factory = new ProxyFactory(service);
        factory.addAdvice(new TransactionInterceptor(new DataSourceTransactionManager(source),
                new AnnotationTransactionAttributeSource()));
        InvHeaderService transactional = (InvHeaderService) factory.getProxy();

        try (MockedStatic<StaticContextAccessor> beans = mockStatic(StaticContextAccessor.class)) {
            beans.when(() -> StaticContextAccessor.getBean(TransactionProcessor.class)).thenReturn(details);
            InvResponse response = update ? transactional.updateV2(context, 10L, request)
                    : transactional.createV2(context, request);
            assertThat(response.getItem().isError()).isTrue();
            assertThat(response.getItem().getInfoMessages()).containsAllEntriesOf(errors);
            assertThat(response.getHeader()).isNull();
        }

        verify(connection).rollback();
        verify(connection, never()).commit();
        verify(writer, never()).insert(any(), any());
        verify(writer, never()).update(any(), any());
        verifyNoInteractions(serial, receiptExpiryService);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void loiHanSuDungPhaiChanTruocLanGhiHeaderCuoi(boolean update) {
        bindType();
        if (update) {
            InvHeader old =
                    InvHeader.builder().id(10L).companyId(137L).code(dto.getCode()).transCode(dto.getTransCode())
                            .transType("GR-INT").transaction("GR").status(ApplicationConstants.STATUS_NEW).build();
            when(repo.findByCompanyIdAndId(137L, 10L)).thenReturn(Optional.of(old));
        } else {
            doReturn("GR-TEST").when(service).generateCode(context, dto);
            doReturn("DOC-TEST").when(service).generateDocumentNo(context, dto);
        }
        when(details.process(eq(context), eq("GR-INT"), any(), any())).thenReturn(Map.of());
        IllegalStateException failure = new IllegalStateException("expiry validation failed");
        doThrow(failure).when(receiptExpiryService).validateDraft(eq(context), any(), eq(false), eq(false));
        try (MockedStatic<StaticContextAccessor> beans = mockStatic(StaticContextAccessor.class)) {
            beans.when(() -> StaticContextAccessor.getBean(TransactionProcessor.class)).thenReturn(details);
            assertThatThrownBy(() -> {
                if (update) {
                    service.updateV2(context, 10L, request());
                } else {
                    service.createV2(context, request());
                }
            }).isSameAs(failure);
        }
        verify(writer, never()).insert(any(), any());
        verify(writer, never()).update(any(), any());
        verify(repo, never()).save(any());
        verifyNoInteractions(serial);
    }
}
