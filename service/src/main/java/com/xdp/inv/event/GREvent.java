package com.xdp.inv.event;


import com.xdp.inv.model.InvHeader;
import com.xdp.inv.model.InvTransaction;
import com.xdp.kafka.dto.EventRequest;
import com.xdp.kafka.handler.AbstractHandler;
import com.xdp.lib.utils.SnowflakeId;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import io.vertx.core.json.JsonObject;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

@Slf4j
@Service
public class GREvent extends AbstractHandler<Map<String, Object>> {

    @Override
    public String getType() {
        return "GrHeader";
    }

    @Override
    public Object process(EventRequest<Map<String, Object>> record) {
        if(record==null || record.getPayload().isEmpty())
            return null;
        JsonObject payload=  new JsonObject(record.getPayload());
        InvHeaderDTO header = payload.getJsonObject("header").mapTo(InvHeaderDTO.class);
        List<InvTransactionDTO> transactions = new ArrayList<>();
         payload.getJsonArray("transactions").forEach(item->{
             JsonObject data= JsonObject.mapFrom(item);
             InvTransactionDTO invTransaction=data.mapTo(InvTransactionDTO.class);
             transactions.add(invTransaction);
         });
        return null;
    }
}
