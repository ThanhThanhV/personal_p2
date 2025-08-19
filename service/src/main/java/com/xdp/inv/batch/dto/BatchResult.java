package com.xdp.inv.batch.dto;


import com.xdp.inv.dto.RequestContext;
import com.xdp.lib.utils.SnowflakeId;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/**
 * Kết quả của batch processing operation
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class BatchResult<T> {

    /**
     * Trạng thái thành công hay thất bại
     */
    private boolean success;

    /**
     * Thông báo kết quả
     */
    private String message;

    /**
     * ID của batch
     */
    private Long batchId;

    /**
     * Dữ liệu đã được xử lý
     */
    private List<T> processedData;

    /**
     * Tổng số item đã xử lý
     */
    private int totalProcessed;

    /**
     * Số item xử lý thành công
     */
    private int successCount;

    /**
     * Số item xử lý thất bại
     */
    private int errorCount;

    /**
     * Thời gian bắt đầu xử lý
     */
    private LocalDateTime startTime;

    /**
     * Thời gian kết thúc xử lý
     */
    private LocalDateTime endTime;

    /**
     * Thời gian xử lý (milliseconds)
     */
    private long processingTimeMs;

    /**
     * Company ID của tenant
     */
    private Long companyId;

    /**
     * User thực hiện batch operation
     */
    private String requester;

    /**
     * Metadata bổ sung
     */
    private Map<String, Object> metadata;

    public static BatchResult of(RequestContext context, Exception e) {
        return BatchResult.builder()
                .success(false)
                .message("Error processing file: " + e.getMessage())
                .batchId(SnowflakeId.getInstance().nextId())
                .companyId(context.getCompanyId())
                .requester(context.getRequester())
                .startTime(LocalDateTime.now())
                .endTime(LocalDateTime.now())
                .build();
    }


    /**
     * Tính toán thời gian xử lý
     */
    public void calculateProcessingTime() {
        if (startTime != null && endTime != null) {
            this.processingTimeMs = java.time.Duration.between(startTime, endTime).toMillis();
        }
    }

    /**
     * Set thời gian bắt đầu
     */
    public void setStartTime() {
        this.startTime = LocalDateTime.now();
    }

    /**
     * Set thời gian kết thúc
     */
    public void setEndTime() {
        this.endTime = LocalDateTime.now();
        calculateProcessingTime();
    }

    /**
     * Kiểm tra batch có đang chạy không
     */
    public boolean isRunning() {
        return startTime != null && endTime == null;
    }

    /**
     * Kiểm tra batch đã hoàn thành chưa
     */
    public boolean isCompleted() {
        return startTime != null && endTime != null;
    }

    /**
     * Tính tỷ lệ thành công
     */
    public double getSuccessRate() {
        if (totalProcessed == 0) return 0.0;
        return (double) successCount / totalProcessed * 100;
    }

    /**
     * Tính tỷ lệ lỗi
     */
    public double getErrorRate() {
        if (totalProcessed == 0) return 0.0;
        return (double) errorCount / totalProcessed * 100;
    }
}
