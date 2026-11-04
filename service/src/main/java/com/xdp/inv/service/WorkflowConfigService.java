/*
package com.xdp.inv.service;

import com.xdp.inv.model.WorkflowConfig;
import com.xdp.inv.repository.WorkflowConfigRepo;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.exceptions.EntityNotFoundException;
import com.xdp.lib.utils.CompareUtil;
import com.xdp.lib.utils.Constants;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;

@Service
@Deprecated
public class WorkflowConfigService {
    @Autowired
    private WorkflowConfigRepo repo;

    private void valid(WorkflowConfig config) {
        if (StringUtils.isEmpty(config.getType())) {
            throw new BusinessException(ApplicationConstants.ValidationCode.type_required);
        }
        if (StringUtils.isEmpty(config.getWorkflowCode())) {
            throw new BusinessException(ApplicationConstants.ValidationCode.workflow_code_required);
        }
        if (StringUtils.isEmpty(config.getEntity())) {
            throw new BusinessException(ApplicationConstants.ValidationCode.entity_required);
        }
    }

    @Transactional
    public WorkflowConfig create(RequestContext context, WorkflowConfig config) {
        valid(config);
        WorkflowConfig exists = repo.findByCompanyIdAndEntityAndType(
                context.getCompanyId(), config.getEntity(), config.getType()).orElse(null);
        if (exists != null) {
            if (CompareUtil.compare(exists.getStatus(), Constants.ENTITY_ACTIVE)) {
                throw new BusinessException(ApplicationConstants.ValidationCode.config_duplicate);
            }
            exists.setStatus(Constants.ENTITY_ACTIVE);
            exists.setWorkflowCode(config.getWorkflowCode());
            exists.setUpdateBy(context.getRequester());
            exists.setModifiedDate(Instant.now());
        } else {
            exists = WorkflowConfig.of(context, config);
        }
        return repo.save(exists);
    }

    @Transactional
    public WorkflowConfig update(RequestContext context, Long id, WorkflowConfig config) {
        WorkflowConfig exists = findById(context, id);
        valid(config);
        exists.setWorkflowCode(config.getWorkflowCode());
        exists.setUpdateBy(context.getRequester());
        exists.setModifiedDate(Instant.now());
        exists.setStatus(config.getStatus() != null ? config.getStatus() : Constants.ENTITY_ACTIVE);
        return repo.save(exists);
    }


    @Transactional(readOnly = true)
    public WorkflowConfig findById(RequestContext context, Long id) {
        return repo.findByCompanyIdAndId(context.getCompanyId(), id).orElseThrow(() -> new EntityNotFoundException(WorkflowConfig.class, id));
    }

    @Transactional(readOnly = true)
    public List<WorkflowConfig> list(RequestContext context, Integer status) {
        return repo.list(context.getCompanyId(), status);
    }

    @Transactional(readOnly = true)
    public WorkflowConfig findByEntityAndType(RequestContext context, String entity, String type) {
        WorkflowConfig exists = repo.findByCompanyIdAndEntityAndType(
                context.getCompanyId(), entity, type).orElse(null);
        if (exists != null) {
            if (CompareUtil.compare(exists.getStatus(), Constants.ENTITY_ACTIVE)) {
                return exists;
            }
            throw new BusinessException(ApplicationConstants.ValidationCode.not_found_config_workflow);
        } else {
            throw new BusinessException(ApplicationConstants.ValidationCode.not_found_config_workflow);
        }
    }
}
*/
