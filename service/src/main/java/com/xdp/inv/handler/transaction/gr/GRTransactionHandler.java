package com.xdp.inv.handler.transaction.gr;

import com.xdp.inv.handler.transaction.BaseTransactionHandler;
import com.xdp.inv.handler.transaction.BusinessHandler;
import com.xdp.inv.model.InvHeader;
import com.xdp.inv.repository.InvAccountingRepo;
import com.xdp.inv.repository.InvHeaderRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.tenant.TenantManager;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.util.List;

@Slf4j
@Component
public class GRTransactionHandler extends BaseTransactionHandler<InvTransactionDTO> {

    final InvHeaderRepo invHeaderRepo;
    final InvAccountingRepo invAccountingRepo;

    @Autowired
    public GRTransactionHandler(
            TenantManager tenantManager,
            InvHeaderRepo invHeaderRepo,
            InvAccountingRepo invAccountingRepo
    ) {
        super(tenantManager);
        this.invHeaderRepo = invHeaderRepo;
        this.invAccountingRepo = invAccountingRepo;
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