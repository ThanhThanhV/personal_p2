package com.xdp.inv.integration;

import com.xdp.lib.dto.RequestContext;
import com.xdp.md.sdk.dto.ItemPackagingDTO;
import com.xdp.md.sdk.dto.request.ItemRequests.DetailKeysRequest;
import com.xdp.md.sdk.shared.ItemSharedService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class MdPackagingCatalogTest {
    private static final RequestContext CONTEXT = RequestContext.of(137L, "tester");
    @Mock private ItemSharedService mdItems;
    @InjectMocks private MdPackagingCatalog catalog;

    @Test
    void readsPackagingFromMdByItemWithoutLocalCatalogRows() {
        ItemPackagingDTO packaging = ItemPackagingDTO.builder().id(20L).itemId(10L).code("PACK01").uom("BOX").build();
        when(mdItems.findPackagingMapByItemIds(137L, "tester", Set.of(10L)))
                .thenReturn(Map.of(10L, List.of(packaging)));
        assertSame(packaging, catalog.resolve(CONTEXT, Set.of(10L), Set.of(), Set.of()).get(20L));
    }

    @Test
    void resolvesSelectedIdAndCurrentMdBarcode() {
        ItemPackagingDTO selected = ItemPackagingDTO.builder().id(20L).itemId(10L).code("PACK01").build();
        ItemPackagingDTO scanned = ItemPackagingDTO.builder().id(21L).itemId(10L).code("PACK02").barcode("MD-BARCODE").build();
        when(mdItems.packagingRowsV2(137L, "tester", new DetailKeysRequest(Set.of(20L), Set.of(), Set.of(), null)))
                .thenReturn(List.of(selected));
        when(mdItems.packagingRowsV2(137L, "tester", new DetailKeysRequest(Set.of(), Set.of(), Set.of("MD-BARCODE"), 1)))
                .thenReturn(List.of(scanned));
        Map<Long, ItemPackagingDTO> actual = catalog.resolve(CONTEXT, Set.of(), Set.of(20L), Set.of("MD-BARCODE"));
        assertSame(selected, actual.get(20L));
        assertSame(scanned, actual.get(21L));
    }

    @Test
    void emptySelectorsDoNotCallMd() {
        assertEquals(Map.of(), catalog.resolve(CONTEXT, Set.of(), Set.of(), Set.of()));
        verifyNoInteractions(mdItems);
    }
}
