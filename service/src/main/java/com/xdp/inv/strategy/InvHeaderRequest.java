package com.xdp.inv.strategy;

import com.xdp.inv.model.InvHeader;
import com.xdp.inv.model.LotMaster;

import java.util.List;

public record InvHeaderRequest(InvHeader invHeader, List<LotMaster> lotMasters) {
}
