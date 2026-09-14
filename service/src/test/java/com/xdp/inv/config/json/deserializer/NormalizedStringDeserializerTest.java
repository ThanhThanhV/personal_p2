package com.xdp.inv.config.json.deserializer;

import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.databind.module.SimpleModule;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class NormalizedStringDeserializerTest {

    private final JsonMapper mapper = JsonMapper.builder()
            .addModule(new SimpleModule()
                    .addDeserializer(String.class, new NormalizedStringDeserializer()))
            .build();

    @Test
    void normalizesSpacesAndHtmlSpaceEntitiesWithoutRemovingValidPunctuation() throws Exception {
        Payload payload = mapper.readValue("""
                {
                  "name": "  Corpse Reviver #1\\u00a0",
                  "description": "Champ E´lyse´es&#x20;"
                }
                """, Payload.class);

        assertThat(payload.name()).isEqualTo("Corpse Reviver #1");
        assertThat(payload.description()).isEqualTo("Champ E´lyse´es");
    }

    @Test
    void keepsVietnameseTextAndNormalizesCanonicalUnicode() throws Exception {
        Payload payload = mapper.readValue("""
                {
                  "name": "Về Đề Đi Good Gin",
                  "description": "Vieux Carre´"
                }
                """, Payload.class);

        assertThat(payload.name()).isEqualTo("Về Đề Đi Good Gin");
        assertThat(payload.description()).isEqualTo("Vieux Carre´");
    }

    @Test
    void removesInvisibleControlCharactersButPreservesLineBreaks() throws Exception {
        Payload payload = mapper.readValue(
                "{\"name\":\"Lady\\u200b Trieu\\u0000\",\"description\":\"line 1\\nline 2\"}",
                Payload.class
        );

        assertThat(payload.name()).isEqualTo("Lady Trieu");
        assertThat(payload.description()).isEqualTo("line 1\nline 2");
    }

    private record Payload(String name, String description) {
    }
}
