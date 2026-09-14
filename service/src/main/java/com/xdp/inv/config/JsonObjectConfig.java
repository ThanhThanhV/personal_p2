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
import com.xdp.inv.config.json.deserializer.NormalizedStringDeserializer;
import com.xdp.inv.config.json.module.DurationModule;
import com.xdp.inv.config.json.serializer.DurationSerializer;
import io.vertx.core.json.jackson.DatabindCodec;
import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Duration;
import java.util.TimeZone;

@Slf4j
@Configuration
public class JsonObjectConfig {

    /**
     * ObjectMapper dùng chung toàn hệ thống.
     */
    @Bean
    @ConditionalOnMissingBean(ObjectMapper.class)
    public ObjectMapper objectMapper() {
        ObjectMapper objectMapper = JsonMapper.builder()
                /*
                 * Java Time:
                 * Instant, LocalDate, LocalDateTime, ZonedDateTime ...
                 */
                .addModule(new JavaTimeModule())
                /*
                 * Custom Duration module.
                 */
                .addModule(new DurationModule())
                /*
                 * Chuẩn hóa toàn bộ String nhận từ JSON trước khi map vào DTO.
                 */
                .addModule(inputStringModule())
                /*
                 * Ignore field dư từ service khác.
                 */
                .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
                /*
                 * Serialize date thành ISO 8601 string.
                 * VD: 2026-05-14T10:00:00Z  thay vì  1747210800000
                 */
                .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
                /*
                 * Primitive nhận null không throw exception.
                 * boolean -> false, int -> 0, long -> 0 ...
                 */
                .disable(DeserializationFeature.FAIL_ON_NULL_FOR_PRIMITIVES)
                /*
                 * Enum không phân biệt hoa thường.
                 * Dùng builder để tránh deprecated warning trong Jackson 2.19+
                 */
                .enable(MapperFeature.ACCEPT_CASE_INSENSITIVE_ENUMS)
                /*
                 * Fix Instant bị +7h khi serialize.
                 * Luôn dùng Asia/Ho_Chi_Minh, frontend tự convert sang timezone hiển thị.
                 */
                .defaultTimeZone(TimeZone.getTimeZone("Asia/Ho_Chi_Minh"))

                .build();

        /*
         * Ignore null khi serialize response.
         */
        objectMapper.setDefaultPropertyInclusion(JsonInclude.Include.NON_NULL);
        /*
         * ===== Primitive null handling (Spring Boot 4.x / Jackson 2.19+) =====
         *
         * Khi JSON truyền null cho primitive field:
         * {
         *   "sync": null,
         *   "count": null
         * }
         *
         * => bỏ qua, giữ nguyên default value (false / 0)
         * thay vì throw exception.
         */
        objectMapper.setDefaultSetterInfo(
                JsonSetter.Value.forValueNulls(Nulls.SKIP, Nulls.SKIP)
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
         * Java Time.
         */
        mapper.registerModule(new JavaTimeModule());
        /*
         * Duration module.
         */
        SimpleModule durationModule = new SimpleModule();

        durationModule.addSerializer(Duration.class, new DurationSerializer());
        durationModule.addDeserializer(Duration.class, new DurationDeserializer());

        mapper.registerModule(durationModule);
        mapper.registerModule(inputStringModule());

        /*
         * Ignore unknown fields.
         */
        mapper.disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES);
        /*
         * Serialize date thành ISO 8601 string.
         */
        mapper.disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
        /*
         * Primitive nhận null không throw exception.
         */
        mapper.disable(DeserializationFeature.FAIL_ON_NULL_FOR_PRIMITIVES);
        /*
         * Enum ignore case — Jackson 2.19+ dùng setConfig thay vì mapper.enable()
         */
        mapper.setConfig(
                mapper.getDeserializationConfig()
                        .with(MapperFeature.ACCEPT_CASE_INSENSITIVE_ENUMS)
        );
        /*
         * Fix Instant bị +7h — luôn dùng Asia/Ho_Chi_Minh.
         */
        mapper.setTimeZone(TimeZone.getTimeZone("Asia/Ho_Chi_Minh"));
        /*
         * Ignore null response field.
         */
        mapper.setDefaultPropertyInclusion(JsonInclude.Include.NON_NULL);
        /*
         * Primitive null handling (Spring Boot 4.x / Jackson 2.19+).
         */
        mapper.setDefaultSetterInfo(
                JsonSetter.Value.forValueNulls(Nulls.SKIP, Nulls.SKIP)
        );

        log.info("---> Vertx DatabindCodec configured");
    }

    private SimpleModule inputStringModule() {
        SimpleModule module = new SimpleModule("input-string-normalization");
        module.addDeserializer(String.class, new NormalizedStringDeserializer());
        return module;
    }

}
