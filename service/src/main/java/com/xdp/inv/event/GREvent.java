package com.xdp.inv.event;

import com.xdp.inv.service.GrTransactionService;
import com.xdp.inv.strategy.CalculationStrategyFactory;
import com.xdp.kafka.dto.EventRequest;
import com.xdp.kafka.handler.AbstractHandler;
import com.xdp.lib.utils.StaticContextAccessor;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import io.vertx.core.json.JsonObject;
import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

@Slf4j
@Component
public class GREvent extends AbstractHandler<Map<String, Object>> {

    private GrTransactionService getGrTransactionService() {
        return StaticContextAccessor.getBean(GrTransactionService.class);
    }

    @Override
    public String getType() {
        return "GrHeader";
    }

    @Override
    public Object process(EventRequest<Map<String, Object>> record) {
        log.info("---> GREvent.process() ---> Init...");
        return getGrTransactionService().processSyncData(record);
    }

}
