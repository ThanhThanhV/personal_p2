package com.xdp.inv.wms.request.service.query;

import com.xdp.inv.dto.response.TaskCountResponse;
import com.xdp.inv.wms.request.dto.WmsRequestHeaderDTO;
import com.xdp.inv.wms.request.dto.WmsRequestRefSearch;
import com.xdp.inv.wms.request.dto.WmsRequestSearch;
import com.xdp.inv.wms.request.dto.WmsRequestTransactionDTO;
import com.xdp.inv.wms.request.dto.WmsRequestTransactionSearch;
import com.xdp.inv.wms.request.repository.WmsRequestFulfillmentRepo;
import com.xdp.inv.wms.request.repository.WmsRequestLineRepo;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.inv.wms.request.model.WmsRequestHeader;
import com.xdp.inv.wms.request.dto.projection.WmsRequestHeaderProjection;
import com.xdp.inv.wms.request.repository.WmsRequestHeaderRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.utils.StringUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

@Service
@RequiredArgsConstructor
public class WmsRequestQueryService {

    private final WmsRequestHeaderRepo requestHeaderRepo;
    private final WmsRequestFulfillmentRepo requestFulfillmentRepo;
    private final WmsRequestLineRepo requestLineRepo;

    @Transactional(readOnly = true)
    public Page<WmsRequestHeaderDTO> search(
            RequestContext context, WmsRequestSearch search, Pageable pageable) {
        WmsRequestSearch criteria = search != null ? search : new WmsRequestSearch();
        Page<WmsRequestHeaderProjection> page = criteria.getSafeStatusWork() == -1
                ? requestHeaderRepo.searchAll(context.getCompanyId(), context.getRequester(),
                criteria.getSafeKeyword(), criteria.getTypes(), criteria.getResolvedModesSet(),
                criteria.getStatuses(), criteria.getFromDate(), criteria.getToDate(), pageable)
                : requestHeaderRepo.searchWithTask(context.getCompanyId(), context.getRequester(),
                criteria.getSafeKeyword(), criteria.getTypes(), criteria.getResolvedModesSet(),
                criteria.getStatuses(), criteria.getSafeStatusWork(),
                criteria.getFromDate(), criteria.getToDate(), pageable);
        return page.map(WmsRequestHeaderProjection::toDTO);
    }

    /**
     * Danh sách yêu cầu kho theo chứng từ nguồn ở service khác (phân trang).
     * refType bắt buộc; không điền refIds thì lấy tất cả yêu cầu của loại chứng từ nguồn đó.
     */
    @Transactional(readOnly = true)
    public Page<WmsRequestHeaderDTO> searchByRef(RequestContext context, WmsRequestRefSearch search, Pageable pageable) {
        if (search == null || StringUtils.isEmpty(search.getRefType())) {
            throw new BusinessException(ApplicationConstants.ValidationCode.not_blank_ref_type);
        }
        boolean allRefId = search.getRefIds() == null || search.getRefIds().isEmpty();
        String type = null;
        if (StringUtils.isNotBlank(search.getType())) {
            ApplicationConstants.WmsRequestType requestType =
                    ApplicationConstants.WmsRequestType.fromCode(search.getType().trim());
            if (requestType == null) {
                throw new BusinessException(
                        ApplicationConstants.ValidationCode.wms_request_validate_invalid_type,
                        search.getType());
            }
            type = requestType.getCode().toUpperCase();
        }
        return requestHeaderRepo.searchByRef(
                        context.getCompanyId(),
                        search.getRefType().trim(),
                        allRefId, allRefId ? Set.of(-1L) : search.getRefIds(),
                        type,
                        pageable)
                .map(WmsRequestHeader::toDTO);
    }

    /**
     * Giao dịch xuất (GI) / nhập (GR) đã ghi sổ của các yêu cầu kho, kèm mã phiếu và cờ đã huỷ chứng từ.
     */
    @Transactional(readOnly = true)
    public List<WmsRequestTransactionDTO> searchTransactions(RequestContext context, WmsRequestTransactionSearch search) {
        if (search == null || search.getRequestIds() == null || search.getRequestIds().isEmpty()) {
            return List.of();
        }
        List<WmsRequestTransactionDTO> result = new ArrayList<>(requestFulfillmentRepo.findIssuedTransactions(
                context.getCompanyId(), search.getRequestIds(),
                ApplicationConstants.TransactionType.GI.getValue(),
                ApplicationConstants.WmsFulfillmentState.ISSUED.name()));
        result.addAll(requestLineRepo.findReceiptTransactions(
                context.getCompanyId(), search.getRequestIds(),
                ApplicationConstants.TransactionType.GR.getValue(),
                ApplicationConstants.InventoryRequestSource.WMS_REQUEST.getCode(),
                ApplicationConstants.STATUS_APPROVED));
        return result;
    }

    @Transactional(readOnly = true)
    public TaskCountResponse count(RequestContext context, String type) {
        Set<String> types = StringUtils.isNotEmpty(type) ? Set.of(type.trim()) : Set.of("#");
        return requestHeaderRepo.countTaskSummary(
                context.getCompanyId(), context.getRequester(), types);
    }

    @Transactional(readOnly = true)
    public List<WmsRequestHeaderDTO> export(RequestContext context, WmsRequestSearch search) {
        WmsRequestSearch criteria = search != null ? search : new WmsRequestSearch();
        List<WmsRequestHeaderProjection> rows = criteria.getSafeStatusWork() == -1
                ? requestHeaderRepo.searchAll(context.getCompanyId(), context.getRequester(),
                criteria.getSafeKeyword(), criteria.getTypes(), criteria.getResolvedModesSet(),
                criteria.getStatuses())
                : requestHeaderRepo.searchWithTask(context.getCompanyId(), context.getRequester(),
                criteria.getSafeKeyword(), criteria.getTypes(), criteria.getResolvedModesSet(),
                criteria.getStatuses(), criteria.getSafeStatusWork());
        return rows.stream().map(WmsRequestHeaderProjection::toDTO).toList();
    }
}
