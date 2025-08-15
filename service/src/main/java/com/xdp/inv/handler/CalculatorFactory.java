package com.xdp.inv.handler;

import com.xdp.inv.handler.impl.DefaultHandler;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.inv.utils.ApplicationConstants;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

@Component
@Slf4j
public class CalculatorFactory {
    @Autowired
    private List<Handler> handlers;

    @Autowired
    private DefaultHandler defaultTaskHandler;
    private final Map<String, Handler> taskHandlerMap = new ConcurrentHashMap<>();

    public Handler getHandler() {
        return defaultTaskHandler;
    }

    public Handler getTaskHandler(String type) {
        if (taskHandlerMap.isEmpty()) {
            handlers.forEach(item -> {
                taskHandlerMap.put(item.geType(), item);
                log.info("Calculator handler: {}", item.geType());
            });
        }
        if (!taskHandlerMap.containsKey(type)) {
            log.error("Task handler not found for groupType: {}", type);
            throw new BusinessException(ApplicationConstants.ValidationCode.calculator_method_not_found);
        }
        return taskHandlerMap.get(type);
    }
//
//    public Handler getHandler(String type) {
//        log.info("get handler for: {}", type);
//        if (type == null || type.equalsIgnoreCase(ApplicationConstants.ValueMethod.AVG.name())) {
//            type = ApplicationConstants.TaskType.TASK.name();
//        }
//        type = type.toLowerCase();
//        return getTaskHandler(type);
//    }

    public Handler getDefaultHandler() {
        return defaultTaskHandler;
    }

}
