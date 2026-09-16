package com.xdp.inv.service;

import com.xdp.inv.model.LotBinding;
import com.xdp.inv.model.LotMaster;
import com.xdp.inv.repository.LotBindingRepo;
import com.xdp.inv.repository.LotMasterRepo;
import com.xdp.inv.repository.WarehouseLocationRepo;
import com.xdp.inv.model.WarehouseLocation;
import com.xdp.inv.wms.operation.model.WmsTaskLine;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.utils.Constants;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class LotLocationBindingServiceTest {

    @Mock LotMasterRepo lotMasterRepo;
    @Mock LotBindingRepo bindingRepo;
    @Mock WarehouseLocationRepo locationRepo;

    LotLocationBindingService service;
    RequestContext context;

    @BeforeEach
    void setUp() {
        service = new LotLocationBindingService(lotMasterRepo, bindingRepo, locationRepo);
        context = RequestContext.builder()
                .companyId(1L)
                .requester("tester")
                .requestTime(Instant.parse("2026-09-15T03:00:00Z"))
                .build();
    }

    @Test
    void putAwayCreatesLocationChildUnderWarehouseBinding() {
        LotMaster lot = LotMaster.builder()
                .id(10L).companyId(1L).lotBindingId(20L)
                .itemId(30L).siteId(40L).warehouseId(50L)
                .build();
        LotBinding parent = LotBinding.builder()
                .id(20L).companyId(1L).lotCatalogId(60L)
                .itemId(30L).siteId(40L).warehouseId(50L)
                .bindingLevel("WAREHOUSE")
                .status(Constants.ENTITY_ACTIVE)
                .build();
        WmsTaskLine line = WmsTaskLine.builder()
                .lotId(10L).toLocationId(70L).refId(80L)
                .build();
        when(lotMasterRepo.streamAllByCompanyIdAndIdIn(1L, Set.of(10L)))
                .thenReturn(Stream.of(lot));
        when(bindingRepo.findByCompanyIdAndId(1L, 20L)).thenReturn(Optional.of(parent));
        when(bindingRepo.findByCompanyIdAndParentBindingIdAndLocationIdAndBindingLevelAndStatus(
                1L, 20L, 70L, "LOCATION", Constants.ENTITY_ACTIVE))
                .thenReturn(Optional.empty());
        when(locationRepo.findByCompanyIdAndId(1L, 70L)).thenReturn(Optional.of(
                WarehouseLocation.builder().id(70L).companyId(1L).warehouseId(50L)
                        .status(Constants.ENTITY_ACTIVE).build()));

        service.recordPutAwayBindings(context, List.of(line));

        ArgumentCaptor<LotBinding> captor = ArgumentCaptor.forClass(LotBinding.class);
        verify(bindingRepo).save(captor.capture());
        LotBinding child = captor.getValue();
        assertThat(child.getParentBindingId()).isEqualTo(20L);
        assertThat(child.getLotCatalogId()).isEqualTo(60L);
        assertThat(child.getItemId()).isEqualTo(30L);
        assertThat(child.getSiteId()).isEqualTo(40L);
        assertThat(child.getWarehouseId()).isEqualTo(50L);
        assertThat(child.getLocationId()).isEqualTo(70L);
        assertThat(child.getBindingLevel()).isEqualTo("LOCATION");
        assertThat(child.getFirstTransactionId()).isEqualTo(80L);
    }

    @Test
    void directReceiptCreatesLocationChildWithGrAsFirstSource() {
        LotBinding parent = LotBinding.builder()
                .id(20L).companyId(1L).lotCatalogId(60L)
                .itemId(30L).siteId(40L).warehouseId(50L)
                .bindingLevel("WAREHOUSE").status(Constants.ENTITY_ACTIVE).build();
        when(bindingRepo.findByCompanyIdAndParentBindingIdAndLocationIdAndBindingLevelAndStatus(
                1L, 20L, 70L, "LOCATION", Constants.ENTITY_ACTIVE))
                .thenReturn(Optional.empty());
        when(locationRepo.findByCompanyIdAndId(1L, 70L)).thenReturn(Optional.of(
                WarehouseLocation.builder().id(70L).companyId(1L).warehouseId(50L)
                        .status(Constants.ENTITY_ACTIVE).build()));

        service.recordReceiptBinding(context, parent, 70L, 80L);

        ArgumentCaptor<LotBinding> captor = ArgumentCaptor.forClass(LotBinding.class);
        verify(bindingRepo).save(captor.capture());
        assertThat(captor.getValue()).satisfies(child -> {
            assertThat(child.getParentBindingId()).isEqualTo(20L);
            assertThat(child.getLocationId()).isEqualTo(70L);
            assertThat(child.getFirstSourceType()).isEqualTo("GR");
            assertThat(child.getFirstTransactionId()).isEqualTo(80L);
        });
    }
}
