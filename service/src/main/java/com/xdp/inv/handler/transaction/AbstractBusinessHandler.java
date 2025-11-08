package com.xdp.inv.handler.transaction;

import com.xdp.inv.model.InvHeader;
import com.xdp.inv.utils.ApplicationConstants;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.BaseTransactionDTO;
import com.xdp.scm_inv.sdk.dto.InfoMessageDTO;
import com.xdp.scm_inv.sdk.dto.response.BusinessTransactionResponse;
import com.xdp.scm_inv.sdk.dto.response.RefTransactionResponse;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.ObjectUtils;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

import static com.xdp.inv.utils.ValidateUtils.handleInfoMessages;

@Slf4j
public abstract class AbstractBusinessHandler<H extends BaseTransactionDTO> implements BusinessHandler<H> {

    // Pool rieng de xu ly business logic
    private final ExecutorService executor = new ThreadPoolExecutor(
            Runtime.getRuntime().availableProcessors(),
            Runtime.getRuntime().availableProcessors() * 2,
            60L, TimeUnit.SECONDS,
            new LinkedBlockingQueue<>(5000),
            new ThreadPoolExecutor.CallerRunsPolicy()
    );

    private static final int MIN_BATCH = 200;
    private static final int MAX_BATCH = 5000;

    @Override
    public BusinessTransactionResponse processBusiness(
            RequestContext context,
            InvHeader header,
            List<H> records,
            RefTransactionResponse refResponse,
            boolean showError,
            Map<Long, List<InfoMessageDTO>> infoMessages
    ) {
        int total = records.size();
        int cpu = Runtime.getRuntime().availableProcessors();

        int loadFactor = refResponse.getExistTransactionDTOMap().size() > 10000 ? 2 : 4;

        int dynamicBatchSize = Math.max(MIN_BATCH,
                Math.min(MAX_BATCH, Math.max(1, total / (cpu * loadFactor))));

        log.info("---> Dynamic batch size: {} (total={}, cpu={}, loadFactor={})",
                dynamicBatchSize, total, cpu, loadFactor);

        List<List<H>> batches = partition(records, dynamicBatchSize);

        List<CompletableFuture<Void>> futures = batches.stream()
                .map(batch -> CompletableFuture.runAsync(
                        () -> processBatch(context, header, batch, refResponse, showError, infoMessages),
                        executor))
                .toList();

        CompletableFuture.allOf(futures.toArray(new CompletableFuture[0])).join();

        return BusinessTransactionResponse.builder()
                .invTransactionDTOMap(refResponse.getExistTransactionDTOMap())
                .build();
    }

    private void processBatch(
            RequestContext context,
            InvHeader header,
            List<H> batch,
            RefTransactionResponse refResponse,
            boolean showError,
            Map<Long, List<InfoMessageDTO>> infoMessages
    ) {
        for (H record : batch) {
            try {
                validateCommon(record, showError, refResponse, infoMessages);
                processRecord(context, header, record, refResponse, showError, infoMessages);
            } catch (BusinessException ex) {
                handleInfoMessages(
                        showError, infoMessages, header.getId(), "exception",
                        ApplicationConstants.ValidationCode.data_save_error
                );
            }
        }
    }

    protected abstract void processRecord(
            RequestContext context,
            InvHeader header,
            H record,
            RefTransactionResponse refResponse,
            boolean showError,
            Map<Long, List<InfoMessageDTO>> infoMessages
    );

    protected void validateCommon(
            H record, boolean showError,
            RefTransactionResponse refResponse,
            Map<Long, List<InfoMessageDTO>> infoMessages
    ) {
        Long id = record.getId();

        if (ObjectUtils.isEmpty(record.getItemId())) {
            handleInfoMessages(
                    showError, infoMessages, id, "item",
                    ApplicationConstants.ValidationCode.inv_header_validate_required_item_id
            );
        }
        if (ObjectUtils.isEmpty(record.getSiteId())) {
            handleInfoMessages(
                    showError, infoMessages, id, "site",
                    ApplicationConstants.ValidationCode.inv_header_validate_required_site_id
            );
        }
        if (record.getQuantity() <= 0) {
            handleInfoMessages(
                    showError, infoMessages, id, "quantity",
                    ApplicationConstants.ValidationCode.transaction_validate_not_blank_quantity
            );
        }
    }

    private List<List<H>> partition(List<H> list, int size) {
        List<List<H>> parts = new ArrayList<>();
        for (int i = 0; i < list.size(); i += size)
            parts.add(list.subList(i, Math.min(i + size, list.size())));
        return parts;
    }

}
