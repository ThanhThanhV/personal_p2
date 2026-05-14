package com.xdp.inv.config.json.deserializer;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.DeserializationContext;
import com.fasterxml.jackson.databind.deser.std.StdDeserializer;

import java.io.IOException;
import java.time.Duration;

public class DurationDeserializer extends StdDeserializer<Duration> {

    public DurationDeserializer() {
        super(Duration.class);
    }

    @Override
    public Duration deserialize(
            JsonParser p,
            DeserializationContext ctxt
    ) throws IOException {

        String value = p.getText();

        if (value == null || value.isBlank()) {
            return null;
        }

        value = value.trim();

        try {
            if (value.startsWith("PT") || value.startsWith("-PT")) {
                return Duration.parse(value);
            }

            boolean negative = value.startsWith("-");
            if (negative) {
                value = value.substring(1);
            }

            String[] parts = value.split(":");

            if (parts.length < 2 || parts.length > 3) {
                throw new IllegalArgumentException("Expected HH:mm or HH:mm:ss");
            }

            long hours = Long.parseLong(parts[0]);
            long minutes = Long.parseLong(parts[1]);
            long seconds = parts.length == 3
                    ? Long.parseLong(parts[2])
                    : 0;

            Duration duration = Duration.ofHours(hours)
                    .plusMinutes(minutes)
                    .plusSeconds(seconds);

            return negative ? duration.negated() : duration;

        } catch (Exception e) {
            throw new IOException(
                    "Cannot deserialize '" + value + "' to Duration. Expected HH:mm, HH:mm:ss or ISO-8601 like PT1H30M",
                    e
            );
        }
    }

}