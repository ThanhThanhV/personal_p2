package com.xdp.inv.config;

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
    public void serialize(Duration value, JsonGenerator gen, SerializerProvider provider) throws IOException {
        long hours = value.toHours();
        long minutes = value.toMinutesPart();
        String formatted = String.format("%02d:%02d", hours, minutes);
        gen.writeString(formatted);

    }

//    module.addSerializer(Duration.class, new StdSerializer<Duration>(Duration.class) {
//        @Override
//        public void serialize(Duration duration, JsonGenerator gen, SerializerProvider provider) throws IOException {
//            long hours = duration.toHours();
//            long minutes = duration.toMinutesPart();
//            String formatted = String.format("%02d:%02d", hours, minutes);
//            gen.writeString(formatted);
//        }
//    });
//
//    // Deserializer từ HH:mm thành Duration
//        module.addDeserializer(Duration.class, new StdDeserializer<Duration>(Duration.class) {
//        @Override
//        public Duration deserialize(JsonParser p, DeserializationContext ctxt) throws IOException {
//            String value = p.getText(); // Lấy chuỗi HH:mm
//            String[] parts = value.split(":");
//            long hours = Long.parseLong(parts[0]);
//            long minutes = Long.parseLong(parts[1]);
//            return Duration.ofHours(hours).plusMinutes(minutes);
//        }
//    });
}
