package com.xdp.inv.service.workflow.inv_header;

import com.xdp.inv.config.ScmProperties;
import com.xdp.inv.model.InvHeader;
import com.xdp.inv.model.InvTransaction;
import com.xdp.inv.service.InvTransactionService;
import com.xdp.inv.service.ItemExchangeService;
import com.xdp.inv.service.ItemService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.ItemDTO;
import com.xdp.scm_inv.sdk.dto.ItemExchangeDTO;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.ObjectProvider;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class InvHeaderSubmissionQuantityPolicyTest {
    @ParameterizedTest
    @ValueSource(strings = {"GI", "GR"})
    void persistedDraftIsRecheckedAgainstCurrentWholeQuantityPolicy(String transaction) {
        RequestContext context = RequestContext.of(137L, "tester");
        InvHeader header = InvHeader.builder().id(100L).transaction(transaction)
                .transType("GI".equals(transaction) ? "GI-MATERIAL" : "GR").build();
        InvTransaction row = InvTransaction.builder().id(1L).itemId(10L).siteId(20L).warehouseId(30L)
                .unit("KG").quantity(new BigDecimal("0.585"))
                .unitBase("KG").baseQuantity(new BigDecimal("0.585")).build();
        ItemDTO item = ItemDTO.builder().id(10L).companyId(137L).code("MATERIAL").unit("KG")
                .exchanges(List.of(ItemExchangeDTO.builder().fromUnit("KG").toUnit("KG")
                        .rate(BigDecimal.ONE).wholeQuantityOnly(true).status(1).build())).build();
        ItemExchangeService exchanges = spy(new ItemExchangeService(
                null, null, null, null, null, null, new ScmProperties()));
        doReturn(Map.of(10L, item)).when(exchanges).getItemMapWithExchanges(context, Set.of(10L));
        InvTransactionService transactions = mock(InvTransactionService.class);
        when(transactions.findByHeaderId(context, 100L)).thenReturn(List.of(row));
        ItemService items = mock(ItemService.class);
        InvHeaderSubmissionValidator validator = new InvHeaderSubmissionValidator(
                null, null, null, null, null, null, provider(exchanges), provider(transactions),
                null, provider(items), null);

        assertThatThrownBy(() -> validator.validateTransaction(context, header))
                .isInstanceOfSatisfying(BusinessException.class,
                        failure -> assertThat(failure.getCode()).isEqualTo("6522"));
        verify(exchanges).getItemMapWithExchanges(context, Set.of(10L));
        verifyNoInteractions(items);

        item.getExchanges().getFirst().setWholeQuantityOnly(false);
        validator.validateTransaction(context, header);
        verify(items).validateActiveItems(context, Set.of(10L));
        assertThat(row.getBaseQuantity()).isEqualByComparingTo("0.585");
        assertThat(row.getBaseUnit()).isEqualTo("KG");
    }

    @SuppressWarnings("unchecked")
    private static <T> ObjectProvider<T> provider(T value) {
        ObjectProvider<T> provider = mock(ObjectProvider.class);
        when(provider.getObject()).thenReturn(value);
        return provider;
    }
}
