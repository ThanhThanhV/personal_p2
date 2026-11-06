package com.xdp.inv.handler.transaction.gi;

import com.xdp.inv.dto.projection.GiDoIssueLine;
import com.xdp.inv.dto.response.RefTransactionResponse;
import com.xdp.inv.handler.transaction.BusinessHandler;
import com.xdp.inv.model.InvHeader;
import com.xdp.inv.service.GiDoReferenceService;
import com.xdp.inv.service.RedisLockService;
import com.xdp.inv.service.external.DoInventoryReferenceClient;
import com.xdp.inv.utils.ValidateUtils;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.BaseTransactionDTO;
import com.xdp.scm_inv.sdk.dto.InfoMessageDTO;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.dto.ItemDTO;
import com.xdp.scm_inv.sdk.dto.SiteDTO;
import com.xdp.scm_inv.sdk.dto.WarehouseDTO;
import com.xdp.scm_inv.sdk.dto.request.TransactionRequest;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.IdCollector;
import com.xdp.scm_so.sdk.dto.DoTransactionDTO;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Connection;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;

/**
 * Lưu GI lấy dòng nguồn từ DO, gồm khóa nguồn, đối chiếu dữ liệu kéo và kiểm lại ảnh cuối trước commit.
 * Registry vẫn nhận mã loại phiếu GI-SO hiện hữu; tên handler thể hiện nguồn thực tế là DO.
 */
@Component
@RequiredArgsConstructor
public class GIDOTransactionHandler extends BaseGITransactionHandler {

    private final DoInventoryReferenceClient sales;
    private final GiDoReferenceService references;
    private final RedisLockService redisLocks;

    /**
     * Gom cả nguồn cũ và nguồn trong request để khóa đủ DO khi đổi/xóa tham chiếu.
     * Đọc trước khóa chỉ để tìm khóa; dữ liệu dùng quyết định nghiệp vụ được nạp lại trong pipeline dưới khóa.
     */
    @Override
    @Transactional
    public Map<Long, List<InfoMessageDTO>> processSave(RequestContext context, InvHeader header,
                                                      TransactionRequest<InvTransactionDTO> request) {
        Set<Long> ids = new HashSet<>();
        Set<String> codes = new HashSet<>();
        try (Stream<GiDoIssueLine> stream = invTransactionRepo.streamGiDoLines(
                context.getCompanyId(), header.getId())) {
            stream.forEach(line -> {
                if (line.refId() != null) {
                    ids.add(line.refId());
                }
                if (line.refCode() != null) {
                    codes.add(line.refCode());
                }
            });
        }

        for (InvTransactionDTO line : Optional.ofNullable(request.getTransactions()).orElseGet(List::of)) {
            if ("DO".equalsIgnoreCase(line.getRefType()) || line.getRefType() == null) {
                if (line.getRefId() != null) {
                    ids.add(line.getRefId());
                }
                if (line.getRefCode() != null) {
                    codes.add(line.getRefCode());
                }
            }
        }

        List<DoTransactionDTO> sources = sales.getDoLinesForReference(context, ids, codes);
        List<String> keys = sources.stream().map(DoTransactionDTO::getHeaderCode).filter(Objects::nonNull)
                .distinct().map(code -> RedisLockService.LockKeyBuilder.wmsSourceHeader(
                        context.getCompanyId(), ApplicationConstants.AllocationType.DO.getValue(), code)).toList();

        // Cùng khóa nguồn với start/cancel/finish; Redis giữ tới commit của transaction ngoài.
        // Chỉ retry lấy khóa, không phát lại batch JDBC hoặc lời gọi kiểm tra DO.
        return redisLocks.executeMultiLock(keys, () -> super.processSave(context, header, request), 2, 100);
    }

    @Override
    public List<String> getTypes() {
        // Mã lưu trữ/API không đổi khi đổi tên implementation sang GI–DO.
        return List.of(ApplicationConstants.TransactionType.GI_SO.getValue());
    }

    /**
     * Nạp DO theo batch trước vòng kiểm tra. Kiểm cặp nguồn và vị trí trước resolver GI chung,
     * tránh resolver tự suy kho từ locationCode rồi làm mất dấu dữ liệu GI/DO không khớp.
     */
    @Override
    protected void enrichOtherReferences(RequestContext context, boolean showError, InvHeader invHeader,
                                         IdCollector idCollector, RefTransactionResponse refResponse,
                                         List<InvTransactionDTO> records,
                                         Map<Long, List<InfoMessageDTO>> infoMessages) {
        Set<String> codes = new HashSet<>(idCollector.getRefCodes());
        Set<Long> ids = new HashSet<>();
        List<InvTransactionDTO> candidates = new ArrayList<>(records);
        candidates.addAll(refResponse.getInvTransactionDTOMap().values());
        for (InvTransactionDTO line : candidates) {
            if ("DO".equalsIgnoreCase(line.getRefType()) || line.getRefType() == null) {
                if (line.getRefId() != null) {
                    ids.add(line.getRefId());
                }
                if (line.getRefCode() != null && !line.getRefCode().isBlank()) {
                    codes.add(line.getRefCode());
                }
            }
        }

        List<DoTransactionDTO> sources = sales.getDoLinesForReference(context, ids, codes);
        Map<Long, DoTransactionDTO> byId = new HashMap<>();
        Map<String, DoTransactionDTO> byCode = new HashMap<>();
        for (DoTransactionDTO source : sources) {
            byId.put(source.getId(), source);
            byCode.put(source.getCode(), source);
            refResponse.getBaseTransactionDTOMap().put(source.getCode(), BaseTransactionDTO.builder()
                    .refId(source.getId()).refCode(source.getCode()).refHeaderCode(source.getHeaderCode())
                    .itemCode(source.getItemCode()).unit(source.getUnit()).quantity(source.getQuantity()).build());
        }

        // Bổ sung snapshot ID một batch trước vòng kiểm tra, kể cả request chỉ truyền ID nội bộ Kho.
        Map<Long, SiteDTO> sitesById = refResponse.getSiteDTOByIdMap();
        Set<Long> missingSites = new HashSet<>(idCollector.getSiteIds());
        missingSites.removeAll(sitesById.keySet());
        if (!missingSites.isEmpty()) {
            sitesById.putAll(siteService.findMapByIds(context, missingSites));
        }

        Map<Long, WarehouseDTO> warehousesById = refResponse.getWarehouseDTOByIdMap();
        Set<Long> missingWarehouses = new HashSet<>(idCollector.getWarehouseIds());
        missingWarehouses.removeAll(warehousesById.keySet());
        if (!missingWarehouses.isEmpty()) {
            warehousesById.putAll(warehouseService.findMapByIds(context, missingWarehouses));
        }

        Map<Long, ItemDTO> itemsById = refResponse.getItemDTOByIdMap();

        // ID được chọn phải khớp mã DO; không tự sửa một cặp ID/mã mâu thuẫn.
        for (InvTransactionDTO line : records) {
            if (line.getRefType() != null && !"DO".equalsIgnoreCase(line.getRefType())) {
                continue;
            }
            DoTransactionDTO source = line.getRefId() == null ? byCode.get(line.getRefCode())
                    : byId.get(line.getRefId());
            if (source == null) {
                throw new BusinessException(ApplicationConstants.ValidationCode.gi_so_do_invalid,
                        line.getItemCode(), line.getItemName(), line.getRefHeaderCode(), line.getRefCode());
            }

            if (line.getRefCode() == null || line.getRefCode().isBlank()) {
                line.setRefCode(source.getCode());
            } else if (!Objects.equals(source.getCode(), line.getRefCode())) {
                throw new BusinessException(ApplicationConstants.ValidationCode.gi_so_do_invalid,
                        line.getItemCode(), source.getItemName(), line.getRefHeaderCode(), line.getRefCode());
            }

            ItemDTO item = ValidateUtils.resolveByCodeThenId(line.getItemCode(), line.getItemId(),
                    refResponse.getItemDTOMap(), itemsById);
            if (item == null) {
                throw new BusinessException(ApplicationConstants.ValidationCode.item_validate_not_found);
            }

            SiteDTO site = ValidateUtils.resolveByCodeThenId(line.getSiteCode(), line.getSiteId(),
                    refResponse.getSiteDTOMap(), sitesById);
            WarehouseDTO warehouse = ValidateUtils.resolveByCodeThenId(line.getWarehouseCode(), line.getWarehouseId(),
                    refResponse.getWarehouseDTOMap(), warehousesById);
            // Cặp item/Site/kho và vị trí phải hợp lệ trước resolver cấu hình của GI.
            references.validateDoStorage(item, site, warehouse, line.getLocationId(), line.getLocationCode(), source);
        }
    }

    @Override
    protected void validateBeforeCommit(RequestContext context, Connection connection, InvHeader invHeader,
                                        RefTransactionResponse refResponse, Set<Long> deleteIds) {
        // Đọc ảnh cuối sau batch, gồm dòng không gửi lại, đã sửa và đã xóa.
        // Lỗi rollback cùng transaction, trước khi chốt header hoặc giữ tồn.
        references.validateDoReference(context, invHeader);
    }

    @Override
    protected BusinessHandler<InvTransactionDTO> getBusinessHandler() {
        return new GIDOTransactionBusiness(this);
    }
}
