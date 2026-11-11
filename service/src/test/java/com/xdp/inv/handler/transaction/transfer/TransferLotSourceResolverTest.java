package com.xdp.inv.handler.transaction.transfer;

import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.md.sdk.dto.SiteDTO;
import com.xdp.md.sdk.dto.WarehouseDTO;
import com.xdp.md.sdk.dto.WarehouseLocationDTO;
import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.inv.model.LotMaster;
import com.xdp.inv.repository.LotMasterRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.dto.InfoMessageDTO;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.verifyNoInteractions;

class TransferLotSourceResolverTest {

    private final LotMasterRepo lotRepo = mock(LotMasterRepo.class);
    private final MdInventoryCatalog mdCatalog = mock(MdInventoryCatalog.class);
    private final RequestContext context = RequestContext.of(137L, "test");
    private final TransferLotSourceResolver resolver = new TransferLotSourceResolver(
            lotRepo, mdCatalog);

    private LotMaster lot;
    private ItemDTO item;
    private SiteDTO site;
    private WarehouseDTO warehouse;

    @BeforeEach
    void setUp() {
        lot = LotMaster.builder().id(10L).code("LOT-01").itemId(20L)
                .siteId(30L).warehouseId(40L).locationId(50L).status(1).unit("EA").build();
        item = ItemDTO.builder().id(20L).code("ITEM-01").name("Item 01")
                .unit("EA").status(1).build();
        site = SiteDTO.builder().id(30L).code("SITE-01").name("Site 01")
                .isLocation(true).status(1).build();
        warehouse = WarehouseDTO.builder().id(40L).code("WH-01").name("Warehouse 01")
                .siteId(30L).status(1).build();
        WarehouseLocationDTO location = WarehouseLocationDTO.builder().id(50L).code("LOC-01")
                .name("Location 01").warehouseId(40L).isLeaf(true).status(1).build();

        when(lotRepo.findAllByCompanyIdAndIdIn(137L, Set.of(10L))).thenReturn(List.of(lot));
        when(lotRepo.findAllByCompanyIdAndCodeIn(137L, Set.of("LOT-01"))).thenReturn(List.of(lot));
        when(mdCatalog.validationItemsByIds(context, Set.of(20L))).thenReturn(Map.of(20L, item));
        when(mdCatalog.sitesByIds(context, Set.of(30L))).thenReturn(Map.of(30L, site));
        when(mdCatalog.warehousesByIds(context, Set.of(40L))).thenReturn(Map.of(40L, warehouse));
        when(mdCatalog.locationsByIds(context, Set.of(50L))).thenReturn(Map.of(50L, location));
    }

    @Test
    void onlyLotIdAndTargetInfersCompleteSourceAndBaseUnit() {
        InvTransactionDTO row = InvTransactionDTO.builder()
                .lotId(10L).toWarehouseId(99L).build();
        Map<Long, List<InfoMessageDTO>> errors = new LinkedHashMap<>();

        assertThat(resolver.resolveBatch(context, List.of(row), true, errors)).isTrue();

        assertThat(errors).isEmpty();
        assertThat(row.getLotCode()).isEqualTo("LOT-01");
        assertThat(row.getItemId()).isEqualTo(20L);
        assertThat(row.getItemCode()).isEqualTo("ITEM-01");
        assertThat(row.getSiteCode()).isEqualTo("SITE-01");
        assertThat(row.getWarehouseCode()).isEqualTo("WH-01");
        assertThat(row.getLocationCode()).isEqualTo("LOC-01");
        assertThat(row.getUnit()).isEqualTo("EA");
    }

    @ParameterizedTest
    @ValueSource(strings = {"NO_COST", "STANDARD_COST", "LOT", "MANUAL_SPECIFIC_COST",
            "MOVING_AVERAGE", "AVERAGE_PERIOD", "FIFO", "LIFO", "FEFO"})
    void nonLotManagedItemIgnoresStaleLotWithoutChangingSource(String method) {
        item.setLotManaged(false);
        item.setPricingMethod(method);
        when(mdCatalog.validationItemsByCodes(context, Set.of("ITEM-01"))).thenReturn(Map.of("ITEM-01", item));
        InvTransactionDTO row = InvTransactionDTO.builder().itemCode("ITEM-01")
                .lotId(999L).lotCode("STALE-LOT").warehouseCode("SOURCE-WH")
                .locationCode("SOURCE-LOC").build();

        assertThat(resolver.resolveBatch(context, List.of(row), true, new LinkedHashMap<>())).isTrue();
        assertThat(row.getLotId()).isNull();
        assertThat(row.getLotCode()).isNull();
        assertThat(row.getWarehouseCode()).isEqualTo("SOURCE-WH");
        assertThat(row.getLocationCode()).isEqualTo("SOURCE-LOC");
        verifyNoInteractions(lotRepo);
    }

    @Test
    void onlyLotCodeInfersCompleteSource() {
        InvTransactionDTO row = InvTransactionDTO.builder().lotCode("LOT-01").build();

        assertThat(resolver.resolveBatch(context, List.of(row), true, new LinkedHashMap<>())).isTrue();
        assertThat(row.getLotId()).isEqualTo(10L);
        assertThat(row.getWarehouseName()).isEqualTo("Warehouse 01");
        assertThat(row.getLocationName()).isEqualTo("Location 01");
    }

    @Test
    void lotManagedItemStillRejectsInvalidSelectedLot() {
        item.setLotManaged(true);
        when(mdCatalog.validationItemsByCodes(context, Set.of("ITEM-01"))).thenReturn(Map.of("ITEM-01", item));
        InvTransactionDTO row = InvTransactionDTO.builder().itemCode("ITEM-01")
                .lotCode("MISSING-LOT").build();
        Map<Long, List<InfoMessageDTO>> errors = new LinkedHashMap<>();

        assertThat(resolver.resolveBatch(context, List.of(row), true, errors)).isFalse();
        assertThat(errors.values()).flatExtracting(value -> value)
                .anySatisfy(error -> assertThat(error.getField()).isEqualTo("lot"));
    }

    @Test
    void rejectsLotIdAndCodeThatReferenceDifferentLots() {
        LotMaster other = LotMaster.builder().id(11L).code("LOT-02").status(1).build();
        when(lotRepo.findAllByCompanyIdAndCodeIn(137L, Set.of("LOT-02"))).thenReturn(List.of(other));
        InvTransactionDTO row = InvTransactionDTO.builder().lotId(10L).lotCode("LOT-02").build();
        Map<Long, List<InfoMessageDTO>> errors = new LinkedHashMap<>();

        assertThat(resolver.resolveBatch(context, List.of(row), true, errors)).isFalse();
        assertThat(errors.values()).flatExtracting(value -> value)
                .anySatisfy(error -> assertThat(error.getField()).isEqualTo("lot"));
    }

    @Test
    void rejectsSuppliedSourceThatDoesNotBelongToLot() {
        InvTransactionDTO row = InvTransactionDTO.builder()
                .lotId(10L).warehouseCode("WH-OTHER").build();
        Map<Long, List<InfoMessageDTO>> errors = new LinkedHashMap<>();

        assertThat(resolver.resolveBatch(context, List.of(row), true, errors)).isFalse();
        assertThat(errors.values()).flatExtracting(value -> value)
                .anySatisfy(error -> assertThat(error.getField()).isEqualTo("warehouse"));
    }

    @Test
    void warehouseManagedSiteRejectsLegacyLocationLotInsteadOfRollingItUp() {
        site.setIsLocation(false);
        InvTransactionDTO row = InvTransactionDTO.builder().lotId(10L).build();
        Map<Long, List<InfoMessageDTO>> errors = new LinkedHashMap<>();

        assertThat(resolver.resolveBatch(context, List.of(row), true, errors)).isFalse();
        assertThat(errors.values()).flatExtracting(value -> value)
                .anySatisfy(error -> assertThat(error.getField()).isEqualTo("location"));
    }

    @Test
    void locationManagedSiteRejectsNonLeafLotLocation() {
        WarehouseLocationDTO nonLeaf = WarehouseLocationDTO.builder().id(50L).code("LOC-01")
                .warehouseId(40L).isLeaf(false).status(1).build();
        when(mdCatalog.locationsByIds(context, Set.of(50L))).thenReturn(Map.of(50L, nonLeaf));
        Map<Long, List<InfoMessageDTO>> errors = new LinkedHashMap<>();

        assertThat(resolver.resolveBatch(context, List.of(InvTransactionDTO.builder().lotId(10L).build()), true, errors)).isFalse();
        assertThat(errors.values()).flatExtracting(value -> value)
                .anySatisfy(error -> assertThat(error.getField()).isEqualTo("location"));
    }
}
