package com.xdp.inv.wms.request.service.inbound;

import com.xdp.inv.wms.request.model.WmsRequestHeader;
import com.xdp.inv.wms.request.model.WmsRequestLine;
import com.xdp.inv.wms.request.repository.WmsRequestHeaderRepo;
import com.xdp.inv.wms.request.repository.WmsRequestLineRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** Cập nhật số lượng đã nhập và trạng thái hoàn thành của yêu cầu REQ-GR. */
@Component
@RequiredArgsConstructor
@Slf4j
@Transactional
public class WmsInboundRequestProgressUpdater {

    private final WmsRequestHeaderRepo requestHeaderRepo;

    private final WmsRequestLineRepo requestLineRepo;

    public void update(
            RequestContext context,
            List<InvTransactionDTO> transactions,
            List<WmsRequestLine> requestLines
    ) {
        Map<Long, BigDecimal> incomingByRefId = transactions.stream()
                .collect(Collectors.groupingBy(
                        InvTransactionDTO::getRefId,
                        Collectors.reducing(
                                BigDecimal.ZERO,
                                transaction -> safe(transaction.getQuantity()),
                                BigDecimal::add
                        )
                ));

        for (WmsRequestLine line : requestLines) {
            line.setExecutedQuantity(
                    safe(line.getExecutedQuantity())
                            .add(incomingByRefId.getOrDefault(line.getId(), BigDecimal.ZERO))
            );
        }

        requestLineRepo.saveAll(requestLines);
        requestLineRepo.flush();

        Set<Long> headerIds = requestLines.stream()
                .map(WmsRequestLine::getHeaderId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());

        if (headerIds.isEmpty()) {
            return;
        }

        List<WmsRequestLine> allHeaderLines;
        try (Stream<WmsRequestLine> stream =
                     requestLineRepo.streamAllByCompanyIdAndHeaderIdIn(
                             context.getCompanyId(),
                             headerIds
                     )) {
            allHeaderLines = stream.toList();
        }

        Map<Long, List<WmsRequestLine>> linesByHeaderId = allHeaderLines.stream()
                .collect(Collectors.groupingBy(WmsRequestLine::getHeaderId));

        Set<Long> completedHeaderIds = headerIds.stream()
                .filter(headerId -> {
                    List<WmsRequestLine> lines = linesByHeaderId.getOrDefault(
                            headerId,
                            List.of()
                    );

                    return !lines.isEmpty() && lines.stream().allMatch(this::isFullyExecuted);
                })
                .collect(Collectors.toSet());

        if (!completedHeaderIds.isEmpty()) {
            completeRequestHeaders(context, completedHeaderIds);
        }
    }

    private void completeRequestHeaders(
            RequestContext context,
            Set<Long> completedHeaderIds
    ) {
        Instant modifiedDate = context.getRequestTime() != null
                ? context.getRequestTime()
                : Instant.now();
        String updater = context.getRequester() != null
                ? context.getRequester()
                : "system";

        List<WmsRequestHeader> completedHeaders;
        try (Stream<WmsRequestHeader> stream =
                     requestHeaderRepo.streamAllByCompanyIdAndIdIn(
                             context.getCompanyId(),
                             completedHeaderIds
                     )) {
            completedHeaders = stream
                    .filter(header -> ApplicationConstants.WmsRequestType.REQ_GR.getCode()
                            .equalsIgnoreCase(header.getType()))
                    .filter(header -> !ApplicationConstants.WmsRequestState.COMPLETED.getCode()
                            .equals(header.getState()))
                    .toList();
        }

        for (WmsRequestHeader header : completedHeaders) {
            header.setState(ApplicationConstants.WmsRequestState.COMPLETED.getCode());
            header.setUpdateBy(updater);
            header.setModifiedDate(modifiedDate);
        }

        if (completedHeaders.isEmpty()) {
            return;
        }

        requestHeaderRepo.saveAll(completedHeaders);

        // GR dùng JDBC batch có commit tường minh, cần flush REQ-GR trước ranh giới đó.
        requestHeaderRepo.flush();
        log.info("Completed {} inbound WMS request(s) after GR quantity update", completedHeaders.size());
    }

    private boolean isFullyExecuted(WmsRequestLine line) {
        return safe(line.getExecutedQuantity()).compareTo(safe(line.getReqQuantity())) >= 0;
    }

    private BigDecimal safe(BigDecimal value) {
        return value != null ? value : BigDecimal.ZERO;
    }
}
