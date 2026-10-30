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
    private static final String itemSiteConfigType = "item_site";
    private static final String pricingConfigType = "pricing_config";

    @Transactional
    public List<Config> createMain(
            RequestContext context,
            List<PricingConfigData> dtos
    ) {
        Config existing = configRepo.findTopByCompanyIdAndStatusAndTypeOrderByCreateDateDesc(
                        context.getCompanyId(),
                        ApplicationConstants.STATUS_ACTIVE,
                itemSiteConfigType
                ).orElse(null);

        List<Config> configsToSave = new ArrayList<>();

        for (PricingConfigData dto : dtos) {
            if (itemSiteConfigType.equals(dto.getType()) && existing != null) {
                continue;
            }

            Map<String, Object> configs = new HashMap<>();
            configs.put("type", dto.getConfig());
            configs.put("defaultManageLot", dto.getDefaultManageLot());
            configs.put("defaultManageSerial", dto.getDefaultManageSerial());

            Config newConfig = Config.builder()
                    .createBy(context.getRequester())
                    .companyId(context.getCompanyId())
                    .type(dto.getType())
                    .config(configs)
                    .build();

            configsToSave.add(newConfig);
        }

        return configRepo.saveAll(configsToSave);
    }

    public List<Config> getMainDetails(RequestContext context){
        return configRepo.findByCompanyIdAndTypeInOrderByCreateDateDesc(
                        context.getCompanyId(), List.of(itemSiteConfigType, pricingConfigType));
    }


    @Transactional
    public List<Config> update(
            RequestContext context,
            List<PricingConfigData> request
    ) {
        if (request == null || request.isEmpty()) {
            throw new BusinessException("Config data is empty");
        }

        List<Config> configsToSave = new ArrayList<>();

        for (PricingConfigData dto : request) {

            if (itemSiteConfigType.equals(dto.getType())){
                continue;
            }

            Config config;

            config = configRepo.findById(dto.getId())
                        .orElseThrow(() -> new BusinessException("Config not found"));

            if (!Objects.equals(config.getCompanyId(), context.getCompanyId())) {
                    throw new BusinessException("Config not found");
            }

            config.setUpdateBy(context.getRequester());
            config.setModifiedDate(Instant.now());


            Map<String, Object> configs = config.getConfig() == null
                    ? new HashMap<>()
                    : new HashMap<>(config.getConfig());

            configs.put("type", dto.getConfig());
            config.setConfig(configs);


            configsToSave.add(config);
        }

        return configRepo.saveAll(configsToSave);
    }
}
