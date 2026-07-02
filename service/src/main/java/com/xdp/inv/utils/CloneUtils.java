package com.xdp.inv.utils;

import org.springframework.beans.BeanUtils;

import java.util.function.Supplier;

public final class CloneUtils {

    private CloneUtils() {
    }

    public static <T> T copy(T source, Supplier<T> supplier) {
        T target = supplier.get();
        BeanUtils.copyProperties(source, target);
        return target;
    }
}