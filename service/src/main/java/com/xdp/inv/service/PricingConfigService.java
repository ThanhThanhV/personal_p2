package com.xdp.inv.service;

import com.xdp.inv.dto.config.PricingConfigData;
import com.xdp.inv.model.Config;
import com.xdp.inv.repository.ConfigRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import jakarta.transaction.Transactional;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import java.time.Instant;
import java.util.*;


@Service
@RequiredArgsConstructor
public class PricingConfigService {

    private final ConfigRepo configRepo;
    private static final String configType = "item_site";

    @Transactional
    public Config createMain(RequestContext context, PricingConfigData dto) {
        String type = dto.getType() != null ? dto.getType() : configType;
        Config existing = configRepo.findTopByCompanyIdAndStatusAndTypeOrderByCreateDateDesc(
                        context.getCompanyId(), ApplicationConstants.STATUS_ACTIVE, type)
                .orElse(null);

        if (existing != null) {
            throw new BusinessException("Config already exists");
        }

        Map<String, Object> configs = new HashMap<>();
        configs.put("type", dto.getConfig());
        configs.put("defaultManageLot", dto.getDefaultManageLot());
        configs.put("defaultManageSerial", dto.getDefaultManageSerial());

        Config newConfig = Config.builder()
                .createBy(context.getRequester())
                .companyId(context.getCompanyId())
                .type(dto.getType() != null ? dto.getType() : configType)
                .config(configs)
                .build();

        return configRepo.save(newConfig);
    }

    public Config getMainDetails(RequestContext context){
        return configRepo.findTopByCompanyIdAndStatusAndTypeOrderByCreateDateDesc(
                        context.getCompanyId(), ApplicationConstants.STATUS_ACTIVE, configType)
                .orElse(null);
    }


    @Transactional
    public Config update(RequestContext context, Long id, PricingConfigData request) {
        Config config = configRepo.findById(id).orElseThrow(() -> new BusinessException("Config not found"));
        String type = request.getType() != null ? request.getType() : configType;

        if (!Objects.equals(config.getCompanyId(), context.getCompanyId())) {
            throw new BusinessException("Config not found");
        }

        Map<String, Object> configs = config.getConfig();

        if (configs == null) {
            configs = new HashMap<>();
        } else {
            configs = new HashMap<>(configs);
        }

        configs.put("type", request.getConfig());
        configs.put("defaultManageLot", request.getDefaultManageLot());
        configs.put("defaultManageSerial", request.getDefaultManageSerial());

        config.setConfig(configs);
        config.setType(type);
        config.setUpdateBy(context.getRequester());
        config.setModifiedDate(Instant.now());

        return configRepo.save(config);
    }














}
