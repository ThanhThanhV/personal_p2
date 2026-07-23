package com.xdp.inv.wms.pipeline;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.Comparator;
import java.util.List;
import java.util.stream.Collectors;

/**
 * Pipeline Pattern Executor: Coordinates the Goods Receipt (GR) multi-layer pipeline steps.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class GRPipelineExecutor {

    private final List<GRPipelineStep> grSteps;

    public void executePipeline(WmsPipelineContext context) {
        log.info("Executing GR Pipeline for header: {}", context.getHeaderDTO().getCode());
        List<GRPipelineStep> sortedSteps = grSteps.stream()
                .sorted(Comparator.comparingInt(WmsPipelineStep::getOrder))
                .toList();

        for (GRPipelineStep step : sortedSteps) {
            log.debug("Executing GR Pipeline Step: {}", step.getClass().getSimpleName());
            step.execute(context);
        }
    }
}
