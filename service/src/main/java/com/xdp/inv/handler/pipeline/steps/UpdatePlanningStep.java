package com.xdp.inv.handler.pipeline.steps;

import com.xdp.inv.dto.GIVoucherContext;
import com.xdp.inv.handler.pipeline.GIPipelineStep;
import com.xdp.inv.model.InvRequestLine;
import com.xdp.inv.model.LotTransaction;
import com.xdp.inv.model.RefUsage;
import com.xdp.inv.repository.InvRequestLineRepo;
import com.xdp.inv.repository.LotTransactionRepo;
import com.xdp.inv.repository.RefUsageRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.utils.SnowflakeId;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.dto.TenantWmsConfig;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.Stream;

@Component
@Order(4)
@RequiredArgsConstructor
@Slf4j
public class UpdatePlanningStep implements GIPipelineStep {

    private final InvRequestLineRepo requestLineRepo;
    private final LotTransactionRepo lotTransactionRepo;
    private final RefUsageRepo refUsageRepo;

    @Override
    public void execute(RequestContext context, GIVoucherContext voContext, TenantWmsConfig config) {
        if (!config.isEnableRequestPlanning()) {
            return;
        }

        log.info("Executing UpdatePlanningStep for GI code: {}", voContext.getHeader().getCode());

        // 1. Gather all request codes and tx IDs
        java.util.Set<String> requestCodes = new java.util.HashSet<>();
        java.util.Set<Long> txIds = new java.util.HashSet<>();
        for (InvTransactionDTO tx : voContext.getTransactions()) {
            if (tx.getRefCode() != null) {
                String tempRequestCode = tx.getRefCode();
                if (!tempRequestCode.startsWith("REQ-")) {
                    tempRequestCode = "REQ-GI-" + tempRequestCode;
                }
                requestCodes.add(tempRequestCode);
            }
            if (tx.getId() != null) {
                txIds.add(tx.getId());
            }
        }

        if (requestCodes.isEmpty()) {
            return;
        }

        // 2. Fetch all request lines and lot transactions in batch
        List<InvRequestLine> allRequestLines = requestLineRepo.findByCompanyIdAndRequestCodeIn(
                context.getCompanyId(), requestCodes
        );
        // Group request lines by (requestCode + "_" + itemCode) for quick O(1) lookup
        java.util.Map<String, InvRequestLine> lineMap = allRequestLines.stream().collect(
                Collectors.toMap(line -> line.getRequestCode() + "_" + line.getItemCode(), line -> line, (l1, l2) -> l1)
        );

        java.util.Map<Long, List<LotTransaction>> lotTxMap = new java.util.HashMap<>();
        if (!txIds.isEmpty()) {
            try (Stream<LotTransaction> lotTxStream = lotTransactionRepo.findByCompanyIdAndInvTransactionIdIn(context.getCompanyId(), txIds)) {
                lotTxMap = lotTxStream.collect(Collectors.groupingBy(LotTransaction::getInvTransactionId));
            }
        }

        List<InvRequestLine> requestLinesToSave = new ArrayList<>();
        List<RefUsage> refUsagesToSave = new ArrayList<>();

        // 3. Process transactions in memory
        for (InvTransactionDTO tx : voContext.getTransactions()) {
            if (tx.getRefCode() == null) continue;

            String tempRequestCode = tx.getRefCode();
            if (!tempRequestCode.startsWith("REQ-")) {
                tempRequestCode = "REQ-GI-" + tempRequestCode;
            }
            final String requestCode = tempRequestCode;

            InvRequestLine line = null;
            if (tx.getRefId() != null) {
                line = allRequestLines.stream()
                        .filter(l -> l.getId().equals(tx.getRefId()))
                        .findFirst()
                        .orElse(null);
            }
            if (line == null) {
                line = lineMap.get(requestCode + "_" + tx.getItemCode());
            }

            if (line != null) {
                BigDecimal currentExecuted = line.getExecutedQuantity() != null ? line.getExecutedQuantity() : BigDecimal.ZERO;
                BigDecimal issuingQty = tx.getQuantity() != null ? tx.getQuantity() : BigDecimal.ZERO;
                line.setExecutedQuantity(currentExecuted.add(issuingQty));
                requestLinesToSave.add(line);

                List<LotTransaction> lotTransactions = lotTxMap.get(tx.getId());
                if (lotTransactions != null && !lotTransactions.isEmpty()) {
                    for (LotTransaction lotTx : lotTransactions) {
                        RefUsage refUsage = RefUsage.builder()
                                .id(SnowflakeId.getInstance().nextId())
                                .companyId(context.getCompanyId())
                                .sourceType(requestCode.startsWith("REQ-GR") ? "REQ-GR" : "REQ-GI")
                                .sourceHeaderCode(requestCode)
                                .sourceLineId(line.getId())
                                .targetType(voContext.getHeader().getTransaction()) // "GI" / "TRN" / "ADJ"
                                .targetHeaderCode(voContext.getHeader().getCode())
                                .targetLineId(lotTx.getId()) // Point to LotTransaction.id
                                .invTransactionId(tx.getId())
                                .lotTransactionId(lotTx.getId())
                                .itemCode(tx.getItemCode())
                                .quantity(lotTx.getQuantity())
                                .state("EXECUTED")
                                .build();
                        refUsagesToSave.add(refUsage);
                    }
                } else {
                    RefUsage refUsage = RefUsage.builder()
                            .id(SnowflakeId.getInstance().nextId())
                            .companyId(context.getCompanyId())
                            .sourceType(requestCode.startsWith("REQ-GR") ? "REQ-GR" : "REQ-GI")
                            .sourceHeaderCode(requestCode)
                            .sourceLineId(line.getId())
                            .targetType(voContext.getHeader().getTransaction())
                            .targetHeaderCode(voContext.getHeader().getCode())
                            .targetLineId(tx.getId())
                            .invTransactionId(tx.getId())
                            .itemCode(tx.getItemCode())
                            .quantity(issuingQty)
                            .state("EXECUTED")
                            .build();
                    refUsagesToSave.add(refUsage);
                }
            }
        }

        // 4. Batch save/update
        if (!requestLinesToSave.isEmpty()) {
            requestLineRepo.saveAll(requestLinesToSave);
        }
        if (!refUsagesToSave.isEmpty()) {
            refUsageRepo.saveAll(refUsagesToSave);
        }
    }
}
