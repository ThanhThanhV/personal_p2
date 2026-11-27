package com.xdp.inv.service;

import com.xdp.inv.dto.request.InvRequest;
import com.xdp.inv.model.InvHeader;
import com.xdp.inv.repository.InvHeaderRepo;
import com.xdp.inv.repository.LotTransactionRepo;
import com.xdp.inv.serial.orchestration.SerialFacade;
import com.xdp.inv.service.header.InvHeaderWriter;
import com.xdp.inv.service.support.SupportService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.utils.StaticContextAccessor;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.AfterEach;
import com.xdp.lib.utils.SnowflakeId;
import com.xdp.md.sdk.dto.TransactionTypeDTO;
import com.xdp.md.sdk.shared.TransactionTypeSharedService;
import com.xdp.md.sdk.shared.UnitSharedService;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.MockedStatic;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class InvHeaderServiceTransactionTimeTest {
    private MockedStatic<StaticContextAccessor> stockBeans;

    @BeforeEach
    void configureStockLimitBoundary() {
        StockLimitService limits = mock(StockLimitService.class);
        stockBeans = mockStatic(StaticContextAccessor.class);
        stockBeans.when(() -> StaticContextAccessor.getBean(StockLimitService.class)).thenReturn(limits);
    }

    @AfterEach
    void closeStockLimitBoundary() {
        stockBeans.close();
    }


    private static final Instant MIDNIGHT = Instant.parse("2026-09-30T00:00:00+07:00");
    private static final Instant NOW = Instant.parse("2026-11-10T17:41:48+07:00");
    private static final Instant FILLED = Instant.parse("2026-09-30T17:41:48+07:00");

    @Mock
    private InvHeaderRepo repo;
    @Mock
    private InvHeaderWriter headerWriter;
    @Mock
    private LotTransactionRepo lotTransactionRepo;
    @Mock
    private TransactionTypeMappingService transactionTypeMappingService;
    @Mock
    private UnitSharedService unitSharedService;
    @Mock
    private TransactionTypeSharedService transactionTypeSharedService;
    @Mock
    private SupportService supportService;
    @Mock
    private ReceiptExpiryService receiptExpiryService;
    @Mock
    private SerialFacade serialFacade;
    @Mock
    private GiDoReferenceService giDoReferences;
    @InjectMocks
    private InvHeaderService service;

    @ParameterizedTest
    @CsvSource({
            "create,GR-DR,false", "createV2,GR-DR,false", "update,GR-DR,false", "updateV2,GR-DR,false",
            "create,GR-PROD,false", "createV2,GR-PROD,false", "update,GR-PROD,false", "updateV2,GR-PROD,false",
            "create,GI-OTHER,true", "createV2,GI-OTHER,true", "update,GI-OTHER,true", "updateV2,GI-OTHER,true",
            "create,ADJ-IN,true", "createV2,ADJ-IN,true", "update,ADJ-IN,true", "updateV2,ADJ-IN,true",
            "create,ADJ-OUT,true", "createV2,ADJ-OUT,true", "update,ADJ-OUT,true", "updateV2,ADJ-OUT,true",
            "create,INV_TRN,true", "createV2,INV_TRN,true", "update,INV_TRN,true", "updateV2,INV_TRN,true"
    })
    void savesTheSameNormalizedTimeUsingResolvedType(String operation, String transactionType, boolean fillsTime) {
        RequestContext context = RequestContext.of(137L, "test");
        InvHeaderDTO dto = InvHeaderDTO.builder().id(100L).code("TIME-1").transCode("TIME-01")
                .transType("GR-DR").requestSourceType("DIRECT").period("202609")
                .transDate(MIDNIGHT).documentDate(MIDNIGHT).documentNo("DOC-1").currency("VND").build();
        boolean update = operation.startsWith("update");
        if (update) {
            InvHeader existing = InvHeader.builder().id(100L).companyId(137L).code("TIME-1")
                    .transCode("TIME-01").transType(transactionType).transaction(transactionType)
                    .transDate(MIDNIGHT).status(ApplicationConstants.STATUS_NEW).build();
            when(repo.findByCompanyIdAndId(137L, 100L)).thenReturn(Optional.of(existing));
            when(headerWriter.update(eq(context), any(InvHeader.class))).thenAnswer(call -> call.getArgument(1));
        } else {
            when(headerWriter.insert(eq(context), any(InvHeader.class))).thenAnswer(call -> call.getArgument(1));
        }
        if ("update".equals(operation)) {
            dto.setTransType(transactionType);
        } else {
            TransactionTypeDTO resolved = new TransactionTypeDTO();
            resolved.setType(transactionType);
            when(transactionTypeSharedService.getByCode(137L, "test", "TIME-01")).thenReturn(resolved);
        }

        try (MockedStatic<Instant> clock = mockStatic(Instant.class, CALLS_REAL_METHODS);
             MockedStatic<SnowflakeId> ids = mockStatic(SnowflakeId.class)) {
            clock.when(Instant::now).thenReturn(NOW);
            if (!update) {
                // Đồng hồ cố định của test không được làm bộ sinh ID dùng chung lùi thời gian.
                SnowflakeId generator = mock(SnowflakeId.class);
                ids.when(SnowflakeId::getInstance).thenReturn(generator);
                when(generator.nextId()).thenReturn(100L);
            }
            switch (operation) {
                case "create" -> service.create(context, dto);
                case "createV2" -> service.createV2(context, InvRequest.builder().header(dto).build());
                case "update" -> service.update(context, 100L, dto);
                case "updateV2" -> service.updateV2(context, 100L, InvRequest.builder().header(dto).build());
                default -> throw new IllegalArgumentException(operation);
            }
        }

        Instant expected = fillsTime ? FILLED : MIDNIGHT;
        ArgumentCaptor<InvHeader> saved = ArgumentCaptor.forClass(InvHeader.class);
        if (update) {
            verify(headerWriter).update(eq(context), saved.capture());
        } else {
            verify(headerWriter).insert(eq(context), saved.capture());
        }
        assertThat(dto.getNullableTransDate()).isEqualTo(expected);
        assertThat(saved.getValue().getTransDate()).isEqualTo(expected);
    }
}
