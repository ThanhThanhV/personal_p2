package com.xdp.inv.handler.gr;

import com.xdp.inv.handler.AbstractHandler;
import com.xdp.inv.model.LotMaster;
import com.xdp.inv.utils.ApplicationConstants;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
public class GoodsReceiveHandler extends AbstractHandler {


    public String transaction = "GR-";

    @Override
    public String geType() {
        return transaction + ApplicationConstants.GR.PO.name();
    }

    @Override
    public void calculator(List<LotMaster> lots) {
        
    }


}
