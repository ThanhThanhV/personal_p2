package com.xdp.inv.handler.import_data;

import com.xdp.inv.dto.response.RefTransactionResponse;
import com.xdp.inv.handler.import_data.dto.ImportErrors;
import com.xdp.inv.handler.import_data.gi.GiImportHandler;
import com.xdp.inv.handler.import_data.gr.GrImportHandler;
import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.inv.service.AccountUsageValidator;
import com.xdp.inv.service.ConfigService;
import com.xdp.inv.service.InvAccountingService;
import com.xdp.inv.service.ItemWarehouseService;
import com.xdp.inv.service.LotAssignmentPolicyService;
import com.xdp.inv.service.LotService;
import com.xdp.inv.service.external.ExecuteErpMdService;
import com.xdp.inv.service.support.SupportService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.tenant.TenantManager;
import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.md.sdk.dto.CategoryDetailsDTO;
import com.xdp.md.sdk.dto.CategoryInfoDTO;
import com.xdp.md.sdk.dto.UnitInfo;
import com.xdp.md.sdk.shared.CategorySharedService;
import com.xdp.md.sdk.shared.ItemSharedService;
import com.xdp.md.sdk.shared.UnitSharedService;
import com.xdp.scm_inv.sdk.dto.InvAccountingDTO;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.dto.erp.AccountRefDTO;
import com.xdp.scm_inv.sdk.dto.erp.TransCoaDTO;
import com.xdp.scm_inv.sdk.utils.IdCollector;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

class ImportMdAccountingTest {

    private static final Instant TRANS_DATE = Instant.parse("2026-11-20T04:24:22Z");
    private static final RequestContext CONTEXT = RequestContext.builder().companyId(137L).requester("tester")
            .requestTime(TRANS_DATE).build();

    @ParameterizedTest
    @ValueSource(strings = {"GR", "GI"})
    void importLoadsAllAccountsFromMdAndBuildsOneBalancedPairPerRow(String type) {
        Fixture fixture = new Fixture(true);
        RefTransactionResponse refs = fixture.load();
        ItemDTO item = refs.getItemDTOMap().get("PP0003");
        assertThat(item.getAccountId()).isEqualTo("156");
        assertThat(item.getRevenueAccount()).isEqualTo("511");
        assertThat(item.getCogsAccount()).isEqualTo("632");
        InvTransactionDTO row = fixture.row(type);
        ImportErrors errors = new ImportErrors();

        fixture.process(type, row, refs, errors);

        assertThat(errors.hasError()).isFalse();
        assertThat(row.getDebit()).isEqualTo("GR".equals(type) ? "156" : "632");
        assertThat(row.getCredit()).isEqualTo("GR".equals(type) ? "33890000000" : "156");
        assertThat(refs.getInvAccountingDTOs()).hasSize(2);
        assertThat(refs.getInvAccountingDTOs()).allSatisfy(account -> {
            assertThat(account.getAmount()).isEqualByComparingTo("15000000");
            assertThat(account.getInvTransactionId()).isEqualTo(-341420L);
            assertThat(account.getCoaId()).isEqualTo(10L);
            assertThat(account.getSobId()).isEqualTo(11L);
        });
        assertThat(refs.getInvAccountingDTOs().stream().filter(account -> "DEBIT".equals(account.getType()))
                .map(InvAccountingDTO::getAccounting)).containsExactly(row.getDebit());
        assertThat(refs.getInvAccountingDTOs().stream().filter(account -> "CREDIT".equals(account.getType()))
                .map(InvAccountingDTO::getAccounting)).containsExactly(row.getCredit());
        fixture.verifyBatchLookups();
    }

    @ParameterizedTest
    @ValueSource(strings = {"GR", "GI"})
    void missingGroupAccountReportsTheOriginalImportRowWithoutAppendingHalfAPair(String type) {
        Fixture fixture = new Fixture(false);
        RefTransactionResponse refs = fixture.load();
        InvTransactionDTO row = fixture.row(type);
        ImportErrors errors = new ImportErrors();

        fixture.process(type, row, refs, errors);

        assertThat(errors.getTransactions()).containsOnlyKeys(-341420L);
        assertThat(errors.getTransactions().get(-341420L)).singleElement()
                .satisfies(error -> assertThat(error.getField()).isEqualTo("itemId"));
        assertThat(refs.getInvAccountingDTOs()).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"GR", "GI"})
    void resolvingTheGroupAccountDoesNotBypassPostableAccountValidation(String type) {
        Fixture fixture = new Fixture(true);
        RefTransactionResponse refs = fixture.load();
        refs.setPostableAccountCodes(Set.of("33890000000", "632"));
        ImportErrors errors = new ImportErrors();

        fixture.process(type, fixture.row(type), refs, errors);

        assertThat(errors.getTransactions()).containsOnlyKeys(-341420L);
        assertThat(errors.getTransactions().get(-341420L)).singleElement()
                .satisfies(error -> assertThat(error.getField()).isEqualTo("accounting"));
        assertThat(refs.getInvAccountingDTOs()).isEmpty();
    }

    private static final class Fixture {
        private final CategorySharedService categories = mock(CategorySharedService.class);
        private final ItemSharedService items = mock(ItemSharedService.class);
        private final MdInventoryCatalog catalog = new MdInventoryCatalog(categories, items, null, null, null);
        private final ExecuteErpMdService erp = mock(ExecuteErpMdService.class);
        private final AccountUsageValidator validator = new AccountUsageValidator(erp);
        private final InvAccountingService accounting = new InvAccountingService(null, catalog, null, validator);
        private final ExposedGrImport gr = new ExposedGrImport();
        private final ExposedGiImport gi = new ExposedGiImport();

        private Fixture(boolean configured) {
            when(items.findMapByCodes(137L, "tester", Set.of("PP0003"))).thenReturn(Map.of("PP0003",
                    ItemDTO.builder().id(701867167875584L).code("PP0003").name("Pepro Socola Trắng")
                            .unit("HOP").stock(true).status(1).goodsGroupId(698705412324611L)
                            .expiryManaged(false).expiryPolicyVersion(1L)
                            .build()));
            when(categories.findMapByIds(137L, "tester", Set.of(698705412324611L)))
                    .thenReturn(Map.of(698705412324611L, CategoryDetailsDTO.builder().id(698705412324611L)
                            .info(configured ? CategoryInfoDTO.builder().accountId("156").revenueAccount("511")
                                    .cogsAccount("632").build() : null).build()));
            when(erp.getActiveLeafAccounts(CONTEXT)).thenReturn(List.of(
                    AccountRefDTO.builder().accountCode("156").build(),
                    AccountRefDTO.builder().accountCode("33890000000").build(),
                    AccountRefDTO.builder().accountCode("632").build()));
            when(erp.getTransByCode(CONTEXT, "INV-06")).thenReturn(TransCoaDTO.builder()
                    .coaId(10L).setOfBooksId(11L).items(List.of(
                            AccountRefDTO.builder().accountRefType(1).accountCode("632").build(),
                            AccountRefDTO.builder().accountRefType(2).accountCode("33890000000").build())).build());
            UnitSharedService units = mock(UnitSharedService.class);
            when(units.getUnitBaseInfo(137L)).thenReturn(mock(UnitInfo.class));
            ReflectionTestUtils.setField(gr, "mdCatalog", catalog);
            ReflectionTestUtils.setField(gr, "tenantManager", mock(TenantManager.class));
            ReflectionTestUtils.setField(gr, "unitSharedService", units);
            ReflectionTestUtils.setField(gr, "supportService", mock(SupportService.class));
            ReflectionTestUtils.setField(gr, "configService", mock(ConfigService.class));
            ReflectionTestUtils.setField(gr, "lotAssignmentPolicyService", mock(LotAssignmentPolicyService.class));
            ReflectionTestUtils.setField(gr, "accountUsageValidator", validator);
            for (AbstractImportHandler handler : List.of(gr, gi)) {
                ReflectionTestUtils.setField(handler, "executeErpMdService", erp);
                ReflectionTestUtils.setField(handler, "invAccountingService", accounting);
            }
            LotService lots = mock(LotService.class);
            when(lots.processUpdateLot(any(), anyBoolean(), anyMap(), any(InvTransactionDTO.class),
                    any(), any(), any(InvHeaderDTO.class), any())).thenReturn(BigDecimal.ZERO);
            ReflectionTestUtils.setField(gi, "lotService", lots);
            ReflectionTestUtils.setField(gi, "itemWarehouseService", mock(ItemWarehouseService.class));
        }

        private RefTransactionResponse load() {
            IdCollector collector = new IdCollector();
            collector.addItemCode("PP0003");
            return gr.loadReferences(CONTEXT, collector);
        }

        private InvTransactionDTO row(String type) {
            return InvTransactionDTO.builder().id(-341420L).checkId(-341420L).itemId(701867167875584L)
                    .itemCode("PP0003").unit("HOP").unitBase("HOP").pricingMethod("FIFO")
                    .quantity(new BigDecimal("1000")).baseQuantity(new BigDecimal("1000"))
                    .totalAmount(new BigDecimal("15000000"))
                    .debit("GR".equals(type) ? "PAYLOAD_ACCOUNT" : "632")
                    .credit("GR".equals(type) ? "33890000000" : "PAYLOAD_ACCOUNT").build();
        }

        private void process(String type, InvTransactionDTO row, RefTransactionResponse refs, ImportErrors errors) {
            InvHeaderDTO header = InvHeaderDTO.builder().id(3L).transaction(type).transCode("INV-06")
                    .transDate(TRANS_DATE).build();
            if ("GR".equals(type)) {
                gr.process(CONTEXT, header, row, refs, errors);
            } else {
                gi.process(CONTEXT, header, row, refs, errors);
            }
        }

        private void verifyBatchLookups() {
            verify(items).findMapByCodes(137L, "tester", Set.of("PP0003"));
            verify(items).findExchangeMapByItemIds(137L, "tester", Set.of(701867167875584L));
            verify(categories).findMapByIds(137L, "tester", Set.of(698705412324611L));
            verifyNoMoreInteractions(items, categories);
        }
    }

    private static final class ExposedGrImport extends GrImportHandler {
        private void process(RequestContext context, InvHeaderDTO header, InvTransactionDTO row,
                             RefTransactionResponse refs, ImportErrors errors) {
            processBusinessTransaction(context, header, row, refs, errors);
        }
    }

    private static final class ExposedGiImport extends GiImportHandler {
        private void process(RequestContext context, InvHeaderDTO header, InvTransactionDTO row,
                             RefTransactionResponse refs, ImportErrors errors) {
            processBusinessTransaction(context, header, row, refs, errors);
        }
    }
}
