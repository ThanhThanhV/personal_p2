package com.xdp.inv.wms.service;

import com.xdp.inv.model.Config;
import com.xdp.inv.repository.WmsTransactionRefConfigRepo;
import com.xdp.inv.repository.ConfigRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.TenantWmsConfig;
import com.xdp.scm_inv.sdk.dto.response.WmsConfigCheckResponse;
import com.xdp.scm_inv.sdk.dto.response.WmsTypeOptionResponse;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.redisson.api.RedissonClient;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

@ExtendWith(MockitoExtension.class)
class WmsConfigServiceTest {

    @Mock private ConfigRepo configRepo;
    @Mock private RedissonClient redissonClient;

    private WmsConfigService service;
    private RequestContext context;

    @BeforeEach
    void setUp() {
        service = new WmsConfigService(configRepo, mock(WmsTransactionRefConfigRepo.class), redissonClient);
        context = RequestContext.of(1L, "tester");
    }

    @ParameterizedTest
    @CsvSource({
            "false,false,false", "true,false,false",
            "false,true,false", "false,false,true",
            "true,true,false", "true,false,true",
            "false,true,true", "true,true,true"
    })
    void checksAllWmsLayersIndependently(boolean planning, boolean allocation, boolean logistics) {
        Config row = Config.builder().companyId(1L).config(Map.of(
                "enableRequestPlanning", planning,
                "enableAllocation", allocation,
                "enableWarehouseLogistics", logistics
        )).build();
        when(configRepo.findAllByCompanyIdAndTypeAndStatusOrderByCreateDateDesc(
                1L, "wms_config", ApplicationConstants.STATUS_ACTIVE
        )).thenReturn(List.of(row));

        assertFlags(service.checkWmsConfig(context), planning, allocation, logistics);
        verifyNoInteractions(redissonClient);
    }

    @ParameterizedTest
    @CsvSource({
            "2025-12-31T23:59:59Z,false",
            "2026-01-01T00:00:00Z,true",
            "2026-12-31T23:59:59Z,true",
            "2027-01-01T00:00:00Z,false"
    })
    void checksCurrentProfileAtEffectiveBoundaries(String time, boolean expected) {
        RequestContext timedContext = mock(RequestContext.class);
        when(timedContext.getCompanyId()).thenReturn(1L);
        when(timedContext.getRequestTime()).thenReturn(Instant.parse(time));
        Config row = profile(10L, "WMS-2026", "2026-01-01T00:00:00Z",
                "2027-01-01T00:00:00Z", "AUTO_CREATE");
        when(configRepo.findAllByCompanyIdAndTypeAndStatusOrderByCreateDateDesc(
                1L, "wms_config", ApplicationConstants.STATUS_ACTIVE
        )).thenReturn(List.of(row));

        assertFlags(service.checkWmsConfig(timedContext), expected, expected, expected);
        verifyNoInteractions(redissonClient);
    }

    @Test
    void checkReturnsDisabledFlagsWithoutConfigAndUsesRequestedCompany() {
        when(configRepo.findAllByCompanyIdAndTypeAndStatusOrderByCreateDateDesc(
                137L, "wms_config", ApplicationConstants.STATUS_ACTIVE
        )).thenReturn(List.of());

        assertFlags(service.checkWmsConfig(RequestContext.of(137L, "tester")), false, false, false);
        verify(configRepo).findAllByCompanyIdAndTypeAndStatusOrderByCreateDateDesc(
                137L, "wms_config", ApplicationConstants.STATUS_ACTIVE);
        verifyNoInteractions(redissonClient);
    }

    @Test
    void checkReReadsConfigAfterItChanges() {
        Config enabled = Config.builder().config(Map.of("enableRequestPlanning", true)).build();
        Config disabled = Config.builder().config(Map.of()).build();
        when(configRepo.findAllByCompanyIdAndTypeAndStatusOrderByCreateDateDesc(
                1L, "wms_config", ApplicationConstants.STATUS_ACTIVE
        )).thenReturn(List.of(enabled), List.of(disabled));

        assertFlags(service.checkWmsConfig(context), true, false, false);
        assertFlags(service.checkWmsConfig(context), false, false, false);
        verifyNoInteractions(redissonClient);
    }

    private void assertFlags(WmsConfigCheckResponse response, boolean planning,
                             boolean allocation, boolean logistics) {
        assertEquals("Quản lý yêu cầu kho", response.getRequestPlanning().getName());
        assertEquals("Giữ và phân bổ tồn kho", response.getAllocation().getName());
        assertEquals("Vận hành kho theo vị trí", response.getWarehouseLogistics().getName());
        assertEquals(planning, response.getRequestPlanning().isEnabled());
        assertEquals(allocation, response.getAllocation().isEnabled());
        assertEquals(logistics, response.getWarehouseLogistics().isEnabled());
        assertEquals(List.of("REQ-GR", "REQ-GI", "REQ-TRANSFER"),
                response.getRequestPlanning().getTypes().stream().map(WmsTypeOptionResponse::getType).toList());
        assertEquals(List.of("Yêu cầu nhập kho", "Yêu cầu xuất kho", "Yêu cầu điều chuyển"),
                response.getRequestPlanning().getTypes().stream().map(WmsTypeOptionResponse::getName).toList());
        assertEquals(List.of("REQ-GI", "REQ-TRANSFER"),
                response.getAllocation().getTypes().stream().map(WmsTypeOptionResponse::getType).toList());
        assertEquals(List.of("Giữ hàng cho yêu cầu xuất kho", "Giữ hàng cho yêu cầu điều chuyển"),
                response.getAllocation().getTypes().stream().map(WmsTypeOptionResponse::getName).toList());
        assertEquals(List.of("PUT_AWAY", "PICKING", "TRANSFER"),
                response.getWarehouseLogistics().getTypes().stream().map(WmsTypeOptionResponse::getType).toList());
        assertEquals(List.of("Cất hàng", "Lấy hàng", "Điều chuyển nội bộ"),
                response.getWarehouseLogistics().getTypes().stream().map(WmsTypeOptionResponse::getName).toList());
    }

    @Test
    void resolvesProfileByEffectiveBusinessTime() {
        Config config2026 = profile(
                10L,
                "WMS-2026",
                "2026-01-01T00:00:00Z",
                "2027-01-01T00:00:00Z",
                "MANUAL_CREATE"
        );
        Config config2027 = profile(
                11L,
                "WMS-2027",
                "2027-01-01T00:00:00Z",
                "2028-01-01T00:00:00Z",
                "AUTO_CREATE"
        );
        when(configRepo.findAllByCompanyIdAndTypeAndStatusOrderByCreateDateDesc(
                1L, "wms_config", ApplicationConstants.STATUS_ACTIVE
        )).thenReturn(List.of(config2027, config2026));

        TenantWmsConfig resolved2026 = service.getWmsConfig(
                context,
                Instant.parse("2026-06-01T00:00:00Z")
        );
        TenantWmsConfig resolved2027 = service.getWmsConfig(
                context,
                Instant.parse("2027-06-01T00:00:00Z")
        );

        assertEquals("WMS-2026", resolved2026.getVersion());
        assertEquals("MANUAL_CREATE", resolved2026.getPickingCreationMode());
        assertEquals("WMS-2027", resolved2027.getVersion());
        assertEquals("AUTO_CREATE", resolved2027.getPickingCreationMode());
    }

    @Test
    void keepsWmsDisabledWhenTenantHasNoPublishedProfile() {
        when(configRepo.findAllByCompanyIdAndTypeAndStatusOrderByCreateDateDesc(
                1L, "wms_config", ApplicationConstants.STATUS_ACTIVE
        )).thenReturn(List.of());

        TenantWmsConfig resolved = service.getWmsConfig(
                context,
                Instant.parse("2026-09-07T00:00:00Z")
        );

        assertFalse(resolved.isEnableRequestPlanning());
        assertFalse(resolved.isEnableAllocation());
        assertFalse(resolved.isEnableWarehouseLogistics());
    }

    @Test
    void keepsCoreEnabledWhenConfigRepositoryReturnsNull() {
        when(configRepo.findAllByCompanyIdAndTypeAndStatusOrderByCreateDateDesc(
                1L, "wms_config", ApplicationConstants.STATUS_ACTIVE
        )).thenReturn(null);

        assertWmsDisabled(service.getWmsConfig(context, Instant.parse("2026-10-07T00:00:00Z")));
    }

    @Test
    void keepsCoreEnabledWhenStoredConfigDataIsNullOrEmpty() {
        Config row = Config.builder().id(10L).companyId(1L).build();
        when(configRepo.findAllByCompanyIdAndTypeAndStatusOrderByCreateDateDesc(
                1L, "wms_config", ApplicationConstants.STATUS_ACTIVE
        )).thenReturn(List.of(row));

        assertWmsDisabled(service.getWmsConfig(context, Instant.parse("2026-10-07T00:00:00Z")));
        row.setConfig(Map.of());
        assertWmsDisabled(service.getWmsConfig(context, Instant.parse("2026-10-07T00:00:00Z")));
    }

    private void assertWmsDisabled(TenantWmsConfig config) {
        assertEquals(1L, config.getCompanyId());
        assertFalse(config.isEnableRequestPlanning());
        assertFalse(config.isEnableAllocation());
        assertFalse(config.isEnableWarehouseLogistics());
    }

    @Test
    void disableCreatesDefaultProfileWhenTenantHasNoConfig() {
        when(configRepo.findAllByCompanyIdAndTypeAndStatusOrderByCreateDateDesc(
                1L, "wms_config", ApplicationConstants.STATUS_ACTIVE
        )).thenReturn(List.of());

        TenantWmsConfig resolved = service.disableWms(context);

        ArgumentCaptor<Config> captor = ArgumentCaptor.forClass(Config.class);
        verify(configRepo).save(captor.capture());
        Config saved = captor.getValue();
        assertEquals(1L, saved.getCompanyId());
        assertEquals("wms_config", saved.getType());
        assertEquals(ApplicationConstants.STATUS_ACTIVE, saved.getStatus());
        assertEquals(false, saved.getConfig().get("enableRequestPlanning"));
        assertEquals(false, saved.getConfig().get("enableAllocation"));
        assertEquals(false, saved.getConfig().get("enableWarehouseLogistics"));
        assertFalse(resolved.isEnableWarehouseLogistics());
    }

    @Test
    void disableTurnsOffAllExistingActiveProfilesAndPreservesTheirIdentity() {
        Config current = profile(
                10L,
                "WMS-2026",
                "2026-01-01T00:00:00Z",
                "2027-01-01T00:00:00Z",
                "AUTO_CREATE"
        );
        Config future = profile(
                11L,
                "WMS-2027",
                "2027-01-01T00:00:00Z",
                "2028-01-01T00:00:00Z",
                "AUTO_CREATE"
        );
        when(configRepo.findAllByCompanyIdAndTypeAndStatusOrderByCreateDateDesc(
                1L, "wms_config", ApplicationConstants.STATUS_ACTIVE
        )).thenReturn(List.of(future, current));

        service.disableWms(context);

        verify(configRepo).saveAll(List.of(future, current));
        for (Config profile : List.of(current, future)) {
            assertEquals(false, profile.getConfig().get("enableRequestPlanning"));
            assertEquals(false, profile.getConfig().get("enableAllocation"));
            assertEquals(false, profile.getConfig().get("enableWarehouseLogistics"));
        }
        assertEquals("WMS-2026", current.getConfig().get("version"));
        assertEquals("WMS-2027", future.getConfig().get("version"));
    }

    @Test
    void documentSnapshotDoesNotChangeWhenNextProfileBecomesEffective() {
        Config config2026 = profile(
                10L,
                "WMS-2026",
                "2026-01-01T00:00:00Z",
                "2027-01-01T00:00:00Z",
                "MANUAL_CREATE"
        );
        Config config2027 = profile(
                11L,
                "WMS-2027",
                "2027-01-01T00:00:00Z",
                "2028-01-01T00:00:00Z",
                "AUTO_CREATE"
        );
        when(configRepo.findAllByCompanyIdAndTypeAndStatusOrderByCreateDateDesc(
                1L, "wms_config", ApplicationConstants.STATUS_ACTIVE
        )).thenReturn(List.of(config2027, config2026));

        Map<String, Object> documentData = service.snapshot(
                context,
                null,
                Instant.parse("2026-12-20T00:00:00Z")
        );
        TenantWmsConfig resumedIn2027 = service.getWmsConfig(
                context,
                documentData,
                Instant.parse("2027-02-01T00:00:00Z")
        );

        assertEquals("WMS-2026", resumedIn2027.getVersion());
        assertEquals("MANUAL_CREATE", resumedIn2027.getPickingCreationMode());
    }

    @Test
    void rejectsOverlappingPublishedProfiles() {
        when(configRepo.findAllByCompanyIdAndTypeAndStatusOrderByCreateDateDesc(
                1L, "wms_config", ApplicationConstants.STATUS_ACTIVE
        )).thenReturn(List.of(profile(
                10L,
                "WMS-2026",
                "2026-01-01T00:00:00Z",
                "2027-01-01T00:00:00Z",
                "MANUAL_CREATE"
        )));
        TenantWmsConfig overlap = enabledConfig(
                "WMS-H2-2026",
                Instant.parse("2026-06-01T00:00:00Z"),
                Instant.parse("2027-06-01T00:00:00Z"),
                "AUTO_CREATE"
        );

        assertThrows(
                BusinessException.class,
                () -> service.saveWmsConfig(context, overlap)
        );
    }

    private Config profile(
            Long id,
            String version,
            String effectiveFrom,
            String effectiveTo,
            String pickingCreationMode
    ) {
        TenantWmsConfig dto = enabledConfig(
                version,
                Instant.parse(effectiveFrom),
                Instant.parse(effectiveTo),
                pickingCreationMode
        );
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("version", dto.getVersion());
        data.put("effectiveFrom", dto.getEffectiveFrom().toString());
        data.put("effectiveTo", dto.getEffectiveTo().toString());
        data.put("enableRequestPlanning", true);
        data.put("enableAllocation", true);
        data.put("enableWarehouseLogistics", true);
        data.put("putAwayCreationMode", "AUTO_CREATE");
        data.put("pickingCreationMode", pickingCreationMode);
        data.put("pickingLocationMode", "CONFIRM_ONLY");
        data.put("allowPartialIssue", true);
        data.put("allowPartialRequestClose", true);
        data.put("overIssuePolicy", "STRICT");
        return Config.builder()
                .id(id)
                .companyId(1L)
                .type("wms_config")
                .config(data)
                .status(ApplicationConstants.STATUS_ACTIVE)
                .build();
    }

    private TenantWmsConfig enabledConfig(
            String version,
            Instant effectiveFrom,
            Instant effectiveTo,
            String pickingCreationMode
    ) {
        return TenantWmsConfig.builder()
                .companyId(1L)
                .version(version)
                .effectiveFrom(effectiveFrom)
                .effectiveTo(effectiveTo)
                .enableRequestPlanning(true)
                .enableAllocation(true)
                .enableWarehouseLogistics(true)
                .putAwayCreationMode("AUTO_CREATE")
                .pickingCreationMode(pickingCreationMode)
                .pickingLocationMode("CONFIRM_ONLY")
                .allowPartialIssue(true)
                .allowPartialRequestClose(true)
                .overIssuePolicy("STRICT")
                .build();
    }
}
