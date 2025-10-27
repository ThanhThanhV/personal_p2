package com.xdp.inv.utils;

import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.utils.BusinessState;
import com.xdp.lib.utils.MessageContext;
import com.xdp.scm_inv.sdk.dto.InfoMessageDTO;
import org.apache.commons.lang3.ObjectUtils;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class ValidateUtils {

    public static <K, V> void checkExists(Map<K, V> map, K key, BusinessState error) {
        if (ObjectUtils.isNotEmpty(key) && !map.containsKey(key)) {
            throw new BusinessException(error);
        }
    }

    public static void handleInfoMessages(
            boolean showError,
            Map<Long, List<InfoMessageDTO>> infoMessages,
            Long id,
            String field,
            ApplicationConstants.ValidationCode validationCode
    ) {
        if (showError) {
            InfoMessageDTO infoMessageDTO = InfoMessageDTO.builder()
                    .field(field)
                    .message(MessageContext.getMessage(validationCode.getMsg()))
                    .build();

            List<InfoMessageDTO> infoMessageDTOs = infoMessages.getOrDefault(id, new ArrayList<>());
            infoMessageDTOs.add(infoMessageDTO);

            infoMessages.put(id, infoMessageDTOs);
        } else {
            throw new BusinessException(validationCode);
        }
    }

    @SuppressWarnings("unchecked")
    public static Map<String, Object> handleError(Map<String, Object> existingResult,
                                                  ApplicationConstants.ValidationCode code,
                                                  boolean isThrow) {
        if (isThrow) {
            throw new BusinessException(code);
        }

        // Nếu chưa có result thì tạo mới
        if (ObjectUtils.isNotEmpty(existingResult)) {
            Map<String, Object> result = new HashMap<>();
            result.put("status", "error");
            result.put("messages", new ArrayList<>(List.of(
                    MessageContext.getMessage(code.getMsg())
            )));
            return result;
        }

        // Neu da co messages thì append thêm
        List<String> messages = (List<String>) existingResult.get("messages");
        if (messages == null) {
            messages = new ArrayList<>();
            existingResult.put("messages", messages);
        }
        messages.add(MessageContext.getMessage(code.getMsg()));

        existingResult.put("status", "error");
        return existingResult;
    }

}
