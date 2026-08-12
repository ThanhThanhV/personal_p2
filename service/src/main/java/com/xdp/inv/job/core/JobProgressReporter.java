package com.xdp.inv.job.core;

@FunctionalInterface
public interface JobProgressReporter {
    JobProgressReporter NO_OP = (processed, estimated, step) -> { };

    void update(long processed, long estimated, String step);
}
