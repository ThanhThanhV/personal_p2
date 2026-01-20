package com.xdp.inv.handler.transaction;

import com.xdp.inv.model.InvHeader;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.BaseTransactionDTO;
import com.xdp.scm_inv.sdk.dto.InfoMessageDTO;
import com.xdp.scm_inv.sdk.dto.request.TransactionRequest;
import com.xdp.inv.dto.response.RefTransactionResponse;
import com.xdp.scm_inv.sdk.utils.StringUtils;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.ObjectUtils;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static com.xdp.inv.utils.ValidateUtils.handleInfoMessages;

@Slf4j
public abstract class AbstractBusinessHandler<H extends BaseTransactionDTO> implements BusinessHandler<H> {

    // private static final int MIN_BATCH = 200;
    // private static final int MAX_BATCH = 5000;

    @Override
    public void processBusiness(
            RequestContext context,
            InvHeader header,
            TransactionRequest<H> request,
            RefTransactionResponse refResponse,
            Map<Long, List<InfoMessageDTO>> infoMessages
    ) {
        List<H> records = request.getTransactions();
        boolean showError = request.isShowError();

        processBatch(context, header, records, refResponse, showError, infoMessages);

        /*int total = records.size();
        int cpu = Runtime.getRuntime().availableProcessors();
        int loadFactor = refResponse.getInvTransactionDTOMap().size() > 10000 ? 2 : 4;

        int dynamicBatchSize = Math.max(MIN_BATCH,
                Math.min(MAX_BATCH, Math.max(1, total / (cpu * loadFactor))));

        log.info("---> Dynamic batch size: {} (total={}, cpu={}, loadFactor={})",
                dynamicBatchSize, total, cpu, loadFactor);

        List<List<H>> batches = partition(records, dynamicBatchSize);

        List<CompletableFuture<Void>> futures = batches.stream()
                .map(batch -> CompletableFuture.runAsync(
                        () -> processBatch(context, header, batch, refResponse, showError, infoMessages),
                        BaseTransactionHandler.CPU_POOL))
                .toList();

        // Wait all, handle timeout rieng le
        futures.forEach(f -> {
            try {
                f.get(60, TimeUnit.SECONDS);
            } catch (TimeoutException e) {
                log.error("---> Timeout in batch processing: {}", e.getMessage());
            } catch (Exception e) {
                log.error("---> Exception in batch: {}", e.getMessage());
            }
        });*/

        /*return BusinessTransactionResponse.builder()
                .invTransactionDTOMap(refResponse.getInvTransactionDTOMap())
                .lotTransactionDTOMap(refResponse.getLotTransactionDTOMap())
                .itemWarehouseDTOMap(refResponse.getItemWarehouseDTOMap())
                .itemDTOMap(refResponse.getItemDTOMap())
                .itemBaseDTOMap(refResponse.getItemBaseDTOMap())
                .updateQuantityOtherMap(refResponse.getUpdateQuantityOtherMap())
                .updateOtherByMap(refResponse.getUpdateOtherByMap())
                .invAccountingDTOs(refResponse.getInvAccountingDTOs())
                .deleteTransactionIds(refResponse.getDeleteTransactionIds())
                .build();*/
    }

    private void processBatch(
            RequestContext context,
            InvHeader header,
            List<H> batch,
            RefTransactionResponse refResponse,
            boolean showError,
            Map<Long, List<InfoMessageDTO>> infoMessages
    ) {
        log.info("Thread={} processing batch of size={}", Thread.currentThread().getName(), batch.size());

        for (H record : batch) {
            try {
                validateCommon(header, record, showError, refResponse, infoMessages);
                processRecord(context, header, record, refResponse, showError, infoMessages);
            } catch (BusinessException e) {
                throw new BusinessException(e.getMessage());
                // handleInfoMessages(showError, infoMessages, record.getId(), "exception", ApplicationConstants.ValidationCode.data_save_error);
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
            InvHeader header,
            H record,
            boolean showError,
            RefTransactionResponse refResponse,
            Map<Long, List<InfoMessageDTO>> infoMessages
    ) {
        Long checkId = record.getCheckId();

        if (ObjectUtils.isEmpty(record.getItemId())) {
            handleInfoMessages(
                    showError, infoMessages, checkId, "item",
                    ApplicationConstants.ValidationCode.inv_header_validate_required_item_id
            );
        }
        if (ObjectUtils.isEmpty(record.getSiteId())) {
            handleInfoMessages(
                    showError, infoMessages, checkId, "site",
                    ApplicationConstants.ValidationCode.inv_header_validate_required_site_id
            );
        }

        //  Kiem tra co phai Loai dieu chinh khong?
        boolean isAdjust = header.getTransaction().contains(ApplicationConstants.TransactionType.ADJ.getValue());

        if (!isAdjust && (ObjectUtils.isEmpty(record.getQuantity()) || record.getQuantity() <= 0)) {
            handleInfoMessages(
                    showError, infoMessages, checkId, "quantity",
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

    protected String buildGITransactionKey(InvTransactionDTO dto) {
        return StringUtils.buildMultiKey(
                dto.getSiteId(), dto.getWarehouseId(), dto.getLocationId(),
                dto.getItemId(), dto.getUnit(), dto.getQuantity()
        );
    }

    protected String buildTransactionKey(InvTransactionDTO dto) {
        return StringUtils.buildMultiKey(
                dto.getSiteId(), dto.getWarehouseId(),
                dto.getItemId(), dto.getUnit(), dto.getQuantity()
        );
    }

}
