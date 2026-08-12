package com.xdp.inv.job.model;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class JobExecutionLogTest {

    @Test
    void calculatesProgressWithoutRoundingProcessedData() {
        JobExecutionLog execution = JobExecutionLog.builder().build();

        execution.updateProgress(3L, 8L, "Đã xử lý batch 3/8");

        assertThat(execution.getProcessedRecords()).isEqualTo(3L);
        assertThat(execution.getEstimatedRecords()).isEqualTo(8L);
        assertThat(execution.getProgressPercent()).isEqualByComparingTo("37.50");
        assertThat(execution.getCurrentStep()).isEqualTo("Đã xử lý batch 3/8");
        assertThat(execution.getHeartbeatTime()).isNotNull();
    }
}
