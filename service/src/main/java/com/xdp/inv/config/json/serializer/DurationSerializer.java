package com.xdp.inv.config.json.serializer;

import com.fasterxml.jackson.core.JsonGenerator;
import com.fasterxml.jackson.databind.SerializerProvider;
import com.fasterxml.jackson.databind.ser.std.StdSerializer;

import java.io.IOException;
import java.time.Duration;

public class DurationSerializer extends StdSerializer<Duration> {

    public DurationSerializer() {
        super(Duration.class);
    }

    @Override
    public void serialize(
            Duration value,
            JsonGenerator gen,
            SerializerProvider provider
    ) throws IOException {

        if (value == null) {
            gen.writeNull();
            return;
        }

        long totalSeconds = value.getSeconds();
        boolean negative = totalSeconds < 0;

        totalSeconds = Math.abs(totalSeconds);

        long hours = totalSeconds / 3600;
        long minutes = (totalSeconds % 3600) / 60;
        long seconds = totalSeconds % 60;

        String formatted = seconds > 0
                ? String.format("%s%02d:%02d:%02d", negative ? "-" : "", hours, minutes, seconds)
                : String.format("%s%02d:%02d", negative ? "-" : "", hours, minutes);

        gen.writeString(formatted);
    }

}