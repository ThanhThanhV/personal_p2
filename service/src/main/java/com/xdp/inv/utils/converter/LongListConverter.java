package com.xdp.inv.utils.converter;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;
import org.apache.commons.lang3.ObjectUtils;

import java.io.IOException;
import java.util.List;

@Converter(autoApply = true)
public class LongListConverter implements AttributeConverter<List<Long>, String> {

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Override
    public String convertToDatabaseColumn(List<Long> attribute) {
        if (ObjectUtils.isEmpty(attribute)) {
            return "[]"; // Hoặc trả về một chuỗi khác tùy theo yêu cầu của bạn
        }
        try {
            return objectMapper.writeValueAsString(attribute);
        } catch (JsonProcessingException e) {
            throw new RuntimeException("Could not convert list of Long to JSON string.", e);
        }
    }

    @Override
    public List<Long> convertToEntityAttribute(String dbData) {
        if (ObjectUtils.isEmpty(dbData)) {
            return List.of(); // Trả về một danh sách rỗng
        }
        try {
            return objectMapper.readValue(dbData, new TypeReference<>() {
            });
        } catch (IOException e) {
            throw new RuntimeException("Could not convert JSON string to list of Long.", e);
        }
    }

}
