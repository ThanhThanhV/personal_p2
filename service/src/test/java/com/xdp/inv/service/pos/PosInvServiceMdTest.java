package com.xdp.inv.service.pos;

import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.md.sdk.dto.CategoryDetailsDTO;
import com.xdp.md.sdk.dto.CategoryInfoDTO;
import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.md.sdk.dto.SiteDTO;
import com.xdp.md.sdk.dto.WarehouseDTO;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.dto.pos.DoDetailsDTO;
import com.xdp.scm_inv.sdk.dto.pos.DoHeaderDTO;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anySet;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** POS phải dùng cùng bộ metadata MD để dựng mã/kho/tài khoản, kể cả khi bảng danh mục Kho đã trống. */
@ExtendWith(MockitoExtension.class)
class PosInvServiceMdTest {

    @Mock
    private MdInventoryCatalog mdCatalog;

    @InjectMocks
    private PosInvService service;

    private final RequestContext context = RequestContext.of(137L, "pos-user");

    @Test
    void repeatedRowsUseBatchMdDataAndNestedCategoryAccounts() {
        DoHeaderDTO bill = bill();
        when(mdCatalog.categoriesByTypeAndCodes(eq(context), eq("goods-type"), anySet())).thenReturn(Map.of());
        when(mdCatalog.itemsByIds(context, Set.of(10L))).thenReturn(Map.of(10L,
                ItemDTO.builder().id(10L).code("MDITEM").goodsTypeId(11L).goodsGroupId(12L).build()));
        when(mdCatalog.warehousesByIds(context, Set.of(20L))).thenReturn(Map.of(20L,
                WarehouseDTO.builder().id(20L).code("MDWH").siteId(30L).build()));
        when(mdCatalog.sitesByIds(context, Set.of(30L))).thenReturn(Map.of(30L,
                SiteDTO.builder().id(30L).code("MDSITE").build()));
        when(mdCatalog.categoriesByTypeAndIds(context, "goods-group", Set.of(12L))).thenReturn(Map.of(12L,
                CategoryDetailsDTO.builder().id(12L).info(CategoryInfoDTO.builder()
                        .accountId("156").cogsAccount("632").build()).build()));

        List<InvTransactionDTO> result = ReflectionTestUtils.invokeMethod(service, "buildInvTransactions", context, bill);

        assertThat(result).hasSize(2).allSatisfy(row -> {
            assertThat(row.getItemCode()).isEqualTo("MDITEM");
            assertThat(row.getWarehouseCode()).isEqualTo("MDWH");
            assertThat(row.getSiteCode()).isEqualTo("MDSITE");
            assertThat(row.getDebit()).isEqualTo("632");
            assertThat(row.getCredit()).isEqualTo("156");
        });
        verify(mdCatalog, times(1)).itemsByIds(context, Set.of(10L));
        verify(mdCatalog, times(1)).warehousesByIds(context, Set.of(20L));
    }

    @Test
    void mdFailureStopsPosInsteadOfBecomingEmptyCatalog() {
        BusinessException failure = new BusinessException("MD_UNAVAILABLE", "MD unavailable");
        when(mdCatalog.categoriesByTypeAndCodes(eq(context), eq("goods-type"), anySet())).thenThrow(failure);
        assertThatThrownBy(() -> ReflectionTestUtils.invokeMethod(service, "buildInvTransactions", context, bill()))
                .isSameAs(failure);
    }

    private DoHeaderDTO bill() {
        DoDetailsDTO row = new DoDetailsDTO();
        row.setItemId(10L);
        row.setInvOrganizationId(20L);
        row.setQuantity(BigDecimal.ONE);
        row.setConvertUnitCode("EA");
        DoHeaderDTO bill = new DoHeaderDTO();
        bill.setBillId("POS-1");
        bill.setDetails(List.of(row, row));
        return bill;
    }
}
