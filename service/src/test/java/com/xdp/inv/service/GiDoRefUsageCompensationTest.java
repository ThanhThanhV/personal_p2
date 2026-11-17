package com.xdp.inv.service;

import com.xdp.inv.wms.service.WmsConfigService;
import com.xdp.inv.wms.operation.repository.WmsTaskLineRepo;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import com.xdp.inv.repository.RefUsageRepo;

import com.xdp.inv.service.external.DoInventoryReferenceClient;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_so.sdk.dto.RefUsageSoDTO;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.List;
import java.util.Map;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

class GiDoRefUsageCompensationTest {
    @ParameterizedTest
    @CsvSource({"0,false", "1,true", "2,false"})
    void onlyConfirmedLocalRollbackReleasesTheExactRemoteUsage(int status, boolean release) {
        DoInventoryReferenceClient sales = mock(DoInventoryReferenceClient.class);
        GiDoReferenceService service = new GiDoReferenceService(sales, null, null, null, null, null, mock(RefUsageRepo.class),
                new StaticListableBeanFactory().getBeanProvider(WmsConfigService.class),
                new StaticListableBeanFactory().getBeanProvider(WmsTaskLineRepo.class));
        RequestContext context = RequestContext.of(137L, "tester");
        List<RefUsageSoDTO> usages = List.of(RefUsageSoDTO.builder().targetCode("GI-001").targetTransId(1L).build());
        GiDoReferenceService.DoIssuePlan plan = new GiDoReferenceService.DoIssuePlan(Map.of(), Map.of(), usages);
        TransactionSynchronizationManager.setActualTransactionActive(true);
        TransactionSynchronizationManager.initSynchronization();
        try {
            service.recordApprovedDoUsage(context, plan);
            verify(sales).recordDoGiUsages(context, usages);
            TransactionSynchronization callback = TransactionSynchronizationManager.getSynchronizations().getFirst();
            callback.afterCompletion(status);
            if (release) {
                verify(sales).releaseDoGiUsages(context, usages);
            } else {
                verify(sales, never()).releaseDoGiUsages(context, usages);
            }
        } finally {
            TransactionSynchronizationManager.clear();
        }
    }
}
