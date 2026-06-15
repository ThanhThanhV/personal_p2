package com.xdp.inv.service;

import com.xdp.inv.dto.config.PricingConfigData;
import com.xdp.inv.model.PricingConfig;
import com.xdp.inv.model.PricingConfigMethod;
import com.xdp.inv.repository.PricingConfigMethodRepo;
import com.xdp.inv.repository.PricingConfigRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.utils.Constants;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.dto.ItemDTO;
import lombok.RequiredArgsConstructor;
import org.apache.commons.collections.CollectionUtils;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.*;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class PricingConfigService {

    private final PricingConfigRepo pricingConfigRepo;
    private final PricingConfigMethodRepo pricingConfigMethodRepo;

    public List<PricingConfigData> getEffectiveConfigs(
            RequestContext context,
            Instant businessDate
    ) {

        List<PricingConfig> configs = pricingConfigRepo.findByStatus(Constants.ENTITY_ACTIVE);

        configs = configs.stream()
                .filter(r -> isEffective(r, businessDate))
                .toList();

        if (configs.isEmpty()) {
            return Collections.emptyList();
        }

        Set<Long> configIds = configs.stream()
                .map(PricingConfig::getId)
                .collect(Collectors.toSet());

        List<PricingConfigMethod> methods = pricingConfigMethodRepo
                .findByPricingConfigIdIn(configIds);

        Map<Long, Set<String>> methodMap =
                methods.stream()
                        .collect(Collectors.groupingBy(
                                PricingConfigMethod::getPricingConfigId,
                                Collectors.mapping(
                                        PricingConfigMethod::getPricingMethod,
                                        Collectors.toSet()
                                )
                        ));

        List<PricingConfigData> result =
                new ArrayList<>();

        for (PricingConfig config : configs) {

            PricingConfigData dto = new PricingConfigData();

            dto.setConfig(config);

            dto.setPricingMethods(methodMap.getOrDefault(config.getId(), Collections.emptySet()));

            result.add(dto);
        }

        return result;
    }

    public Optional<PricingConfigData> findApplicableConfig(
            List<PricingConfigData> configs,
            InvTransactionDTO transaction,
            ItemDTO item
    ) {

        if (CollectionUtils.isEmpty(configs)) {
            return Optional.empty();
        }

        return configs.stream()
                .filter(cfg ->
                        matchMethod(
                                cfg,
                                item.getPricingMethod()
                        )
                )
                .findFirst();
    }

    private boolean isEffective(PricingConfig config, Instant businessDate) {

        if (config.getEffectiveFrom() != null
                && businessDate.isBefore(config.getEffectiveFrom())) {
            return false;
        }

        return config.getEffectiveTo() == null
                || !businessDate.isAfter(config.getEffectiveTo());
    }

    private boolean matchMethod(PricingConfigData config, String pricingMethod) {

        return config.getPricingMethods()
                .contains(pricingMethod);
    }

    private boolean matchScope(
            PricingConfigData config,
            InvTransactionDTO transaction,
            ItemDTO item
    ) {

        PricingConfig header =
                config.getConfig();

        if (Boolean.TRUE.equals(header.getApplyAllItems())) {
            return true;
        }

        return false;
    }
}
