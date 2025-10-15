package com.xdp.inv.handler.gr;

import com.xdp.inv.handler.AbstractHandler;
import com.xdp.inv.model.LotMaster;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * GR -  Goods Receive  : Nhập hàng
 * Nhập hàng  - tính toán lại số lượng hàng theo đơn vị tính trên từng warehouse (ItemWarehouse)
 *            - tính toán lại giá của item trên ItemSite theo pricing method (AVG, FIFO, LIFO , FEFO)
 *            - AVG tính giá trung bình
 */

@Component
public class GoodsReceiveHandler extends AbstractHandler {


    public String transaction = "GR";

    @Override
    public String geType() {
        return transaction;
    }

    @Override
    public void calculator(List<LotMaster> lots) {

    }


}
