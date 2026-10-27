package com.xdp.inv.config.json.deserializer;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;
import com.fasterxml.jackson.databind.DeserializationContext;
import com.fasterxml.jackson.databind.JsonDeserializer;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ExpiryCalculationMethod;

import java.io.IOException;

/**
 * Chỉ nhận mã phương thức HSD bằng chuỗi, không nhận ordinal 0/1/2 hoặc chuỗi số.
 * Chuẩn hóa/chặn mã theo ApplicationConstants; service kiểm tra lại cho caller ngoài REST.
 */
public class ExpiryCalculationMethodDeserializer extends JsonDeserializer<String> {

    @Override
    public String deserialize(JsonParser parser, DeserializationContext context) throws IOException {
        if (parser.currentToken() != JsonToken.VALUE_STRING) {
            return (String) context.handleUnexpectedToken(String.class, parser);
        }
        String value = ExpiryCalculationMethod.canonicalValue(parser.getText());
        if (ExpiryCalculationMethod.isSupported(value)) {
            return value;
        }
        return (String) context.handleWeirdStringValue(String.class, value,
                "Expected MANUFACTURE_DATE, TRANSACTION_DATE or MANUAL");
    }
}
