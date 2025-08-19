package com.xdp.inv.batch.dto;


import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ValidationResult {

    private boolean valid;
    private int totalValidated;
    private int validCount;
    private int invalidCount;
    @Builder.Default
    private List<ValidationError> errors = new ArrayList<>();

    private LocalDateTime startTime;
    private LocalDateTime endTime;
    private long validationTimeMs;
    private Long companyId;
    private String requester;
    private Map<String, Object> metadata;

    public void addError(String field, String message, int rowNumber) {
        ValidationError error = ValidationError.builder()
                .field(field)
                .message(message)
                .rowNumber(rowNumber)
                .timestamp(LocalDateTime.now())
                .build();

        this.errors.add(error);
        this.invalidCount++;
        this.valid = false;
    }

    public boolean isValid(){
        return errors.isEmpty();
    }

    /**
     * Tăng số item đã validate
     */
    public void incrementTotalValidated() {
        this.totalValidated++;
    }

    /**
     * Tăng số item hợp lệ
     */
    public void incrementValidCount() {
        this.validCount++;
    }

    /**
     * Tăng số item không hợp lệ
     */
    public void incrementInvalidCount() {
        this.invalidCount++;
    }

    /**
     * Kiểm tra có lỗi không
     */
    public boolean hasErrors() {
        return !errors.isEmpty();
    }

    /**
     * Lấy số lỗi
     */
    public int getErrorCount() {
        return errors.size();
    }

    /**
     * Lấy tất cả lỗi theo field
     */
    public Map<String, List<ValidationError>> getErrorsByField() {
        Map<String, List<ValidationError>> errorsByField = new ConcurrentHashMap<>();

        for (ValidationError error : errors) {
            errorsByField.computeIfAbsent(error.getField(), k -> new ArrayList<>()).add(error);
        }

        return errorsByField;
    }

    public Map<Integer, List<ValidationError>> getErrorsByRow() {
        Map<Integer, List<ValidationError>> errorsByRow = new ConcurrentHashMap<>();

        for (ValidationError error : errors) {
            errorsByRow.computeIfAbsent(error.getRowNumber(), k -> new ArrayList<>()).add(error);
        }

        return errorsByRow;
    }

    public double getValidRate() {
        if (totalValidated == 0) return 0.0;
        return (double) validCount / totalValidated * 100;
    }

    public double getInvalidRate() {
        if (totalValidated == 0) return 0.0;
        return (double) invalidCount / totalValidated * 100;
    }
    public void setEndTime() {
        this.endTime = LocalDateTime.now();
        calculateValidationTime();
    }

    public void calculateValidationTime() {
        if (startTime != null && endTime != null) {
            this.validationTimeMs = java.time.Duration.between(startTime, endTime).toMillis();
        }
    }

    public void addMetadata(String key, Object value) {
        this.metadata.put(key, value);
    }

    public Object getMetadata(String key) {
        return this.metadata.get(key);
    }


}
