package com.xdp.inv.service;

import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.BaseTransactionDTO;
import com.xdp.scm_inv.sdk.dto.ItemDTO;
import com.xdp.scm_inv.sdk.dto.SiteDTO;
import com.xdp.scm_inv.sdk.dto.WarehouseDTO;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anySet;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AllocationSalesCommandTest {
    @Mock private RedisLockService redisLockService;
    @Mock private ItemWarehouseAllocationService itemWarehouseAllocationService;
    @Mock private ItemService items;
    @Mock private SiteService sites;
    @Mock private WarehouseService warehouses;
    @Mock private WarehouseLocationService locations;
    @InjectMocks private AllocationCommandService service;

    @Test
    void unreservedSoDoesNotRequireWarehouseOrResolveMasterData() {
        service.processSO(RequestContext.of(137L, "tester"), "NONE", List.of(new BaseTransactionDTO()));
        verifyNoInteractions(items, sites, warehouses, locations, redisLockService, itemWarehouseAllocationService);
    }

    @Test
    void doResolvesLocalMasterIdsBeforeTakingTheSameLocksAsGi() {
        RequestContext context = RequestContext.of(137L, "tester");
        BaseTransactionDTO line = BaseTransactionDTO.builder().headerCode("DO-001").itemCode("HH-001")
                .siteCode("SITE-A").warehouseCode("WH-A").itemId(999L).siteId(998L).warehouseId(997L).build();
        when(items.findMapByCodes(context, Set.of("HH-001"))).thenReturn(Map.of("HH-001",
                ItemDTO.builder().id(10L).code("HH-001").build()));
        when(sites.findMapByCodes(context, Set.of("SITE-A"))).thenReturn(Map.of("SITE-A",
                SiteDTO.builder().id(20L).code("SITE-A").build()));
        when(warehouses.findMapByCodes(context, Set.of("WH-A"))).thenReturn(Map.of("WH-A",
                WarehouseDTO.builder().id(30L).code("WH-A").build()));
        when(redisLockService.executeMultiLock(anyList(), any(), eq(2), eq(200L))).thenAnswer(call -> {
            Supplier<?> action = call.getArgument(1);
            return action.get();
        });

        service.processDO(context, List.of(line));

        assertThat(line.getItemId()).isEqualTo(10L);
        assertThat(line.getSiteId()).isEqualTo(20L);
        assertThat(line.getWarehouseId()).isEqualTo(30L);
        verify(itemWarehouseAllocationService).processDO(context, List.of(line));
        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<String>> keys = ArgumentCaptor.forClass(List.class);
        verify(redisLockService).executeMultiLock(keys.capture(), any(), eq(2), eq(200L));
        assertThat(keys.getValue()).contains(
                RedisLockService.LockKeyBuilder.itemWarehouse(137L, 10L, 20L, 30L, null),
                RedisLockService.LockKeyBuilder.wmsSourceHeader(137L, "DO", "DO-001"));
    }
    @ParameterizedTest
    @CsvSource({"true,", "true,rack", "false,rack"})
    void locationConfigurationDoesNotPreventTheWarehouseStockCheck(boolean siteLocations, String level) {
        RequestContext context = RequestContext.of(137L, "tester");
        BaseTransactionDTO row = soLine();
        stubSoMaster(context, siteLocations, level);
        when(redisLockService.executeMultiLock(anyList(), any(), eq(2), eq(200L))).thenAnswer(call -> {
            Supplier<?> action = call.getArgument(1);
            return action.get();
        });
        service.processSO(context, "AUTO", List.of(row));
        verify(itemWarehouseAllocationService).processSO(context, "AUTO", List.of(row));
        verifyNoInteractions(locations);
    }

    @Test
    void anExternalPositionIdCannotDisappearDuringSoNormalization() {
        RequestContext context = RequestContext.of(137L, "tester");
        BaseTransactionDTO row = soLine();
        row.setLocationId(999L);
        stubSoMaster(context, false, null);
        assertThatThrownBy(() -> service.processSO(context, "AUTO", List.of(row)))
                .isInstanceOfSatisfying(BusinessException.class,
                        failure -> assertThat(failure.getCode()).isEqualTo("8689"));
        verifyNoInteractions(redisLockService, itemWarehouseAllocationService, locations);
    }

    @Test
    void validSoUsesLocalBucketAndSoSourceLocksAndAcceptsTheWarehouseAlias() {
        RequestContext context = RequestContext.of(137L, "tester");
        BaseTransactionDTO row = soLine();
        row.setLocationCode("WH-A");
        stubSoMaster(context, false, null);
        when(redisLockService.executeMultiLock(anyList(), any(), eq(2), eq(200L))).thenAnswer(call -> {
            Supplier<?> action = call.getArgument(1);
            return action.get();
        });
        service.processSO(context, "AUTO", List.of(row));
        assertThat(row.getItemId()).isEqualTo(10L);
        assertThat(row.getLocationId()).isNull();
        verify(itemWarehouseAllocationService).processSO(context, "AUTO", List.of(row));
        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<String>> keys = ArgumentCaptor.forClass(List.class);
        verify(redisLockService).executeMultiLock(keys.capture(), any(), eq(2), eq(200L));
        assertThat(keys.getValue()).contains(
                RedisLockService.LockKeyBuilder.wmsSourceHeader(137L, "SO", "SO-001"),
                RedisLockService.LockKeyBuilder.itemWarehouse(137L, 10L, 20L, 30L, null));
        verifyNoInteractions(locations);
    }

    private BaseTransactionDTO soLine() {
        return BaseTransactionDTO.builder().id(200L).code("SO-001-1").headerId(100L).headerCode("SO-001")
                .itemId(999L).siteId(998L).warehouseId(997L).itemCode("HH-001").siteCode("SITE-A")
                .warehouseCode("WH-A").quantity(BigDecimal.TEN).unit("PCS").build();
    }

    private void stubSoMaster(RequestContext context, boolean siteLocations, String level) {
        when(items.findMapByCodes(context, Set.of("HH-001"))).thenReturn(Map.of("HH-001",
                ItemDTO.builder().id(10L).code("HH-001").name("Steel").status(1).build()));
        when(sites.findMapByCodes(context, Set.of("SITE-A"))).thenReturn(Map.of("SITE-A",
                SiteDTO.builder().id(20L).code("SITE-A").status(1).isLocation(siteLocations).build()));
        when(warehouses.findMapByCodes(context, Set.of("WH-A"))).thenReturn(Map.of("WH-A",
                WarehouseDTO.builder().id(30L).siteId(20L).code("WH-A").status(1).maxLocationType(level).build()));
    }

}
