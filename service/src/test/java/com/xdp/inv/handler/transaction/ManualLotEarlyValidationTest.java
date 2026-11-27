package com.xdp.inv.handler.transaction;

import org.mockito.MockedStatic;
import com.xdp.lib.utils.StaticContextAccessor;
import com.xdp.inv.dto.response.StockLimitResult.Mode;
import com.xdp.inv.dto.response.StockLimitResult;
import com.xdp.inv.service.StockLimitService;
import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.md.sdk.dto.SiteDTO;
import com.xdp.md.sdk.dto.WarehouseDTO;
import com.xdp.inv.dto.response.RefTransactionResponse;
import com.xdp.inv.handler.transaction.gr.BaseGRTransactionBusiness;
import com.xdp.inv.model.InvHeader;
import com.xdp.inv.model.LotCatalog;
import com.xdp.inv.repository.custom.ManualLotReceiptCustomRepo;
import com.xdp.inv.repository.custom.ManualLotReceiptCustomRepo.ReceiptCatalog;
import com.xdp.inv.service.InvAccountingService;
import com.xdp.inv.integration.MdItemExchangeService;
import com.xdp.inv.service.LotAssignmentPolicyService;
import com.xdp.inv.service.PackagingResolverService;
import com.xdp.inv.service.support.EntityReferenceResolver;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.utils.MessageContext;
import com.xdp.scm_inv.sdk.dto.InfoMessageDTO;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.dto.request.TransactionRequest;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.TransactionType;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ValidationCode;
import com.xdp.scm_inv.sdk.utils.IdCollector;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.context.i18n.LocaleContextHolder;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import static org.mockito.Mockito.mockStatic;


class ManualLotEarlyValidationTest {
    private MockedStatic<StaticContextAccessor> stockBeans;

    @BeforeEach
    void configureStockLimitBoundary() {
        StockLimitService stock = mock(StockLimitService.class);
        when(stock.check(any(), any(), any())).thenReturn(new StockLimitResult(Mode.WARN, List.of()));
        stockBeans = mockStatic(StaticContextAccessor.class);
        stockBeans.when(() -> StaticContextAccessor.getBean(StockLimitService.class)).thenReturn(stock);
    }

    @AfterEach
    void closeStockLimitBoundary() {
        stockBeans.close();
    }


    @BeforeEach
    void useVietnameseMessages() {
        LocaleContextHolder.setLocale(Locale.forLanguageTag("vi"));
    }

    @AfterEach
    void resetLocale() {
        LocaleContextHolder.resetLocaleContext();
    }

    @ParameterizedTest
    @CsvSource({"false,false", "false,true", "true,false", "true,true"})
    void saveRejectsDifferentItemsSharingUnusedManualCatalogBeforePersistence(boolean idOnly, boolean rowErrors) {
        RequestContext context = RequestContext.of(137L, "tester");
        Instant time = Instant.parse("2026-10-27T03:00:00Z");
        ManualLotReceiptCustomRepo catalogRepo = mock(ManualLotReceiptCustomRepo.class);
        LotCatalog catalog = LotCatalog.builder().id(50L).companyId(137L).code("LOT-SHARED").status(1)
                .validFrom(time.minusSeconds(86400)).validTo(time.plusSeconds(86400)).build();
        when(catalogRepo.findReceiptCatalogs(context, Set.of(50L)))
                .thenReturn(List.of(new ReceiptCatalog(catalog, null, null)));
        LotAssignmentPolicyService lotPolicy = new LotAssignmentPolicyService(catalogRepo);
        InvAccountingService accounting = mock(InvAccountingService.class);
        when(accounting.processInvAccounting(any(), any(InvHeader.class), any(), any(), anyBoolean(), anyMap()))
                .thenReturn(true);
        PackagingResolverService packaging = mock(PackagingResolverService.class);
        EntityReferenceResolver resolver = new EntityReferenceResolver(null);
        BaseGRTransactionBusiness business = new BaseGRTransactionBusiness() {
            @Override
            protected LotAssignmentPolicyService lotAssignmentPolicyService() {
                return lotPolicy;
            }

            @Override
            protected InvAccountingService invAccountingService() {
                return accounting;
            }

            @Override
            protected PackagingResolverService packagingResolverService() {
                return packaging;
            }

            @Override
            protected EntityReferenceResolver entityReferenceResolver() {
                return resolver;
            }

            @Override
            protected String generateCode(RequestContext requestContext, InvHeader header) {
                return "GR-DEMO";
            }

            @Override
            protected void afterProcess(RequestContext requestContext, boolean showError,
                                        InvTransactionDTO input, InvTransactionDTO output,
                                        RefTransactionResponse references, ItemDTO item, BigDecimal oldQuantity,
                                        String oldUnit, String oldItemCode, Map<Long, List<InfoMessageDTO>> errors) {
                // Không mở rộng nghiệp vụ; kiểm vòng xử lý GR thật và ranh giới trước persistAll.
            }
        };
        RefTransactionResponse references = new RefTransactionResponse();
        references.setItemDTOMap(Map.of("ITEM-A", item(10L, "ITEM-A"), "ITEM-B", item(20L, "ITEM-B")));
        references.setSiteDTOMap(Map.of("SITE", SiteDTO.builder().id(30L).code("SITE").isLocation(false).build()));
        references.setWarehouseDTOMap(Map.of("WH", WarehouseDTO.builder().id(40L).code("WH")
                .siteId(30L).siteCode("SITE").build()));
        RecordingHandler handler = new RecordingHandler(business, references);
        MdItemExchangeService mdItemExchangeService = mock(MdItemExchangeService.class);
        when(mdItemExchangeService.convertQuantity(anyLong(), anyString(), anyString(), any(), any(ItemDTO.class)))
                .thenAnswer(call -> call.getArgument(3));
        handler.configureMdItemExchangeService(mdItemExchangeService);
        InvHeader header = InvHeader.builder().id(100L).transaction(TransactionType.GR.getValue())
                .transType(TransactionType.GR.getValue()).transDate(time).build();
        TransactionRequest<InvTransactionDTO> request = TransactionRequest.<InvTransactionDTO>builder()
                .transactions(List.of(line(1L, 10L, "ITEM-A", idOnly), line(2L, 20L, "ITEM-B", idOnly)))
                .showError(rowErrors).postableAccountCodes(Set.of()).build();

        if (rowErrors) {
            Map<Long, List<InfoMessageDTO>> errors = handler.processSave(context, header, request);
            assertThat(errors).containsOnlyKeys(2L);
            assertThat(errors.get(2L)).singleElement()
                    .satisfies(message -> {
                        assertThat(message.getField()).isEqualTo("selectedLotCatalogId");
                        assertThat(message.getMessage())
                                .contains("ITEM-B", "LOT-SHARED", "ITEM-A", "Vui lòng chọn lô riêng")
                                .doesNotContain("{0}", "{1}");
                    });
        } else {
            assertThatThrownBy(() -> handler.processSave(context, header, request))
                    .isInstanceOfSatisfying(BusinessException.class, failure -> {
                        assertThat(failure.getCode())
                                .isEqualTo(ValidationCode.lot_policy_catalog_not_eligible.getCode());
                        assertThat(MessageContext.getMessage(failure.getMessage(), failure.getArgs()))
                                .contains("ITEM-B", "LOT-SHARED", "ITEM-A", "Vui lòng chọn lô riêng")
                                .doesNotContain("{0}", "{1}");
                    });
        }

        assertThat(handler.persisted).isZero();
        verify(catalogRepo).findReceiptCatalogs(context, Set.of(50L));
        verifyNoMoreInteractions(catalogRepo);
        verify(accounting).processInvAccounting(eq(context), eq(header), any(), eq(references),
                eq(rowErrors), anyMap());
        verifyNoMoreInteractions(accounting);
    }

    private static ItemDTO item(Long id, String code) {
        return ItemDTO.builder().id(id).code(code).status(1).stock(true).unit("EA")
                .pricingMethod("MOVING_AVERAGE").useManualLot(true).expiryManaged(false)
                .expiryPolicyVersion(1L).serialRequired(true).serialSupplierRequired(true).build();
    }

    private static InvTransactionDTO line(Long checkId, Long itemId, String itemCode, boolean idOnly) {
        return InvTransactionDTO.builder().checkId(checkId).itemId(idOnly ? itemId : null)
                .itemCode(idOnly ? null : itemCode).siteId(idOnly ? 30L : null).siteCode(idOnly ? null : "SITE")
                .warehouseId(idOnly ? 40L : null).warehouseCode(idOnly ? null : "WH")
                .selectedLotCatalogId(50L).unit("EA").quantity(BigDecimal.ONE)
                .unitCost(BigDecimal.TEN).totalAmount(BigDecimal.TEN).build();
    }

    private static final class RecordingHandler extends BaseTransactionHandler<InvTransactionDTO> {

        private final BaseGRTransactionBusiness business;
        private final RefTransactionResponse references;
        private int persisted;

        private RecordingHandler(BaseGRTransactionBusiness business, RefTransactionResponse references) {
            this.business = business;
            this.references = references;
        }

        @Override
        public List<String> getTypes() {
            return List.of(TransactionType.GR.getValue());
        }

        @Override
        protected BusinessHandler<InvTransactionDTO> getBusinessHandler() {
            return business;
        }

        @Override
        protected RefTransactionResponse loadReferences(RequestContext context, InvHeader header,
                                                       IdCollector collector, Set<Long> deleteIds) {
            return references;
        }

        @Override
        protected void completeStorageReferences(RequestContext context, IdCollector collector,
                                                 RefTransactionResponse response) {
            // Item/site/kho được nạp sẵn; không dùng DB/API ngoài để thay validation lô.
        }

        @Override
        protected void persistAll(RequestContext context, InvHeader header, RefTransactionResponse response,
                                  Set<Long> deleteIds) {
            persisted++;
        }
    }
}
