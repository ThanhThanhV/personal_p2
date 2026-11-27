package com.xdp.inv.handler.transaction.adjust;

import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.md.sdk.dto.SiteDTO;
import com.xdp.md.sdk.dto.WarehouseDTO;
import com.xdp.inv.dto.response.RefTransactionResponse;
import com.xdp.inv.model.InvHeader;
import com.xdp.inv.service.InvAccountingService;
import com.xdp.inv.service.LotService;
import com.xdp.inv.service.PackagingResolverService;
import com.xdp.inv.service.support.EntityReferenceResolver;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.dto.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.math.BigDecimal;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Dung map runtime de bat loi tao moi khong truyen ID, khong mock logic movement. */
class AdjustTransactionCreateNullIdTest {
    @ParameterizedTest
    @CsvSource({"ADJ-IN,true", "ADJ-OUT,true", "ADJ-IN,false", "ADJ-OUT,false"})
    void taoMoiKiemKeKhongIdVaKhongViTriVanTaoMovementVaButToan(String direction, boolean audit) {
        var packaging = mock(PackagingResolverService.class);
        var resolver = mock(EntityReferenceResolver.class);
        var accounting = mock(InvAccountingService.class);
        var lots = mock(LotService.class);
        when(accounting.processInvAccounting(any(), any(InvHeader.class), any(), any(), anyBoolean(), anyMap())).thenReturn(true);
        var business = new AdjustTransactionBusiness(null) {
            @Override protected LotService lotService() { return lots; }
            @Override protected PackagingResolverService packagingResolverService() { return packaging; }
            @Override protected EntityReferenceResolver entityReferenceResolver() { return resolver; }
            @Override protected InvAccountingService invAccountingService() { return accounting; }
        };
        var row = InvTransactionDTO.builder().checkId(-1L).itemId(666906944935680L).itemCode("1101002")
                .siteId(666511402641152L).warehouseId(666513873057536L)
                .lotId(689449803626752L).lotCode("LOT-1101002-01-10-2026-00003")
                .unit("KG").quantity(new BigDecimal("5")).unitCost(new BigDecimal("9000"))
                .totalAmount(new BigDecimal("45000")).debit("152").credit("3381")
                .refType("AUDIT").refHeaderCode("AUDIT-20261002_00005")
                .refCode(null).refId(689798252666112L).build();
        if (!audit) { row.setRefId(null); row.setRefHeaderCode(null); row.setRefCode(null); row.setLotCode(null); }
        var refs = new RefTransactionResponse();
        refs.setLotMasterDTOMap(new ConcurrentHashMap<>());
        refs.setInvTransactionDTOMap(new ConcurrentHashMap<>());
        refs.getItemDTOMap().put("1101002", ItemDTO.builder().id(row.getItemId()).code("1101002")
                .stock(true).unit("KG").build());
        refs.getSiteDTOMap().put("NM02", SiteDTO.builder().id(row.getSiteId()).code("NM02")
                .isLocation(false).build());
        refs.getWarehouseDTOMap().put("NM0201NVLC", WarehouseDTO.builder().id(row.getWarehouseId())
                .code("NM0201NVLC").siteId(row.getSiteId()).siteCode("NM02").build());
        var errors = new HashMap<Long, List<InfoMessageDTO>>();
        assertThatCode(() -> business.processRecord(RequestContext.of(665005190681088L, "test"),
                InvHeader.builder().id(99L).transaction(direction).type(audit ? "AUDIT" : "DIRECT").transCode("IN007").build(),
                row, refs, true, errors)).doesNotThrowAnyException();
        assertThat(errors).isEmpty();
        assertThat(refs.getInvTransactionDTOMap()).hasSize(1);
        var saved = refs.getInvTransactionDTOMap().values().iterator().next();
        assertThat(saved.getId()).isPositive();
        assertThat(saved.getRefId()).isEqualTo(audit ? 689798252666112L : null);
        assertThat(saved.getLocationId()).isNull();
        assertThat(saved.getRefCode()).isNull();
        assertThat(saved.getTotalAmount()).isEqualByComparingTo("45000");
        if (audit) {
            assertThat(refs.getLotTransactionDTOMap()).hasSize(1);
            var movement = refs.getLotTransactionDTOMap().values().iterator().next();
            assertThat(movement.getLotId()).isEqualTo(row.getLotId());
            assertThat(movement.getRefCode()).isNull();
            assertThat(movement.getRefId()).isEqualTo(row.getRefId());
            assertThat(movement.getTotalAmount()).isEqualByComparingTo("45000");
        } else {
            // Thieu ma lo phai di den policy lo, khong get(null) tren snapshot lo.
            verify(lots).processUpdateLot(any(), eq(true), eq(errors), any(BigDecimal.class), eq("KG"),
                    any(InvHeader.class), eq(saved), eq(row.getLotMasterDTOs()), eq(refs));
            assertThat(row.getLotMasterDTOs()).hasSize(1);
            assertThat(row.getLotMasterDTOs().getFirst().getCode()).isNull();
        }
        verify(accounting).processInvAccounting(any(), any(InvHeader.class), eq(saved), eq(refs), eq(true), eq(errors));
    }
}
