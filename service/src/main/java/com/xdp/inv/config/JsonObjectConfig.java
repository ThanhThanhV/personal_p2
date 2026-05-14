package com.xdp.inv.config;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonSetter;
import com.fasterxml.jackson.annotation.Nulls;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.MapperFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.databind.module.SimpleModule;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.xdp.inv.config.json.deserializer.DurationDeserializer;
import com.xdp.inv.config.json.module.DurationModule;
import com.xdp.inv.config.json.serializer.DurationSerializer;
import io.vertx.core.json.jackson.DatabindCodec;
import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Duration;

@Slf4j
@Configuration
public class JsonObjectConfig {

    /**
     * ObjectMapper dùng chung toàn hệ thống.
     */
    @Bean
    @ConditionalOnMissingBean(ObjectMapper.class)
    public ObjectMapper objectMapper() {
        /*
         * Build ObjectMapper chuẩn cho production.
         */
        ObjectMapper objectMapper = JsonMapper.builder()
                /*
                 * Hỗ trợ:
                 * LocalDate
                 * LocalDateTime
                 * Instant
                 * ZonedDateTime
                 * ...
                 */
                .addModule(new JavaTimeModule())

                /*
                 * Module custom Duration.
                 */
                .addModule(new DurationModule())

                /*
                 * Không fail nếu response có field dư.
                 *
                 * Rất quan trọng cho microservice:
                 * Service A thêm field mới
                 * Service B cũ vẫn hoạt động.
                 */
                .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)

                /*
                 * Không serialize date thành timestamp.
                 *
                 * VD:
                 * 2026-05-11T10:00:00
                 *
                 * thay vì:
                 * 1746949200000
                 */
                .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)

                /*
                 * Không fail khi:
                 * boolean/int/long primitive nhận null.
                 *
                 * VD:
                 * {
                 *   "sync": null
                 * }
                 *
                 * => boolean sync = false
                 */
                .disable(DeserializationFeature.FAIL_ON_NULL_FOR_PRIMITIVES)

                /*
                 * Enum không phân biệt hoa thường.
                 *
                 * approved
                 * APPROVED
                 * Approved
                 *
                 * đều map được.
                 */
                .enable(MapperFeature.ACCEPT_CASE_INSENSITIVE_ENUMS)

                .build();

        /*
         * Ignore các field null khi serialize JSON.
         */
        /*
         * ===== Primitive null handling =====
         *
         * Nếu JSON:
         * {
         *   "sync": null
         * }
         *
         * => boolean sync = false
         *
         * Không gọi setter với primitive null.
         */
        objectMapper.configOverride(boolean.class)
                .setSetterInfo(
                        JsonSetter.Value.forValueNulls(Nulls.SKIP)
                );

        objectMapper.configOverride(int.class)
                .setSetterInfo(
                        JsonSetter.Value.forValueNulls(Nulls.SKIP)
                );

        objectMapper.configOverride(long.class)
                .setSetterInfo(
                        JsonSetter.Value.forValueNulls(Nulls.SKIP)
                );

        objectMapper.configOverride(double.class)
                .setSetterInfo(
                        JsonSetter.Value.forValueNulls(Nulls.SKIP)
                );

        objectMapper.configOverride(float.class)
                .setSetterInfo(
                        JsonSetter.Value.forValueNulls(Nulls.SKIP)
                );

        log.info("---> ObjectMapper initialized");

        return objectMapper;
    }

    /**
     * Đồng bộ ObjectMapper cho Vertx DatabindCodec.
     */
    @PostConstruct
    public void configureVertxCodec() {
        ObjectMapper mapper = DatabindCodec.mapper();

        /*
         * Java time module.
         */
        mapper.registerModule(new JavaTimeModule());

        /*
         * Duration module.
         */
        SimpleModule durationModule = new SimpleModule();
        durationModule.addSerializer(Duration.class, new DurationSerializer());
        durationModule.addDeserializer(Duration.class, new DurationDeserializer());

        mapper.registerModule(durationModule);

        /*
         * Không fail nếu JSON dư field.
         */
        mapper.disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES);
        /*
         * Không convert date thành timestamp.
         */
        mapper.disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
        /*
         * Không fail khi primitive nhận null.
         */
        mapper.disable(DeserializationFeature.FAIL_ON_NULL_FOR_PRIMITIVES);
        /*
         * Ignore null field.
         */
        mapper.setDefaultPropertyInclusion(JsonInclude.Include.NON_NULL);

        /*
         * Primitive null handling.
         */
        mapper.configOverride(boolean.class)
                .setSetterInfo(
                        JsonSetter.Value.forValueNulls(Nulls.SKIP)
                );

        mapper.configOverride(int.class)
                .setSetterInfo(
                        JsonSetter.Value.forValueNulls(Nulls.SKIP)
                );

        mapper.configOverride(long.class)
                .setSetterInfo(
                        JsonSetter.Value.forValueNulls(Nulls.SKIP)
                );

        mapper.configOverride(double.class)
                .setSetterInfo(
                        JsonSetter.Value.forValueNulls(Nulls.SKIP)
                );

        mapper.configOverride(float.class)
                .setSetterInfo(
                        JsonSetter.Value.forValueNulls(Nulls.SKIP)
                );

        log.info("---> Vertx DatabindCodec configured");
    }

}