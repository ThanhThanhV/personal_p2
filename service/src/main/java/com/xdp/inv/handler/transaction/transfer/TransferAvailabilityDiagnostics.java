package com.xdp.inv.handler.transaction.transfer;

import com.xdp.inv.model.InvHeader;
import com.xdp.inv.model.LotMaster;
import com.xdp.inv.repository.LotTransactionRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.utils.MessageContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import lombok.extern.slf4j.Slf4j;

import java.math.BigDecimal;
import java.util.*;
import java.util.stream.Collectors;
import java.util.function.Function;

/**
 * Chẩn đoán thiếu tồn: không thay đổi phép tính/giữ hàng, chỉ tải chứng từ khi có lỗi.
 */
@Slf4j
public final class TransferAvailabilityDiagnostics {
    private TransferAvailabilityDiagnostics() {
    }

    /**
     * Trả lỗi chi tiết cùng snapshot tồn được kiểm tra dưới khóa gửi duyệt.
     */
    public static void validateSubmission(
            RequestContext context, InvHeader header, Map<Long, LotMaster> lots,
            Map<Long, BigDecimal> pending, Map<Long, BigDecimal> requested,
            LotTransactionRepo repo
    ) {
        validateSubmission(context, header, lots, pending, requested, repo, ignored -> null);
    }

    public static void validateSubmission(
            RequestContext context, InvHeader header, Map<Long, LotMaster> lots,
            Map<Long, BigDecimal> pending, Map<Long, BigDecimal> requested,
            LotTransactionRepo repo, Function<LotMaster, InvTransactionDTO> detail
    ) {
        for (Long lotId : new TreeSet<>(requested.keySet())) {
            LotMaster lot = lots.get(lotId);
            if (lot != null && pending.getOrDefault(lotId, BigDecimal.ZERO)
                    .add(requested.get(lotId)).compareTo(value(lot.getAvailable())) > 0) {
                Object[] args = describe(context, header, "SUBMIT", null, List.of(lot),
                        pending, Map.of(), requested.get(lotId), repo, true, detail.apply(lot));
                throw new BusinessException(ApplicationConstants.ValidationCode
                        .lot_transaction_validate_transfer_availability_conflicts, args);
            }
        }
    }

    public static Object[] describe(
            RequestContext context, InvHeader header, String phase, Long rowId,
            Collection<LotMaster> lots, Map<Long, BigDecimal> pending,
            Map<Long, BigDecimal> usedInCurrentRequest, BigDecimal requested,
            LotTransactionRepo repo, boolean includeRequestHolds
    ) {
        return describe(context, header, phase, rowId, lots, pending, usedInCurrentRequest,
                requested, repo, includeRequestHolds, null);
    }

    public static Object[] describe(
            RequestContext context, InvHeader header, String phase, Long rowId,
            Collection<LotMaster> lots, Map<Long, BigDecimal> pending,
            Map<Long, BigDecimal> usedInCurrentRequest, BigDecimal requested,
            LotTransactionRepo repo, boolean includeRequestHolds, InvTransactionDTO detail
    ) {
        Set<Long> lotIds = lots.stream().map(LotMaster::getId).collect(Collectors.toSet());
        List<Object[]> documents = lotIds.isEmpty() ? List.of()
                : repo.findTransferAvailabilityConflicts(context.getCompanyId(), lotIds,
                header.getId() == null ? 0L : header.getId(), includeRequestHolds);
        Map<Long, LotMaster> byId = lots.stream().collect(Collectors.toMap(LotMaster::getId, l -> l));
        String blockers = documents.stream().map(d -> MessageContext.getMessage(
                        "lot_transaction.transfer_conflict_document",
                        new Object[]{d[1], d[2], status(d[3]), number((BigDecimal) d[4]), d[5],
                                byId.containsKey((Long) d[0]) ? byId.get((Long) d[0]).getCode() : "?"}))
                .collect(Collectors.joining("; "));
        BigDecimal available = BigDecimal.ZERO;
        BigDecimal committed = BigDecimal.ZERO;
        BigDecimal used = BigDecimal.ZERO;
        for (LotMaster lot : lots) {
            available = available.add(value(lot.getAvailable()));
            committed = committed.add(pending.getOrDefault(lot.getId(), BigDecimal.ZERO));
            used = used.add(usedInCurrentRequest.getOrDefault(lot.getId(), BigDecimal.ZERO));
        }
        // AUTO không dùng phần âm của một lô để bù trừ sang lô khác.
        BigDecimal remaining = lots.stream().map(l -> value(l.getAvailable())
                        .subtract(pending.getOrDefault(l.getId(), BigDecimal.ZERO))
                        .subtract(usedInCurrentRequest.getOrDefault(l.getId(), BigDecimal.ZERO))
                        .max(BigDecimal.ZERO))
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        String lotCodes = lots.stream().map(LotMaster::getCode).sorted().collect(Collectors.joining(", "));
        String unit = detail != null ? Objects.toString(detail.getUnit(), "")
                : lots.isEmpty() ? "" : Objects.toString(lots.iterator().next().getUnit(), "");
        if (!blockers.isEmpty()) {
            blockers = MessageContext.getMessage("lot_transaction.transfer_conflict_documents",
                    new Object[]{blockers});
        } else if (committed.signum() > 0) {
            blockers = MessageContext.getMessage("lot_transaction.transfer_conflict_pending",
                    new Object[]{number(committed), unit});
        } else {
            blockers = MessageContext.getMessage("lot_transaction.transfer_conflict_no_document");
        }
        if (used.signum() > 0) {
            blockers += " " + MessageContext.getMessage("lot_transaction.transfer_conflict_previous_rows",
                    new Object[]{number(used), unit});
        }
        Object[] args = {lotCodes, number(requested), unit, number(available), number(committed),
                number(used), number(remaining), number(requested.subtract(remaining).max(BigDecimal.ZERO)), blockers,
                TransferMessageContext.describe(detail)};
        log.warn(
                "TRANSFER insufficient availability: companyId={}, headerId={}, code={}, phase={}, rowId={}, lots={}, requested={}, unit={}, available={}, pending={}, usedInRequest={}, remaining={}, shortage={}, documents={}",
                context.getCompanyId(), header.getId(), header.getCode(), phase, rowId,
                lotCodes, requested, unit, available, committed, used, remaining,
                requested.subtract(remaining).max(BigDecimal.ZERO),
                documents.stream().map(d -> "code=" + d[1] + ", type=" + d[2]
                                + ", status=" + status(d[3]) + ", quantity=" + d[4] + ", unit=" + d[5]
                                + ", lot=" + (byId.containsKey((Long) d[0]) ? byId.get((Long) d[0]).getCode() : "?"))
                        .collect(Collectors.joining("; ")));
        return args;
    }

    private static String status(Object status) {
        String raw = Objects.toString(status, "");
        return switch (raw) {
            case "5" -> "NEW";
            case "2" -> "PENDING";
            default -> raw;
        };
    }

    private static BigDecimal value(BigDecimal quantity) {
        return quantity == null ? BigDecimal.ZERO : quantity;
    }

    private static String number(BigDecimal quantity) {
        return value(quantity).stripTrailingZeros().toPlainString();
    }
}
