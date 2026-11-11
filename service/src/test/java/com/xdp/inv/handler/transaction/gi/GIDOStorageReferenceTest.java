package com.xdp.inv.handler.transaction.gi;

import com.xdp.inv.wms.service.WmsConfigService;
import com.xdp.inv.wms.operation.repository.WmsTaskLineRepo;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.md.sdk.dto.SiteDTO;
import com.xdp.md.sdk.dto.WarehouseDTO;
import com.xdp.inv.dto.response.RefTransactionResponse;
import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.inv.model.InvHeader;
import com.xdp.inv.service.GiDoReferenceService;
import com.xdp.inv.service.RedisLockService;
import com.xdp.inv.service.external.DoInventoryReferenceClient;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.utils.IdCollector;
import com.xdp.scm_so.sdk.dto.DoTransactionDTO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Kiểm cặp nguồn trước resolver cấu hình chung của GI, không truy cập dữ liệu theo từng dòng. */
class GIDOStorageReferenceTest {
    private final RequestContext context = RequestContext.of(137L, "tester");
    private final DoInventoryReferenceClient sales = mock(DoInventoryReferenceClient.class);
    private final MdInventoryCatalog mdCatalog = mock(MdInventoryCatalog.class);
    private final GiDoReferenceService references = new GiDoReferenceService(
            sales, null, null, null, null, null, null,
                new StaticListableBeanFactory().getBeanProvider(WmsConfigService.class),
                new StaticListableBeanFactory().getBeanProvider(WmsTaskLineRepo.class));
    private final GIDOTransactionHandler handler = new GIDOTransactionHandler(
            sales, references, mock(RedisLockService.class));
    private final RefTransactionResponse snapshot = new RefTransactionResponse();
    private final IdCollector collector = new IdCollector();
    private DoTransactionDTO source;

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(handler, "mdCatalog", mdCatalog);
        source = DoTransactionDTO.builder().id(200L).code("DO-001-1").headerCode("DO-001")
                .itemCode("HH-001").siteCode("SITE-A").warehouseCode("WH-A").build();
        when(sales.getDoLinesForReference(context, Set.of(200L), Set.of())).thenReturn(List.of(source));
        collector.getSiteIds().add(20L);
        collector.getWarehouseIds().add(30L);
        snapshot.setItemDTOMap(new HashMap<>(Map.of("HH-001",
                ItemDTO.builder().id(10L).code("HH-001").name("Thép tấm").build())));
        when(mdCatalog.sitesByIds(context, Set.of(20L))).thenReturn(Map.of(
                20L, SiteDTO.builder().id(20L).code("SITE-A").status(1).build()));
        when(mdCatalog.warehousesByIds(context, Set.of(30L))).thenReturn(Map.of(
                30L, WarehouseDTO.builder().id(30L).siteId(20L).siteCode("SITE-A").code("WH-A").build()));
    }

    @Test
    void idOnlyRowsUseOneBatchPerCatalogAndRetainTheDoReference() {
        InvTransactionDTO first = line();
        InvTransactionDTO second = line();
        check(List.of(first, second));
        assertThat(first.getRefCode()).isEqualTo("DO-001-1");
        assertThat(second.getRefCode()).isEqualTo("DO-001-1");
        verify(mdCatalog).sitesByIds(context, Set.of(20L));
        verify(mdCatalog).warehousesByIds(context, Set.of(30L));
        verify(sales).getDoLinesForReference(context, Set.of(200L), Set.of());
    }

    @Test
    void incorrectSourcePairIsReportedBeforeSiteLocationConfiguration() {
        source.setWarehouseCode("WH-B");
        when(mdCatalog.sitesByIds(context, Set.of(20L))).thenReturn(Map.of(
                20L, SiteDTO.builder().id(20L).code("SITE-A").isLocation(true).status(1).build()));
        assertCode("8672", line());
    }

    @Test
    void giLocationCodeCannotBeReplacedSilentlyByTheWarehouseResolver() {
        InvTransactionDTO line = line();
        line.setLocationCode("LOC-A");
        assertCode("8682", line);
    }

    @Test
    void sourceDoLocationCannotBeDiscardedWhenPullingTheReference() {
        source.setLocationId(999L);
        assertCode("8682", line());
    }

    @Test
    void resolvingSourcesDoesNotRepairAContradictoryDoIdAndCode() {
        InvTransactionDTO line = line();
        line.setRefCode("DO-002-1");
        when(sales.getDoLinesForReference(context, Set.of(200L), Set.of("DO-002-1")))
                .thenReturn(List.of(source));
        assertCode("8671", line);
    }

    private void assertCode(String code, InvTransactionDTO line) {
        assertThatThrownBy(() -> check(List.of(line))).isInstanceOfSatisfying(BusinessException.class,
                failure -> assertThat(failure.getCode()).isEqualTo(code));
    }

    private void check(List<InvTransactionDTO> lines) {
        handler.enrichOtherReferences(context, true, InvHeader.builder().transType("GI-SO").build(),
                collector, snapshot, lines, new HashMap<>());
    }

    private InvTransactionDTO line() {
        return InvTransactionDTO.builder().refId(200L).itemId(10L).siteId(20L).warehouseId(30L).build();
    }
}
