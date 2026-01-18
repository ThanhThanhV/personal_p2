package com.xdp.inv.handler.ref_usage;

import com.xdp.lib.dto.RequestContext;

import java.util.List;

public interface RefUsageProcessor<H> {

    void save(RequestContext context, List<H> refUsages);

    void cancel(RequestContext context, List<H> refUsages);

}
