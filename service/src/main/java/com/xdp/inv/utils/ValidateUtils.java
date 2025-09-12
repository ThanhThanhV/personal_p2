package com.xdp.inv.utils;

import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.utils.BusinessState;
import org.apache.commons.lang3.ObjectUtils;

import java.util.Map;

public class ValidateUtils {

    public static <K, V> void checkExists(Map<K, V> map, K key, BusinessState error) {
        if (ObjectUtils.isNotEmpty(key) && !map.containsKey(key)) {
            throw new BusinessException(error);
        }
    }

}
