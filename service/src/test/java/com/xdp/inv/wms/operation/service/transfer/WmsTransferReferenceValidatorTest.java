package com.xdp.inv.wms.operation.service.transfer;

import com.xdp.inv.model.LotMaster;
import com.xdp.inv.model.LotTransaction;
import com.xdp.inv.model.WarehouseLocation;
import com.xdp.inv.repository.LotMasterRepo;
import com.xdp.inv.repository.WarehouseLocationRepo;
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
    @Mock private WarehouseLocationRepo warehouseLocationRepo;

    private WmsTransferReferenceValidator validator;
    private RequestContext context;

    @BeforeEach
    void setUp() {
        validator = new WmsTransferReferenceValidator(lotMasterRepo, warehouseLocationRepo);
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
        when(warehouseLocationRepo.streamAllByCompanyIdAndIdIn(1L, java.util.Set.of(301L, 302L)))
                .thenReturn(Stream.of(location(301L, 201L), location(302L, 202L)));

        assertDoesNotThrow(() -> validator.validate(context, List.of(source), Map.of("PAIR-1", target)));
    }

    @Test
    void rejectsNonLeafSourceLocation() {
        LotTransaction source = transaction("PAIR-1", 11L, 101L, 201L, 301L, 401L);
        LotTransaction target = transaction("PAIR-1", 11L, 102L, 202L, 302L, 402L);
        when(lotMasterRepo.streamAllByCompanyIdAndIdIn(1L, java.util.Set.of(401L, 402L)))
                .thenReturn(Stream.of(lot(401L, source), lot(402L, target)));
        when(warehouseLocationRepo.streamAllByCompanyIdAndIdIn(1L, java.util.Set.of(301L, 302L)))
                .thenReturn(Stream.of(location(301L, 201L, false), location(302L, 202L, true)));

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

    private WarehouseLocation location(Long id, Long warehouseId) {
        return location(id, warehouseId, true);
    }

    private WarehouseLocation location(Long id, Long warehouseId, boolean leaf) {
        return WarehouseLocation.builder().id(id).warehouseId(warehouseId).isLeaf(leaf).build();
    }
}