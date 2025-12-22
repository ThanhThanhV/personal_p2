package com.xdp.inv.service;

import com.xdp.inv.model.InvHeader;
import com.xdp.inv.model.TransactionTypeMapping;
import com.xdp.inv.repository.TransactionTypeMappingRepo;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.StringUtils;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.ObjectUtils;
import org.springframework.stereotype.Service;

import static com.xdp.scm_inv.sdk.utils.ApplicationConstants.Symbol.*;

@Service
@Slf4j
@RequiredArgsConstructor
public class TransactionTypeMappingService {

    final TransactionTypeMappingRepo transactionTypeMappingRepo;

    public void processSave(RequestContext context, InvHeader invHeader) {
        if (ObjectUtils.isEmpty(invHeader.getTransType())) {
            throw new BusinessException(ApplicationConstants.ValidationCode.inv_header_validate_required_trans_code);
        }

        TransactionTypeMapping transactionTypeMapping = transactionTypeMappingRepo
                .findByCompanyIdAndRefCode(context.getCompanyId(), invHeader.getCode())
                .orElse(null);

        String type = invHeader.getTransType().contains(HYPHEN.getValue()) ? invHeader.getTransType().split(HYPHEN.getValue(), 2)[0] : invHeader.getTransType();
        String code = StringUtils.defaultIfBlank(invHeader.getCode(), "UNKNOWN_CODE");
        String refType = StringUtils.defaultIfBlank(invHeader.getTransCode(), "UNKNOWN_REF");

        if (ObjectUtils.isEmpty(transactionTypeMapping)) {
            transactionTypeMapping = TransactionTypeMapping.create(context, code, refType, type);
        } else {
            transactionTypeMapping.update(context, code, refType, type);
        }

        transactionTypeMappingRepo.save(transactionTypeMapping);
    }

}
