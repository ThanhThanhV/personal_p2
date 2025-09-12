package com.xdp.inv.handler.gi;

import com.xdp.inv.handler.AbstractHandler;
import com.xdp.inv.model.LotMaster;

import java.util.List;

public class GoodsIssuesHandler extends AbstractHandler {

    public String transaction = "GI";

    @Override
    public String geType() {
        return transaction;
    }

    @Override
    public void calculator(List<LotMaster> lots) {

    }

}
