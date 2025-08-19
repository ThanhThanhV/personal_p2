package com.xdp.inv.batch.core;

import com.xdp.inv.utils.ApplicationConstants;
import com.xdp.lib.exceptions.BusinessException;
import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Factory for creating and managing BatchImportProcessor instances.
 * Implements Factory pattern for processor creation.
 */
@Component
@Slf4j
public class BatchProcessorFactory {

    @Autowired
    private List<BatchImportProcessor<?, ?>> processors;

    private final Map<String, BatchImportProcessor<?, ?>> processorCache = new ConcurrentHashMap<>();

    @PostConstruct
    public void init() {
        processors.forEach(processor -> {
            processorCache.put(processor.getType(), processor);
        });
    }

    /**
     * Get processor by type
     */
    @SuppressWarnings("unchecked")
    public <T, R> BatchImportProcessor<T, R> getProcessor(String processorType) {
        if (processorType == null) {
            throw new BusinessException(ApplicationConstants.ValidationCode.batch_processor_type_required);
        }
        processorType = processorType.trim().toLowerCase();
        return (BatchImportProcessor<T, R>) processorCache.computeIfAbsent(processorType, type -> {
            return processors.stream()
                    .filter(processor -> type.equals(processor.getType()))
                    .findFirst()
                    .orElseThrow(() -> new BusinessException(ApplicationConstants.ValidationCode.batch_unsupported_processor_type));
        });
    }


    /**
     * Get all supported processor types
     */
    public List<String> getSupportedProcessorTypes() {
        return processors.stream()
                .map(BatchImportProcessor::getType)
                .toList();
    }

    /**
     * Check if processor type is supported
     */
    public boolean isProcessorTypeSupported(String processorType) {
        return processors.stream()
                .anyMatch(processor -> processorType.equals(processor.getType()));
    }

}