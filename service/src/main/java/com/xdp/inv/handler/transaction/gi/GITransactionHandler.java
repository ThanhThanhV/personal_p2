package com.xdp.inv.handler.transaction.gi;

import com.xdp.inv.handler.transaction.BusinessHandler;
import com.xdp.lib.utils.StaticContextAccessor;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.util.List;

@Slf4j
@Component
public class GITransactionHandler extends BaseGITransactionHandler {



    @Override
    public List<String> getTypes() {
        return List.of("GI-*");
    }

    @Override
    protected BusinessHandler<InvTransactionDTO> getBusinessHandler() {
        return StaticContextAccessor.getBean(GITransactionBusiness.class);
    }

}