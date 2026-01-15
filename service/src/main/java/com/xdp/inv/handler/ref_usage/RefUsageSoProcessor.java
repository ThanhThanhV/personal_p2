package com.xdp.inv.handler.ref_usage;

import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_so.sdk.api.SharedRefUsageSoAPI;
import com.xdp.scm_so.sdk.dto.RefUsageSoDTO;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
public class RefUsageSoProcessor implements RefUsageProcessor<RefUsageSoDTO> {

    @Autowired
    private SharedRefUsageSoAPI sharedRefUsageSoAPI;

    @Override
    public void save(RequestContext context, List<RefUsageSoDTO> refUsages) {
        sharedRefUsageSoAPI.processSaveOther(context, refUsages);
    }

    @Override
    public void cancel(RequestContext context, List<RefUsageSoDTO> refUsages) {
        sharedRefUsageSoAPI.processCancelOther(context, refUsages);
    }

}
