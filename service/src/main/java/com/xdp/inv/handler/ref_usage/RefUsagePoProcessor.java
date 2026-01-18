package com.xdp.inv.handler.ref_usage;

import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_po.sdk.api.SharedRefUsagePoAPI;
import com.xdp.scm_po.sdk.dto.RefUsagePoDTO;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
public class RefUsagePoProcessor implements RefUsageProcessor<RefUsagePoDTO> {

    @Autowired
    private SharedRefUsagePoAPI sharedRefUsagePoAPI;

    @Override
    public void save(RequestContext context, List<RefUsagePoDTO> refUsages) {
        sharedRefUsagePoAPI.processSaveOther(context, refUsages);
    }

    @Override
    public void cancel(RequestContext context, List<RefUsagePoDTO> refUsages) {
        sharedRefUsagePoAPI.processCancelOther(context, refUsages);
    }

}
