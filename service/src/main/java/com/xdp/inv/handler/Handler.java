package com.xdp.inv.handler;

import com.xdp.inv.model.LotMaster;

import java.util.List;

public interface Handler {
    String geType();

    void calculator(List<LotMaster> lots);
}
