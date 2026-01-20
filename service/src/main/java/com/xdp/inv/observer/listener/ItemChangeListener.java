package com.xdp.inv.observer.listener;

import com.xdp.inv.dto.response.ItemSuggestResponse;
import com.xdp.inv.model.Item;
import com.xdp.inv.observer.event.ItemChangeEvent;
import com.xdp.inv.repository.ItemRepo;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.service.SyncCouchDB;
import com.xdp.lib.tenant.TenantManager;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

@Service
public class ItemChangeListener {

    @Autowired
    private ItemRepo itemRepo;
    @Autowired
    private SyncCouchDB syncCouchDB;
    @Autowired
    private TenantManager tenantManager;

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    @Async
    public void syncCouchDB(ItemChangeEvent event) {
        Item item = event.getItem();
        try {
            tenantManager.setCurrentTenant(String.valueOf(item.getCompanyId()));
            itemRepo.getByIdForSyncCouchDB(item.getId()).ifPresent(itemSuggestResponse -> syncCouchDB.save(itemSuggestResponse, Item.class.getSimpleName()));
        } catch (Exception e) {
            throw new BusinessException(e);
        }

    }
}
