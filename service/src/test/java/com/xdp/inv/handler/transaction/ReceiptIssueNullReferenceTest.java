package com.xdp.inv.handler.transaction;

import com.xdp.inv.integration.MdItemExchangeService;

import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.md.sdk.dto.SiteDTO;
import com.xdp.md.sdk.dto.WarehouseDTO;
import com.xdp.inv.dto.response.RefTransactionResponse;
import com.xdp.inv.handler.transaction.gr.BaseGRTransactionBusiness;
import com.xdp.inv.handler.transaction.gi.BaseGITransactionBusiness;
import com.xdp.inv.model.InvHeader;
import com.xdp.inv.repository.custom.ManualLotReceiptCustomRepo;
import com.xdp.inv.service.*;
import com.xdp.inv.service.support.EntityReferenceResolver;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.dto.*;
import com.xdp.scm_inv.sdk.dto.request.TransactionRequest;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.test.util.ReflectionTestUtils;
import java.math.BigDecimal;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Snapshot map giong runtime; test ca tao moi/cap nhat, truyen ID/ma. */
class ReceiptIssueNullReferenceTest {
    @ParameterizedTest
    @CsvSource({"GR,false,false,false", "GR,false,true,false", "GR,true,false,false", "GR,true,true,false",
            "GI,false,false,false", "GI,false,true,false", "GI,true,false,false", "GI,true,true,false",
            "GI,false,true,true"})
    void nhapXuatTaoMoiKhongIdVaThamChieuChiIdKhongDuocNpe(String direction, boolean existing, boolean idOnly, boolean insufficient) {
        var refs = new RefTransactionResponse();
        refs.setInvTransactionDTOMap(new ConcurrentHashMap<>());
        refs.setItemDTOMap(Map.of("ITEM", ItemDTO.builder().id(11L).code("ITEM").unit("KG").stock(true)
                .pricingMethod("FIFO").expiryManaged(false).expiryPolicyVersion(1L).build()));
        refs.setSiteDTOMap(Map.of("SITE", SiteDTO.builder().id(21L).code("SITE").isLocation(false).build()));
        refs.setWarehouseDTOMap(Map.of("WH", WarehouseDTO.builder().id(31L).code("WH")
                .siteId(21L).siteCode("SITE").build()));
        var input = InvTransactionDTO.builder().checkId(-1L).quantity(new BigDecimal("5")).unit("KG")
                .unitCost(new BigDecimal("9000")).totalAmount(new BigDecimal("45000"))
                .debit("152").credit("3381").build();
        if (idOnly) { input.setItemId(11L); input.setSiteId(21L); input.setWarehouseId(31L); }
        else { input.setItemCode("ITEM"); input.setSiteCode("SITE"); input.setWarehouseCode("WH"); }
        if (existing) {
            input.setId(100L);
            refs.getInvTransactionDTOMap().put(100L, InvTransactionDTO.builder().id(100L).invHeaderId(99L)
                    .itemId(11L).itemCode("ITEM").siteId(21L).siteCode("SITE").warehouseId(31L).warehouseCode("WH")
                    .unit("KG").quantity(new BigDecimal("2")).unitCost(new BigDecimal("9000"))
                    .totalAmount(new BigDecimal("18000")).build());
        }
        var accounting = mock(InvAccountingService.class);
        when(accounting.processInvAccounting(any(), any(InvHeader.class), any(), any(), anyBoolean(), anyMap()))
                .thenReturn(true);
        var business = business(direction, accounting, insufficient);
        MdItemExchangeService mdItemExchangeService = mock(MdItemExchangeService.class);
        when(mdItemExchangeService.convertQuantity(anyLong(), anyString(), anyString(), any(), any(ItemDTO.class)))
                .thenAnswer(call -> call.getArgument(3));
        ReflectionTestUtils.setField(business, "mdItemExchangeService", mdItemExchangeService);
        var errors = new ConcurrentHashMap<Long, List<InfoMessageDTO>>();
        assertThatCode(() -> business.processBusiness(RequestContext.of(137L, "test"),
                InvHeader.builder().id(99L).transaction(direction).build(),
                TransactionRequest.<InvTransactionDTO>builder().transactions(List.of(input)).showError(true).build(),
                refs, errors)).doesNotThrowAnyException();
        if (insufficient) {
            assertThat(errors).containsOnlyKeys(-1L);
            assertThat(errors.get(-1L).getFirst().getField()).isEqualTo("remainQuantity");
        } else assertThat(errors).isEmpty();
        assertThat(refs.getInvTransactionDTOMap()).hasSize(1);
        var output = refs.getInvTransactionDTOMap().values().iterator().next();
        assertThat(output.getId()).isPositive();
        if (existing) assertThat(output.getId()).isEqualTo(100L);
        assertThat(output.getItemId()).isEqualTo(11L);
        assertThat(output.getSiteId()).isEqualTo(21L);
        assertThat(output.getWarehouseId()).isEqualTo(31L);
        assertThat(output.getLocationId()).isNull();
        assertThat(output.getQuantity()).isEqualByComparingTo("5");
        assertThat(output.getTotalAmount()).isEqualByComparingTo("45000");
        verify(accounting).processInvAccounting(any(), any(InvHeader.class), eq(output), eq(refs), eq(true), eq(errors));
    }

    private AbstractBusinessHandler<InvTransactionDTO> business(String direction, InvAccountingService accounting, boolean insufficient) {
        var packaging = mock(PackagingResolverService.class);
        EntityReferenceResolver resolver = new EntityReferenceResolver(null);
        LotAssignmentPolicyService lotPolicy = new LotAssignmentPolicyService(mock(ManualLotReceiptCustomRepo.class));
        var lots = mock(LotService.class);
        when(lots.processUpdateLot(any(), anyBoolean(), anyMap(), any(InvTransactionDTO.class),
                anyString(), any(), any(InvHeader.class), any())).thenReturn(insufficient ? BigDecimal.ONE : BigDecimal.ZERO);
        if ("GR".equals(direction)) return new BaseGRTransactionBusiness() {
            @Override protected PackagingResolverService packagingResolverService() { return packaging; }
            @Override protected EntityReferenceResolver entityReferenceResolver() { return resolver; }
            @Override protected InvAccountingService invAccountingService() { return accounting; }
            @Override protected LotAssignmentPolicyService lotAssignmentPolicyService() { return lotPolicy; }
            @Override protected String generateCode(RequestContext c, InvHeader h) { return "TEST"; }
            @Override protected void afterProcess(RequestContext c, boolean s, InvTransactionDTO i,
                    InvTransactionDTO o, RefTransactionResponse r, ItemDTO item, BigDecimal q,
                    String u, String code, Map<Long, List<InfoMessageDTO>> e) { }
        };
        return new BaseGITransactionBusiness() {
            @Override protected PackagingResolverService packagingResolverService() { return packaging; }
            @Override protected EntityReferenceResolver entityReferenceResolver() { return resolver; }
            @Override protected InvAccountingService invAccountingService() { return accounting; }
            @Override protected LotService lotService() { return lots; }
            @Override protected String generateCode(RequestContext c, InvHeader h) { return "TEST"; }
            @Override protected void afterProcess(RequestContext c, boolean s, InvTransactionDTO i,
                    InvTransactionDTO o, RefTransactionResponse r, boolean ignore, BigDecimal base,
                    String baseUnit, BigDecimal old, String oldUnit, String oldCode, Map<Long, List<InfoMessageDTO>> e) { }
        };
    }
}
