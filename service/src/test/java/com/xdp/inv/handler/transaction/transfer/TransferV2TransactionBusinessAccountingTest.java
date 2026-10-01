package com.xdp.inv.handler.transaction.transfer;

import com.xdp.inv.dto.md.AccountDTO;
import com.xdp.inv.integration.MasterDataService;
import com.xdp.lib.dto.RequestContext;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class TransferV2TransactionBusinessAccountingTest {

    private static final RequestContext CONTEXT = RequestContext.of(1L, "test");

    @Test
    void acceptsOnlyAccountConfirmedByMasterData() {
        MasterDataService masterDataService = mock(MasterDataService.class);
        TransferV2TransactionBusiness business = new TransferV2TransactionBusiness(
                null, null, null, masterDataService, null, null);
        when(masterDataService.getAccounting(CONTEXT, "1561"))
                .thenReturn(AccountDTO.builder().id(1L).code("1561").build());

        assertThat(business.accountExists(CONTEXT, "1561")).isTrue();
        assertThat(business.accountExists(CONTEXT, "UNKNOWN")).isFalse();
    }

    @Test
    void failsClosedWhenMasterDataCannotValidateAccount() {
        MasterDataService masterDataService = mock(MasterDataService.class);
        TransferV2TransactionBusiness business = new TransferV2TransactionBusiness(
                null, null, null, masterDataService, null, null);
        when(masterDataService.getAccounting(CONTEXT, "1561"))
                .thenThrow(new IllegalStateException("Master Data unavailable"));

        assertThat(business.accountExists(CONTEXT, "1561")).isFalse();
    }
}
