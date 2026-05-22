package com.xdp.inv.config;

import lombok.AccessLevel;
import lombok.Getter;
import lombok.Setter;
import lombok.experimental.FieldDefaults;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.*;

@Getter
@Setter
// Khong dung @Component ---> Khi da co @EnableConfigurationProperties(ScmProperties.class) ở @SpringBootApplication
@ConfigurationProperties(prefix = "nspace")
@FieldDefaults(level = lombok.AccessLevel.PRIVATE)
public class ScmProperties {

    String gatewayPrefix;

    JobsConfig jobs = new JobsConfig();

    @Getter
    @Setter
    @FieldDefaults(level = AccessLevel.PRIVATE)
    public static class JobsConfig {
        JobConfig defaults = new JobConfig();
        Map<String, JobConfig> configs = new HashMap<>();
    }

    @Getter
    @Setter
    @FieldDefaults(level = AccessLevel.PRIVATE)
    public static class JobConfig {
        Boolean enabled;
        String cron;
        String timezone;
        List<Long> useCompanies;
        LockConfig lock;
        RetryConfig retry;
        JobLogConfig log;
        Map<String, Object> params;

        public boolean enabledValue() {
            return enabled == null || Boolean.TRUE.equals(enabled);
        }

        /**
         * Quy ước:
         * - useCompanies null / empty => chạy tất cả company
         * - có danh sách => chỉ chạy những company nằm trong danh sách
         */
        public boolean isUseCompany(Long companyId) {
            if (companyId == null || companyId <= 0) {
                return false;
            }
            if (useCompanies == null || useCompanies.isEmpty()) {
                return true;
            }
            return useCompanies.contains(companyId);
        }

        public String getParamAsString(String key, String defaultValue) {
            if (params == null || !params.containsKey(key)) {
                return defaultValue;
            }
            Object value = params.get(key);
            return value == null ? defaultValue : String.valueOf(value);
        }

        public Integer getParamAsInteger(String key, Integer defaultValue) {
            if (params == null || !params.containsKey(key)) {
                return defaultValue;
            }
            Object value = params.get(key);
            if (value == null) {
                return defaultValue;
            }
            try {
                return Integer.parseInt(String.valueOf(value));
            } catch (Exception e) {
                return defaultValue;
            }
        }

        public static JobConfig merge(JobConfig defaults, JobConfig override) {
            JobConfig result = new JobConfig();

            JobConfig base = defaults == null ? new JobConfig() : defaults;
            JobConfig over = override == null ? new JobConfig() : override;

            result.enabled = over.enabled != null ? over.enabled : nvl(base.enabled, true);
            result.cron = over.cron != null ? over.cron : base.cron;
            result.timezone = over.timezone != null ? over.timezone : nvl(base.timezone, "Asia/Ho_Chi_Minh");

            result.useCompanies = over.useCompanies != null
                    ? new ArrayList<>(over.useCompanies)
                    : new ArrayList<>(nvl(base.useCompanies, Collections.emptyList()));

            result.lock = LockConfig.merge(base.lock, over.lock);
            result.retry = RetryConfig.merge(base.retry, over.retry);
            result.log = JobLogConfig.merge(base.log, over.log);

            result.params = new HashMap<>();
            if (base.params != null) {
                result.params.putAll(base.params);
            }
            if (over.params != null) {
                result.params.putAll(over.params);
            }

            return result;
        }
    }

    @Getter
    @Setter
    @FieldDefaults(level = AccessLevel.PRIVATE)
    public static class LockConfig {
        Long waitTimeSeconds;
        Long leaseTimeSeconds;
        Integer retryAttempts;
        Long retryDelayMs;

        public static LockConfig merge(LockConfig defaults, LockConfig override) {
            LockConfig result = new LockConfig();

            result.waitTimeSeconds = getValue(
                    defaults == null ? null : defaults.waitTimeSeconds,
                    override == null ? null : override.waitTimeSeconds,
                    0L
            );

            result.leaseTimeSeconds = getValue(
                    defaults == null ? null : defaults.leaseTimeSeconds,
                    override == null ? null : override.leaseTimeSeconds,
                    1800L
            );

            result.retryAttempts = getValue(
                    defaults == null ? null : defaults.retryAttempts,
                    override == null ? null : override.retryAttempts,
                    1
            );

            result.retryDelayMs = getValue(
                    defaults == null ? null : defaults.retryDelayMs,
                    override == null ? null : override.retryDelayMs,
                    2000L
            );

            return result;
        }
    }

    @Getter
    @Setter
    @FieldDefaults(level = AccessLevel.PRIVATE)
    public static class RetryConfig {
        Boolean enabled;
        Integer maxAttempts;
        Long delayMs;

        public boolean enabledValue() {
            return Boolean.TRUE.equals(enabled);
        }

        public static RetryConfig merge(RetryConfig defaults, RetryConfig override) {
            RetryConfig result = new RetryConfig();

            result.enabled = getValue(
                    defaults == null ? null : defaults.enabled,
                    override == null ? null : override.enabled,
                    false
            );

            result.maxAttempts = getValue(
                    defaults == null ? null : defaults.maxAttempts,
                    override == null ? null : override.maxAttempts,
                    1
            );

            result.delayMs = getValue(
                    defaults == null ? null : defaults.delayMs,
                    override == null ? null : override.delayMs,
                    0L
            );

            return result;
        }
    }

    @Getter
    @Setter
    @FieldDefaults(level = AccessLevel.PRIVATE)
    public static class JobLogConfig {
        Integer retentionDays;

        public static JobLogConfig merge(JobLogConfig defaults, JobLogConfig override) {
            JobLogConfig result = new JobLogConfig();

            result.retentionDays = getValue(
                    defaults == null ? null : defaults.retentionDays,
                    override == null ? null : override.retentionDays,
                    90
            );

            return result;
        }
    }

    public JobConfig getJob(String jobCode) {
        if (jobCode == null || jobs == null) {
            return null;
        }

        JobConfig override = null;
        if (jobs.configs != null) {
            override = jobs.configs.get(jobCode);
            if (override == null) {
                override = jobs.configs.get(jobCode.toLowerCase());
            }
            if (override == null) {
                override = jobs.configs.get(jobCode.toUpperCase());
            }
        }

        if (override == null && (jobs.defaults == null)) {
            return null;
        }

        return JobConfig.merge(jobs.defaults, override);
    }

    public Map<String, JobConfig> getMergedJobConfigs() {
        Map<String, JobConfig> result = new HashMap<>();

        if (jobs == null || jobs.configs == null) {
            return result;
        }

        jobs.configs.forEach((jobCode, config) ->
                result.put(jobCode, JobConfig.merge(jobs.defaults, config))
        );

        return result;
    }

    private static <T> T nvl(T value, T defaultValue) {
        return value != null ? value : defaultValue;
    }

    private static <T> T getValue(T defaults, T override, T fallback) {
        if (override != null) {
            return override;
        }
        if (defaults != null) {
            return defaults;
        }
        return fallback;
    }

}