package com.xdp.inv.handler;

import com.xdp.inv.utils.ApplicationConstants;
import com.xdp.lib.exceptions.BusinessException;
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

    private final Map<String, Handler> handlerMap = new ConcurrentHashMap<>();

    public Handler getHandler(String type) {
        if (handlerMap.isEmpty()) {
            handlers.forEach(item -> {
                handlerMap.put(item.getType(), item);
                log.info("Calculator handler: {}", item.getType());
            });
        }
        if (!handlerMap.containsKey(type)) {
            log.error("Task handler not found for groupType: {}", type);
            throw new BusinessException(ApplicationConstants.ValidationCode.calculator_method_not_found);
        }
        return handlerMap.get(type);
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

}
