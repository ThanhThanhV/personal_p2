package com.xdp.inv.config.json.deserializer;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.DeserializationContext;
import com.fasterxml.jackson.databind.deser.std.StdDeserializer;
import com.fasterxml.jackson.databind.deser.std.StringDeserializer;

import java.io.IOException;
import java.text.Normalizer;
import java.util.regex.Pattern;

public class NormalizedStringDeserializer extends StdDeserializer<String> {

    private static final Pattern HTML_SPACE_ENTITY = Pattern.compile(
            "(?i)&(?:nbsp|#0*32|#0*160|#x0*20|#x0*a0);"
    );

    public NormalizedStringDeserializer() {
        super(String.class);
    }

    @Override
    public String deserialize(JsonParser parser, DeserializationContext context) throws IOException {
        String value = StringDeserializer.instance.deserialize(parser, context);
        return normalize(value);
    }

    public static String normalize(String value) {
        if (value == null) {
            return null;
        }

        String decodedSpaces = HTML_SPACE_ENTITY.matcher(value).replaceAll(" ");
        String unicodeNormalized = Normalizer.normalize(decodedSpaces, Normalizer.Form.NFC);
        StringBuilder normalized = new StringBuilder(unicodeNormalized.length());

        unicodeNormalized.codePoints().forEach(codePoint -> {
            if (Character.getType(codePoint) == Character.SPACE_SEPARATOR) {
                normalized.append(' ');
            } else if (isAllowedWhitespace(codePoint) || !isProhibitedInvisibleCharacter(codePoint)) {
                normalized.appendCodePoint(codePoint);
            }
        });

        return normalized.toString().strip();
    }

    private static boolean isAllowedWhitespace(int codePoint) {
        return codePoint == '\n' || codePoint == '\r' || codePoint == '\t';
    }

    private static boolean isProhibitedInvisibleCharacter(int codePoint) {
        return Character.getType(codePoint) == Character.CONTROL
                || codePoint == 0x00AD
                || codePoint == 0x200B
                || codePoint == 0x2060
                || codePoint == 0xFEFF;
    }
}
