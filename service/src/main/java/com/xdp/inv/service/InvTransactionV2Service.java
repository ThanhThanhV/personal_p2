package com.xdp.inv.service;

import com.xdp.inv.handler.transaction.TransactionProcessor;
import com.xdp.inv.model.InvHeader;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.InfoMessageDTO;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.dto.request.TransactionRequest;
import com.xdp.scm_inv.sdk.dto.response.InfoResponse;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import lombok.AccessLevel;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.ObjectUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

import static com.xdp.scm_inv.sdk.utils.ApplicationConstants.STATUS_NEW;

@Slf4j
@Service
@FieldDefaults(level = AccessLevel.PRIVATE)
public class InvTransactionV2Service {

    @Autowired
    TransactionProcessor transactionProcessor;

    @Autowired
    InvHeaderService invHeaderService;

    @Autowired
    SiteService siteService;

    public InfoResponse processSave(RequestContext context, Long invHeaderId,
                                    TransactionRequest<InvTransactionDTO> request
    ) {
        InvHeader invHeader = invHeaderService.findById(context, invHeaderId);

        // Chi xoa duoc khi PO Header o trang thai MOI
        if (!Objects.equals(invHeader.getStatus(), STATUS_NEW)) {
            return InfoResponse.builder().build();
            // throw new BusinessException(ApplicationConstants.ValidationCode.not_support_state);
        }

        Long invHeaderSiteId = invHeader.getSiteId();
        if (ObjectUtils.isEmpty(invHeaderSiteId)) {
            throw new BusinessException(ApplicationConstants.ValidationCode.inv_header_validate_required_site_id);
        }

        // Kiem tra ton tai SiteId
        siteService.findById(context, invHeaderSiteId);

        String transType = invHeader.getTransType().toUpperCase(Locale.ROOT);

        // Xu ly luu du lieu
        Map<Long, List<InfoMessageDTO>> infoMessages = transactionProcessor.process(context, transType, invHeader, request);

        InfoResponse response = InfoResponse.builder().build();
        if (ObjectUtils.isNotEmpty(infoMessages)) {
            response.setError(true);
            response.setInfoMessages(infoMessages);
        }

        return response;
    }

}
