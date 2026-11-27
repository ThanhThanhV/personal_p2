package com.xdp.inv.handler.sync_calculation.gr;

import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.inv.service.GrPoRefService;

import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.inv.handler.sync_calculation.CalculationResult;
import com.xdp.inv.model.InvTransaction;
import com.xdp.inv.model.LotCatalog;
import com.xdp.inv.repository.InvTransactionRepo;
import com.xdp.inv.repository.custom.ManualLotReceiptCustomRepo;
import com.xdp.inv.repository.custom.ManualLotReceiptCustomRepo.ReceiptCatalog;
import com.xdp.inv.serial.orchestration.SerialFacade;
import com.xdp.inv.service.ConfigService;
import com.xdp.inv.service.ItemSiteService;
import com.xdp.inv.service.ItemWarehouseService;
import com.xdp.inv.service.ManualLotReceiptResolver;
import com.xdp.inv.service.ReceiptExpiryPolicy;
import com.xdp.inv.service.RedisLockService;
import com.xdp.inv.wms.request.service.inbound.WmsInboundRequestExecutionService;
import com.xdp.inv.wms.service.WmsConfigService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.dto.TenantWmsConfig;
import com.xdp.scm_inv.sdk.dto.request.HeaderRequest;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ExpiryCalculationMethod;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anySet;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class GRLegacyExpirySnapshotTest {

    private static final Instant TIME = Instant.parse("2026-10-27T03:00:00Z");

    @ParameterizedTest
    @MethodSource("legacyReceipts")
    void legacyCompatibilityAppliesOnlyToStoredPendingReceipts(
            Boolean managed, String mode, String dataShape, String lifecycle
    ) {
        RequestContext context = mock(RequestContext.class);
        when(context.getCompanyId()).thenReturn(137L);
        when(context.getRequester()).thenReturn("tester");
        when(context.getRequestTime()).thenReturn(TIME);
        Map<String, Object> data = switch (dataShape) {
            case "NULL" -> null;
            case "EMPTY" -> new HashMap<>();
            case "SERIAL" -> new HashMap<>(Map.of("serialPolicy", Map.of("required", false)));
            default -> throw new IllegalArgumentException(dataShape);
        };
        InvTransactionDTO line = InvTransactionDTO.builder().id(11L).itemId(10L).itemCode("STEEL-A")
                .siteId(20L).warehouseId(30L).unit("EA").quantity(new BigDecimal("2"))
                .unitCost(BigDecimal.TEN).totalAmount(new BigDecimal("20"))
                .useManualLot(!"AUTO".equals(mode)).selectedLotCatalogId("MANUAL".equals(mode) ? 50L : null)
                .data(data).build();
        ItemDTO item = ItemDTO.builder().id(10L).code("STEEL-A").status(1).stock(true).unit("EA")
                .pricingMethod("MOVING_AVERAGE").expiryManaged(managed).shelfLife(90)
                .expiryCalculationMethod(Boolean.TRUE.equals(managed) ? ExpiryCalculationMethod.MANUFACTURE_DATE : null)
                .expiryDays(Boolean.TRUE.equals(managed) ? 30 : null).expiryPolicyVersion(2L).build();
        InvHeaderDTO header = InvHeaderDTO.builder().id(100L).companyId(137L).code("GR-OLD")
                .transaction("GR").transType("PO_AUTO".equals(mode) ? "GR-PO" : "GR")
                .transCode("GR").transDate(TIME).documentDate(TIME).status(ApplicationConstants.STATUS_APPROVED)
                .syncAuto("PO_AUTO".equals(mode))
                .application(ApplicationConstants.Application.scm_po_service.getValue()).build();
        RecordingHandler handler = new RecordingHandler(line);
        handler.configure(item);
        ManualLotReceiptCustomRepo catalogs = mock(ManualLotReceiptCustomRepo.class);
        when(catalogs.findReceiptCatalogs(any(), anySet())).thenReturn(List.of(new ReceiptCatalog(
                LotCatalog.builder().id(50L).companyId(137L).code("LOT-MANUAL").status(1)
                        .validFrom(TIME.minusSeconds(86400)).validTo(TIME.plusSeconds(86400)).build(), null, null)));
        ReflectionTestUtils.setField(handler, "manualLotReceiptResolver",
                new ManualLotReceiptResolver(catalogs, mock(RedisLockService.class)));
        SerialFacade serials = mock(SerialFacade.class);
        ReflectionTestUtils.setField(handler, "serialFacade", serials);
        WmsInboundRequestExecutionService inbound = mock(WmsInboundRequestExecutionService.class);
        ReflectionTestUtils.setField(handler, "inboundRequestExecutionService", inbound);
        WmsConfigService wms = mock(WmsConfigService.class);
        when(wms.getWmsConfig(context)).thenReturn(new TenantWmsConfig());
        ReflectionTestUtils.setField(handler, "wmsConfigService", wms);

        if (!"PENDING".equals(lifecycle)) {
            header.setNew("NEW_HEADER".equals(lifecycle));
            assertThatThrownBy(() -> {
                if ("SYNC".equals(lifecycle)) {
                    handler.calculateSync(context, HeaderRequest.builder().header(header)
                            .invTransactions(List.of(line)).build(), true);
                } else {
                    Integer previous = "DRAFT".equals(lifecycle)
                            ? ApplicationConstants.STATUS_NEW : ApplicationConstants.STATUS_PENDING;
                    handler.calculate(context, previous, header, true);
                }
            }).isInstanceOfSatisfying(BusinessException.class,
                    failure -> assertThat(failure.getCode()).isEqualTo("7607"));
            assertThat(handler.posted).isNull();
            verifyNoInteractions(inbound, serials);
            assertThat(ReceiptExpiryPolicy.snapshot(line)).isNull();
            return;
        }

        Map<String, Object> validation = handler.calculate(context, ApplicationConstants.STATUS_PENDING, header, true);

        assertThat(validation).containsEntry("status", "success");
        assertThat(handler.posted).isNotNull();
        assertThat(handler.posted.getLots()).singleElement().satisfies(lot -> {
            assertThat(lot.getAvailable()).isEqualByComparingTo("2");
            assertThat(lot.getUnitCost()).isEqualByComparingTo("10");
            assertThat(lot.getExpiredDate()).isNull();
            assertThat(lot.getManufacturedAt()).isNull();
        });
        assertThat(handler.posted.getItemSites()).singleElement().satisfies(site -> {
            assertThat(site.getAvailable()).isEqualByComparingTo("2");
            assertThat(site.getAverageCost()).isEqualByComparingTo("10");
        });
        assertThat(line.getData()).isSameAs(data);
        assertThat(item.getExpiryManaged()).isEqualTo(managed);
        verify(inbound).validateAndUpdateProgress(context, header, List.of(line));
        verify(serials).approve(context, header);
    }

    private static Stream<Arguments> legacyReceipts() {
        return Stream.<Boolean>of(null, false, true).flatMap(managed -> Stream.of("AUTO", "MANUAL", "PO_AUTO")
                .flatMap(mode -> Stream.of("NULL", "EMPTY", "SERIAL")
                        .flatMap(shape -> Stream.of("PENDING", "DRAFT", "NEW_HEADER", "SYNC")
                                .map(lifecycle -> Arguments.of(managed, mode, shape, lifecycle)))));
    }

    private static final class RecordingHandler extends GRCalculationHandler {

        private final InvTransactionDTO line;
        private CalculationResult posted;

        private RecordingHandler(InvTransactionDTO line) {
            super(mock(GrPoRefService.class));
            this.line = line;
        }

        private void configure(ItemDTO item) {
            mdCatalog = mock(MdInventoryCatalog.class);
            when(mdCatalog.itemsWithExchangesByIds(any(), anySet())).thenReturn(Map.of(10L, item));
            configService = mock(ConfigService.class);
            itemWarehouseService = mock(ItemWarehouseService.class);
            when(itemWarehouseService.getItemWarehouseDTOByIdsMap(any(), anySet(), anySet(), anySet(), anySet()))
                    .thenReturn(new HashMap<>());
            itemSiteService = mock(ItemSiteService.class);
            when(itemSiteService.getItemSiteDTOByIdsMap(any(), anySet(), anySet())).thenReturn(new HashMap<>());
            invTransactionRepo = mock(InvTransactionRepo.class);
            when(invTransactionRepo.findByCompanyIdAndInvHeaderIdIn(any(), anySet())).thenReturn(List.of(
                    InvTransaction.builder().id(11L).baseQuantity(new BigDecimal("2")).unitBase("EA").build()));
        }

        @Override
        protected List<InvTransactionDTO> loadPostingTransactions(RequestContext context, InvHeaderDTO header) {
            return List.of(line);
        }

        @Override
        protected String generateCode(RequestContext context, Map<String, Object> request) {
            return "LOT-GENERATED";
        }

        @Override
        protected void saveBatchAll(RequestContext context, InvHeaderDTO header, CalculationResult result,
                                    boolean isSourceOther, boolean syncGL) {
            posted = result;
        }
    }
}
