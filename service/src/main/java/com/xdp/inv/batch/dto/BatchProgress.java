package com.xdp.inv.batch.dto;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;
import java.time.Duration;
import java.time.LocalDateTime;

@Data
@AllArgsConstructor
@NoArgsConstructor
public class BatchProgress implements Serializable {
    private String batchId;
    private String status;
    private LocalDateTime startTime;
    private LocalDateTime endTime;
    private int totalProcessed;
    private int currentStep;
    private String currentStepName;
    private Long companyId;
    private String requester;

    public BatchProgress(String batchId) {
        this.batchId = batchId;
    }

    public long getDurationMs() {
        if (startTime != null && endTime != null) {
            return Duration.between(startTime, endTime).toMillis();
        }
        return 0;
    }
}
