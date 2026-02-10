package com.xdp.inv.service;

import com.xdp.inv.dto.ScanEventDTO;
import com.xdp.inv.model.ScanEvent;
import com.xdp.inv.repository.ScanEventRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import lombok.AccessLevel;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.ObjectUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.stream.Stream;

@Slf4j
@Service
@FieldDefaults(level = AccessLevel.PRIVATE)
public class ScanEventService {

    @Autowired
    ScanEventRepo repo;

    @Transactional
    public ScanEvent create(RequestContext context, ScanEventDTO dto) {
        if (ObjectUtils.isEmpty(dto)) {
            throw new BusinessException(ApplicationConstants.ValidationCode.request_required);
        }
        ApplicationConstants.ScanEventType.fromValue(dto.getEventType());
        ScanEvent entity = ScanEvent.create(context, dto);
        return repo.save(entity);
    }

    @Transactional(readOnly = true)
    public List<ScanEvent> getNewEvents(RequestContext context, Long headerId) {
        try (
                Stream<ScanEvent> stream = repo.getAllByCompanyIdAndHeaderIdAndState(
                        context.getCompanyId(),
                        headerId,
                        ApplicationConstants.STATE.NEW.name()
                )
        ) {
            return stream.toList();
        }
    }

    public void markProcessed(RequestContext context, Long id) {
        ScanEvent entity = repo.findByCompanyIdAndId(context.getCompanyId(), id).orElse(null);
        if (ObjectUtils.isEmpty(entity)) {
            return;
        }
        entity.markProcessed(context);
        repo.save(entity);
    }

}