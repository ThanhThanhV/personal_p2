/*
package com.xdp.inv.observer.listener;

import com.xdp.inv.observer.event.WarehouseSummaryEvent;
import com.xdp.inv.service.WarehouseSummaryService;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.tenant.TenantManager;
import com.xdp.lib.tenant.TenantNotFoundException;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

@Service
public class WarehouseSummaryListener {
    private final TenantManager tenantManager;
    private final WarehouseSummaryService warehouseSummaryService;

    public WarehouseSummaryListener(TenantManager tenantManager, WarehouseSummaryService warehouseSummaryService) {
        this.tenantManager = tenantManager;
        this.warehouseSummaryService = warehouseSummaryService;
    }


    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    @Async
    public void processEvent(WarehouseSummaryEvent event) {
        try {
            tenantManager.setCurrentTenant(String.valueOf(event.getCompanyId()));
        } catch (TenantNotFoundException e) {
            throw new BusinessException(e);
        }
        warehouseSummaryService.summaryWarehouse(event.getCompanyId(), event.getItemWareHouseHistoryIds());
    }
}
*/
