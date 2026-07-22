package com.xdp.inv.wms.pipeline;

/**
 * Pipeline Pattern / Interceptor Interface: Represents a single unit of work in WMS workflows.
 */
public interface WmsPipelineStep<T extends WmsPipelineContext> {
    void execute(T context);
    default int getOrder() {
        return 0;
    }
}
