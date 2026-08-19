package com.xdp.inv.report_v2.service;

import com.xdp.inv.report_v2.dto.InventoryMovementV2Filter;
import com.xdp.inv.report_v2.dto.InventoryResponseV2;
import com.xdp.lib.dto.RequestContext;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
@RequiredArgsConstructor
@Slf4j
public class ReportV2Service {

    public List<InventoryResponseV2> getReportMovementByWarehouse(RequestContext context,
                                                                  InventoryMovementV2Filter filter){
        return null;
    }
}
