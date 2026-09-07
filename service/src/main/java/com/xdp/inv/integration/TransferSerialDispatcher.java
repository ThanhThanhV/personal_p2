/*
package com.xdp.inv.integration;

import com.xdp.lib.dto.RequestContext;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationContext;
import org.springframework.stereotype.Component;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;

//
 * Adapter tùy chọn nối Inventory TRANSFER với module serial khi module đó được
 * deploy trong cùng application. Inventory không phụ thuộc compile-time vào WMS
 * serial và không thay đổi implementation serial hiện hữu.
//
@Slf4j
@Component
@RequiredArgsConstructor
public class TransferSerialDispatcher {

    private static final String SERIAL_BEAN = "wmsSerialService";

    private final ApplicationContext applicationContext;

    public void createDraft(RequestContext context, Long headerId) {
        invokeIfAvailable("createTransferSerialDraft", context, headerId);
    }

    public void updateDraft(RequestContext context, Long headerId) {
        invokeIfAvailable("updateTransferSerialDraft", context, headerId);
    }

    public void approve(RequestContext context, Long headerId) {
        invokeIfAvailable("createTransferSerialApproved", context, headerId);
    }

    private void invokeIfAvailable(String methodName, RequestContext context, Long headerId) {
        if (!applicationContext.containsBean(SERIAL_BEAN)) {
            log.debug("Skip TRANSFER serial lifecycle because bean {} is not installed", SERIAL_BEAN);
            return;
        }
        Object serialService = applicationContext.getBean(SERIAL_BEAN);
        try {
            Method method = serialService.getClass().getMethod(methodName, RequestContext.class, Long.class);
            method.invoke(serialService, context, headerId);
        } catch (NoSuchMethodException error) {
            throw new IllegalStateException(
                    "Installed serial module does not support TRANSFER lifecycle method " + methodName, error);
        } catch (IllegalAccessException error) {
            throw new IllegalStateException("Cannot access TRANSFER serial lifecycle method " + methodName, error);
        } catch (InvocationTargetException error) {
            Throwable cause = error.getCause();
            if (cause instanceof RuntimeException runtimeException) {
                throw runtimeException;
            }
            throw new IllegalStateException("TRANSFER serial lifecycle failed at " + methodName, cause);
        }
    }
}
*/
