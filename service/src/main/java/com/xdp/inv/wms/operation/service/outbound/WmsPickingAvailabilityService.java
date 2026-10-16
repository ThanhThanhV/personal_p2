package com.xdp.inv.wms.operation.service.outbound;

import com.xdp.inv.wms.request.dto.WmsPickingLocationOptionDTO;
import com.xdp.inv.wms.request.dto.WmsRequestLineRefDTO;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/** Goi y khong thay doi reservation hay ton thuc te. */
@Service
@RequiredArgsConstructor
public class WmsPickingAvailabilityService {

    private final WmsPickingStockService stockService;

    @Transactional(readOnly = true)
    public void applyLocationOptions(RequestContext context, List<WmsRequestLineRefDTO> lines) {
        applyLocationOptions(loadSnapshot(context, lines), lines);
    }

    @Transactional(readOnly = true)
    public void applyLocationOptionsByRequest(
            RequestContext context,
            Map<Long, List<WmsRequestLineRefDTO>> linesByRequest
    ) {
        List<WmsRequestLineRefDTO> lines = linesByRequest.values().stream().flatMap(List::stream).toList();
        WmsPickingStockService.Snapshot snapshot = loadSnapshot(context, lines);
        // Cac request la lua chon doc lap. Chi chia goi y giua cac dong trong cung request.
        linesByRequest.values().forEach(requestLines -> applyLocationOptions(snapshot, requestLines));
    }

    private WmsPickingStockService.Snapshot loadSnapshot(
            RequestContext context,
            List<WmsRequestLineRefDTO> lines
    ) {
        return stockService.load(
                context,
                lines.stream().map(WmsRequestLineRefDTO::getSiteId).filter(Objects::nonNull).collect(Collectors.toSet()),
                lines.stream().map(WmsRequestLineRefDTO::getWarehouseId).filter(Objects::nonNull).collect(Collectors.toSet()),
                lines.stream().map(WmsRequestLineRefDTO::getItemId).filter(Objects::nonNull).collect(Collectors.toSet()),
                Set.of()
        );
    }

    private void applyLocationOptions(
            WmsPickingStockService.Snapshot snapshot,
            List<WmsRequestLineRefDTO> lines
    ) {
        WmsPickingStockService.Snapshot suggestions = snapshot.copy();
        // Phan bo dong dich danh truoc; van giu thu tu response cua danh sach goc.
        List<WmsRequestLineRefDTO> ordered = lines.stream()
                .sorted(Comparator.comparing(line -> line.getLotId() == null))
                .toList();
        for (WmsRequestLineRefDTO line : ordered) {
            BigDecimal needed = BigDecimal.valueOf(Optional.ofNullable(line.getRemainingToPlan()).orElse(0D));
            List<WmsPickingLocationOptionDTO> options = new ArrayList<>();
            for (WmsPickingStockService.Candidate candidate : snapshot.candidates()) {
                if (!candidate.matches(
                        line.getSiteId(), line.getWarehouseId(), line.getItemId(),
                        line.getLocationId(), line.getLotId())) {
                    continue;
                }
                BigDecimal available = snapshot.available(candidate);
                if (available.compareTo(ApplicationConstants.EPSILON) <= 0) {
                    continue;
                }
                BigDecimal suggested = needed.min(suggestions.available(candidate)).max(BigDecimal.ZERO);
                WmsPickingLocationOptionDTO option = WmsPickingLocationOptionDTO.from(
                        candidate.stock(), candidate.location(), candidate.lot(), available, suggested);
                option.setStockSource(candidate.key().source());
                options.add(option);
                suggestions.take(candidate, suggested);
                needed = needed.subtract(suggested);
            }
            line.setLocationOptions(options);
        }
    }
}
