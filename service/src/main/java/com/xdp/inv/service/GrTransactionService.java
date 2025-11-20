package com.xdp.inv.service;

import com.xdp.inv.repository.custom.InvTransactionCustomRepo;
import com.xdp.inv.service.support.SupportService;
import com.xdp.inv.strategy.CalculationStrategyFactory;
import com.xdp.inv.utils.ApplicationConstants;
import com.xdp.inv.utils.ApplicationConstants.TransactionType;
import com.xdp.kafka.dto.EventRequest;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.utils.SnowflakeId;
import com.xdp.lib.utils.StaticContextAccessor;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.dto.request.HeaderRequest;
import io.vertx.core.json.JsonObject;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.ObjectUtils;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.*;

@Service
@RequiredArgsConstructor
@Slf4j
public class GrTransactionService {

    final InvTransactionCustomRepo invTransactionCustomRepo;

    final SupportService supportService;

    private CalculationStrategyFactory getCalculationStrategyFactory() {
        return StaticContextAccessor.getBean(CalculationStrategyFactory.class);
    }

    public Object processSyncData(EventRequest<Map<String, Object>> record) {
        if (ObjectUtils.isEmpty(record) || ObjectUtils.isEmpty(record.getPayload())) {
            return null;
        }

        Long cid = record.getCompanyId();
        RequestContext context = RequestContext.of(cid, "system");
        JsonObject payload = new JsonObject(record.getPayload());

        // Xu ly Header
        InvHeaderDTO header = payload.getJsonObject("header").mapTo(InvHeaderDTO.class);
        header.setId(SnowflakeId.getInstance().nextId());
        header.setCode(generateCode(context, header));
        header.setNew(true);
        header.setVersion(0L);
        header.setApplication("scm-po-service");
        header.setCreateDate(context.getRequestTime());
        header.setCreateBy(context.getRequester());
        header.setModifiedDate(context.getRequestTime());
        header.setUpdateBy(context.getRequester());
        header.setStatus(ApplicationConstants.STATUS_APPROVED);

        BigDecimal totalAmount = BigDecimal.ZERO;

        // Xu ly giao dich
        List<InvTransactionDTO> transactions = new ArrayList<>();
        for (Object item : payload.getJsonArray("transactions")) {
            JsonObject data = JsonObject.mapFrom(item);
            InvTransactionDTO transaction = data.mapTo(InvTransactionDTO.class);
            transaction.setRefId(transaction.getId());
            transaction.setCode(transaction.getCode());
            transaction.setRefHeaderCode(null);
            transaction.setId(SnowflakeId.getInstance().nextId());
            transaction.setInvHeaderId(header.getId());
            transaction.setCreateDate(context.getRequestTime());
            transaction.setCreateBy(context.getRequester());
            transaction.setModifiedDate(context.getRequestTime());
            transaction.setUpdateBy(context.getRequester());
            transaction.setNew(true);
            transaction.setVersion(0L);

            BigDecimal quantity = Optional.ofNullable(transaction.getQuantity())
                    .map(BigDecimal::valueOf)
                    .orElse(BigDecimal.ZERO);
            BigDecimal unitCost = Optional.ofNullable(transaction.getUnitCost())
                    .map(BigDecimal::valueOf)
                    .orElse(BigDecimal.ZERO);
            transaction.setTotalAmount(quantity.multiply(unitCost));

            totalAmount = totalAmount.add(transaction.getTotalAmount());
            transactions.add(transaction);
        }
        header.setTotalAmount(totalAmount.doubleValue());

        HeaderRequest request = HeaderRequest.builder()
                .header(header)
                .transactions(transactions)
                .build();

        return getCalculationStrategyFactory().calculateSync(context, TransactionType.GR.getValue(), request, false);
    }

    private String generateCode(RequestContext context, InvHeaderDTO dto) {
        return supportService.generateCode(
                context,
                ApplicationConstants.EntityType.inv_header,
                Map.of("TRANSTYPE", dto.getTransCode())
        );
    }

}
