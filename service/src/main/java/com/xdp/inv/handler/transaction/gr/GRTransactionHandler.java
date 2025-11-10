package com.xdp.inv.handler.transaction.gr;

import com.xdp.inv.handler.transaction.BusinessHandler;
import com.xdp.inv.model.InvHeader;
import com.xdp.inv.repository.InvAccountingRepo;
import com.xdp.inv.repository.InvTransactionRepo;
import com.xdp.inv.repository.custom.InvHeaderCustomRepo;
import com.xdp.inv.service.WarehouseService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.tenant.TenantManager;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import javax.sql.DataSource;
import java.util.List;

@Slf4j
@Component
public class GRTransactionHandler extends BaseGRTransactionHandler {

    @Autowired
    public GRTransactionHandler(
            TenantManager tenantManager,
            InvHeaderCustomRepo invHeaderCustomRepo,
            InvTransactionRepo invTransactionRepo,
            InvAccountingRepo invAccountingRepo,
            WarehouseService warehouseService,
            DataSource dataSource
    ) {
        super(tenantManager, invHeaderCustomRepo, invTransactionRepo, invAccountingRepo, warehouseService, dataSource);
    }

    public String generateCode(RequestContext context, InvHeader entity) {
        return super.generateCode(context, entity);
    }

    @Override
    public List<String> getTypes() {
        return List.of("GR-*");
    }

    @Override
    protected BusinessHandler<InvTransactionDTO> getBusinessHandler() {
        return new GRTransactionBusiness(this);
    }

}