package com.xdp.inv.utils;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Pattern processor for code generation
 * Handles pattern validation and replacement with pure functions
 */
@Component
@Slf4j
public class PatternUtils {
    
    // Pattern for placeholders like {YYYY}, {SEQ}, {TYPE}, etc.
    private static final Pattern PLACEHOLDER_PATTERN = Pattern.compile("\\{([A-Z0-9_]+)\\}");
    
    // Required placeholder for sequence
    private static final String SEQ_PLACEHOLDER = "{SEQ}";
    
    /**
     * Process pattern with sequence and parameters
     * This is the main method for code generation
     */
    public String processPattern(String pattern, long sequence, Map<String, String> params, Integer minSeqLength) {
        if (pattern == null || pattern.trim().isEmpty()) {
            throw new IllegalArgumentException("Pattern cannot be null or empty");
        }
        
        LocalDateTime now = LocalDateTime.now();
        String processedPattern = pattern;
        
        // Replace date/time placeholders
        processedPattern = processedPattern
                .replace("{YYYY}", String.format("%04d", now.getYear()))
                .replace("{YY}", String.format("%02d", now.getYear() % 100))
                .replace("{MM}", String.format("%02d", now.getMonthValue()))
                .replace("{DD}", String.format("%02d", now.getDayOfMonth()))
                .replace("{HH}", String.format("%02d", now.getHour()))
                .replace("{MI}", String.format("%02d", now.getMinute()))
                .replace("{SS}", String.format("%02d", now.getSecond()));
        
        // Replace sequence placeholder
        String sequenceStr = formatSequence(sequence, minSeqLength);
        processedPattern = processedPattern.replace(SEQ_PLACEHOLDER, sequenceStr);
        
        // Replace custom parameters
        if (params != null) {
            for (Map.Entry<String, String> entry : params.entrySet()) {
                if (entry.getValue() != null) {
                    String placeholder = "{" + entry.getKey().toUpperCase() + "}";
                    processedPattern = processedPattern.replace(placeholder, entry.getValue());
                }
            }
        }
        
        log.debug("Processed pattern: {} -> {} with sequence: {}", pattern, processedPattern, sequence);
        return processedPattern;
    }
    
    /**
     * Format sequence number with padding
     */
    private String formatSequence(long sequence, Integer minSeqLength) {
        if (minSeqLength == null || minSeqLength <= 0) {
            return String.valueOf(sequence);
        }
        
        String formatString = String.format("%%0%dd", minSeqLength);
        return String.format(formatString, sequence);
    }
    
    /**
     * Validate pattern format
     */
    public boolean validatePattern(String pattern) {
        if (pattern == null || pattern.trim().isEmpty()) {
            return false;
        }
        
        // Check if pattern contains sequence placeholder
        if (!pattern.contains(SEQ_PLACEHOLDER)) {
            log.warn("Pattern missing sequence placeholder {SEQ}: {}", pattern);
            return false;
        }
        
        // Check for invalid characters
        if (pattern.matches(".*[<>:\"/\\\\|?*].*")) {
            log.warn("Pattern contains invalid characters: {}", pattern);
            return false;
        }
        
        // Validate all placeholders are properly formatted
        Matcher matcher = PLACEHOLDER_PATTERN.matcher(pattern);
        while (matcher.find()) {
            String placeholder = matcher.group(1);
            if (!isValidPlaceholder(placeholder)) {
                log.warn("Invalid placeholder found: {{{}}}", placeholder);
                return false;
            }
        }
        
        return true;
    }
    
    /**
     * Extract all placeholders from pattern
     */
    public Set<String> extractPlaceholders(String pattern) {
        Set<String> placeholders = new HashSet<>();
        
        if (pattern != null) {
            Matcher matcher = PLACEHOLDER_PATTERN.matcher(pattern);
            while (matcher.find()) {
                placeholders.add(matcher.group(1));
            }
        }
        
        return placeholders;
    }
    
    /**
     * Check if all required placeholders are provided in parameters
     */
    public boolean areAllPlaceholdersSatisfied(String pattern, Map<String, String> params) {
        Set<String> placeholders = extractPlaceholders(pattern);
        
        for (String placeholder : placeholders) {
            // Skip built-in placeholders
            if (isBuiltInPlaceholder(placeholder)) {
                continue;
            }
            
            // Check if custom placeholder is provided
            if (params == null || !params.containsKey(placeholder)) {
                log.warn("Missing parameter for placeholder: {{{}}}", placeholder);
                return false;
            }
        }
        
        return true;
    }
    
    /**
     * Check if placeholder is valid
     */
    private boolean isValidPlaceholder(String placeholder) {
        // Built-in placeholders
        if (isBuiltInPlaceholder(placeholder)) {
            return true;
        }
        
        // Custom placeholders should be alphanumeric with underscores
        return placeholder.matches("[A-Z0-9_]+");
    }
    
    /**
     * Check if placeholder is built-in (handled automatically)
     */
    private boolean isBuiltInPlaceholder(String placeholder) {
        return placeholder.equals("YYYY") || placeholder.equals("YY") || 
               placeholder.equals("MM") || placeholder.equals("DD") ||
               placeholder.equals("HH") || placeholder.equals("MI") || 
               placeholder.equals("SS") || placeholder.equals("SEQ");
    }
    
    /**
     * Generate example code for pattern preview
     */
    public String generateExample(String pattern, Map<String, String> params) {
        if (!validatePattern(pattern)) {
            return "Invalid pattern";
        }
        
        try {
            return processPattern(pattern, 1L, params, 3);
        } catch (Exception e) {
            log.warn("Failed to generate example for pattern: {}", pattern, e);
            return "Error generating example";
        }
    }
    
    /**
     * Get pattern complexity score (for performance optimization)
     */
    public int getPatternComplexity(String pattern) {
        if (pattern == null) {
            return 0;
        }
        
        int complexity = 0;
        
        // Base complexity
        complexity += pattern.length() / 10;
        
        // Placeholder complexity
        Set<String> placeholders = extractPlaceholders(pattern);
        complexity += placeholders.size() * 2;
        
        // Date/time placeholders add complexity
        for (String placeholder : placeholders) {
            if (placeholder.matches("(YYYY|YY|MM|DD|HH|MI|SS)")) {
                complexity += 1;
            }
        }
        
        return complexity;
    }
}
