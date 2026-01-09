package com.xdp.inv.utils.converter;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;
import lombok.AccessLevel;
import lombok.experimental.FieldDefaults;
import org.apache.commons.lang3.ObjectUtils;

import java.util.Collections;
import java.util.List;

@Converter
@FieldDefaults(level = AccessLevel.PRIVATE)
public class GenericListToJsonConverter<T> implements AttributeConverter<List<T>, String> {

    static final ObjectMapper objectMapper = new ObjectMapper()
            .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);

    final TypeReference<List<T>> typeReference;

    // Constructor nhận vào TypeReference thay vì Class<T> để hỗ trợ kiểu phức tạp
    public GenericListToJsonConverter(TypeReference<List<T>> typeReference) {
        this.typeReference = typeReference;
    }

    @Override
    public String convertToDatabaseColumn(List<T> attribute) {
        if (ObjectUtils.isEmpty(attribute)) {
            return "[]";
        }
        try {
            // Chuyển List<T> thành JSON String
            return objectMapper.writeValueAsString(attribute);
        } catch (Exception e) {
            throw new RuntimeException("Could not convert List data to JSON string.", e);
        }
    }

    @Override
    public List<T> convertToEntityAttribute(String dbData) {
        if (ObjectUtils.isEmpty(dbData)) {
            return Collections.emptyList();
        }
        try {
            // Sử dụng TypeReference để ánh xạ JSON thành List<T>
            return objectMapper.readValue(dbData, typeReference);
        } catch (Exception e) {
            throw new RuntimeException("Could not convert JSON string to List data.", e);
        }
    }

}