package com.xdp.inv.handler.transaction.gi;

import com.xdp.inv.handler.transaction.BusinessHandler;
import com.xdp.inv.repository.InvTransactionRepo;
import com.xdp.inv.repository.LotMasterRepo;
import com.xdp.inv.repository.LotTransactionRepo;
import com.xdp.inv.repository.custom.InvHeaderCustomRepo;
import com.xdp.inv.repository.custom.InvTransactionCustomRepo;
import com.xdp.inv.repository.custom.LotTransactionCustomRepo;
import com.xdp.inv.service.ItemSiteService;
import com.xdp.inv.service.ItemWarehouseService;
import com.xdp.inv.service.LotTransactionService;
import com.xdp.inv.service.WarehouseService;
import com.xdp.lib.tenant.TenantManager;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import lombok.AccessLevel;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Component;

import javax.sql.DataSource;
import java.util.List;

@Slf4j
@Component
@FieldDefaults(level = AccessLevel.PRIVATE)
public class GITransactionHandler extends BaseGITransactionHandler {

    final GITransactionBusiness business;

    @Autowired
    public GITransactionHandler(
            TenantManager tenantManager,
            @Lazy GITransactionBusiness business,
            InvHeaderCustomRepo invHeaderCustomRepo,
            LotTransactionCustomRepo lotTransactionCustomRepo,
            InvTransactionRepo invTransactionRepo,
            InvTransactionCustomRepo invTransactionCustomRepo,
            LotMasterRepo lotMasterRepo,
            LotTransactionService lotTransactionService,
            ItemWarehouseService itemWarehouseService,
            ItemSiteService itemSiteService,
            WarehouseService warehouseService,
            DataSource dataSource
    ) {
        super(tenantManager, invHeaderCustomRepo, lotTransactionCustomRepo, invTransactionRepo, invTransactionCustomRepo,
                lotMasterRepo, lotTransactionService, itemWarehouseService, itemSiteService, warehouseService, dataSource);
        this.business = business;
    }

    @Override
    public List<String> getTypes() {
        return List.of("GI-*");
    }

    @Override
    protected BusinessHandler<InvTransactionDTO> getBusinessHandler() {
        return business;
    }

}