package com.xdp.inv.handler.gi;

import com.xdp.inv.handler.AbstractHandler;
import com.xdp.inv.model.LotMaster;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * GI - Goods Issues : xuất hàng
 * Xuất hàng -> tính toán lại số lượng hàng theo đơn vị tính trên từng warehouse (ItemWarehouse)
 */
@Component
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
