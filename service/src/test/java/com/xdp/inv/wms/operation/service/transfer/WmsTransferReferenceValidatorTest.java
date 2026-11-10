package com.xdp.inv.wms.operation.service.transfer;

import java.util.function.Function;
import java.util.stream.Collectors;
import com.xdp.md.sdk.dto.WarehouseLocationDTO;
import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.inv.model.LotMaster;
import com.xdp.inv.model.LotTransaction;
import com.xdp.inv.repository.LotMasterRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class WmsTransferReferenceValidatorTest {

    @Mock private LotMasterRepo lotMasterRepo;
    @Mock
    private MdInventoryCatalog mdCatalog;

    private WmsTransferReferenceValidator validator;
    private RequestContext context;

    @BeforeEach
    void setUp() {
        validator = new WmsTransferReferenceValidator(lotMasterRepo, mdCatalog);
        context = RequestContext.of(1L, "planner");
    }

    @Test
    void rejectsSourceWithoutMatchingTargetPair() {
        LotTransaction source = transaction("PAIR-1", 11L, 101L, 201L, 301L, 401L);

        assertThrows(BusinessException.class, () -> validator.validate(context, List.of(source), Map.of()));
    }

    @Test
    void acceptsPairWithMatchingLotStorageAndLeafLocations() {
        LotTransaction source = transaction("PAIR-1", 11L, 101L, 201L, 301L, 401L);
        LotTransaction target = transaction("PAIR-1", 11L, 102L, 202L, 302L, 402L);
        when(lotMasterRepo.streamAllByCompanyIdAndIdIn(1L, java.util.Set.of(401L, 402L)))
                .thenReturn(Stream.of(lot(401L, source), lot(402L, target)));
        when(mdCatalog.locationsByIds(context, java.util.Set.of(301L, 302L)))
                .thenReturn(Stream.of(location(301L, 201L), location(302L, 202L)).collect(Collectors.toMap(WarehouseLocationDTO::getId, Function.identity(), (first, second) -> first)));

        assertDoesNotThrow(() -> validator.validate(context, List.of(source), Map.of("PAIR-1", target)));
    }

    @Test
    void rejectsNonLeafSourceLocation() {
        LotTransaction source = transaction("PAIR-1", 11L, 101L, 201L, 301L, 401L);
        LotTransaction target = transaction("PAIR-1", 11L, 102L, 202L, 302L, 402L);
        when(lotMasterRepo.streamAllByCompanyIdAndIdIn(1L, java.util.Set.of(401L, 402L)))
                .thenReturn(Stream.of(lot(401L, source), lot(402L, target)));
        when(mdCatalog.locationsByIds(context, java.util.Set.of(301L, 302L)))
                .thenReturn(Stream.of(location(301L, 201L, false), location(302L, 202L, true)).collect(Collectors.toMap(WarehouseLocationDTO::getId, Function.identity(), (first, second) -> first)));

        assertThrows(BusinessException.class, () -> validator.validate(context, List.of(source), Map.of("PAIR-1", target)));
    }

    private LotTransaction transaction(String refCode, Long itemId, Long siteId, Long warehouseId, Long locationId, Long lotId) {
        return LotTransaction.builder().refCode(refCode).itemId(itemId).siteId(siteId)
                .warehouseId(warehouseId).locationId(locationId).lotId(lotId).build();
    }

    private LotMaster lot(Long id, LotTransaction transaction) {
        return LotMaster.builder().id(id).itemId(transaction.getItemId()).siteId(transaction.getSiteId())
                .warehouseId(transaction.getWarehouseId()).locationId(transaction.getLocationId()).build();
    }

    private WarehouseLocationDTO location(Long id, Long warehouseId) {
        return location(id, warehouseId, true);
    }

    private WarehouseLocationDTO location(Long id, Long warehouseId, boolean leaf) {
        return WarehouseLocationDTO.builder().id(id).warehouseId(warehouseId).isLeaf(leaf).build();
    }
}