package com.xdp.inv.strategy.inv_header;

import com.xdp.inv.model.InvHeader;
import com.xdp.inv.model.LotHistory;
import com.xdp.inv.model.LotMaster;

import java.util.List;

public record InvHeaderRecord(
        InvHeader invHeader,
        List<LotMaster> lotMasters,
        List<LotHistory> lotHistories
) {
}
