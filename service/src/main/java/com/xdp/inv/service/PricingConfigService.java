package com.xdp.inv.service;

import com.xdp.inv.dto.config.PricingConfigData;
import com.xdp.inv.dto.filter.PricingConfigFilter;
import com.xdp.inv.dto.request.PricingConfigRequest;
import com.xdp.inv.model.Config;
import com.xdp.inv.model.PricingConfig;
import com.xdp.inv.model.PricingConfigMethod;
import com.xdp.inv.repository.ConfigRepo;
import com.xdp.inv.repository.PricingConfigMethodRepo;
import com.xdp.inv.repository.PricingConfigRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.utils.Constants;
import com.xdp.lib.utils.SnowflakeId;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.DateUtils;
import com.xdp.scm_inv.sdk.utils.StringUtils;
import jakarta.transaction.Transactional;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class PricingConfigService {

    private final PricingConfigRepo pricingConfigRepo;
    private final PricingConfigMethodRepo pricingConfigMethodRepo;
    private final ConfigRepo configRepo;
    private final static String ITEM_SITE = "item_site";
    private final static String CONFIG_TYPE = "COMPANY";


    @Transactional
    public PricingConfigData create(RequestContext context, PricingConfigRequest request){
        validateCreateRequest(request);
        PricingConfig config = createPricingConfig(context, request);
        List<PricingConfigMethod> methods = createPricingConfigMethod(context, request, config);
        return buildResult(config, methods);
    }

    @Transactional
    public PricingConfigData update(RequestContext context, Long id, PricingConfigRequest request) {
        validateCreateRequest(request);
        PricingConfig config = updatePricingConfig(context, request, id);
        List<PricingConfigMethod> methods = createPricingConfigMethod(context, request, config);
        return buildResult(config, methods);
    }

    public PricingConfigData getDetails(RequestContext context, Long id){
        PricingConfig config = pricingConfigRepo.findByCompanyIdAndId(context.getCompanyId(), id)
                .orElseThrow(() -> new BusinessException("Pricing config not found"));

        List<PricingConfigMethod> pricingMethods = pricingConfigMethodRepo
                .findByPricingConfigIdIn(List.of(config.getId()));

        return buildResult(config, pricingMethods);
    }

    public Page<PricingConfigData> getPricingConfigs(RequestContext context,
                                                     PricingConfigFilter filter,
                                                     Pageable pageable) {
        filter.normalized();
        Page<PricingConfig> configPage = pricingConfigRepo.search(
                        context.getCompanyId(),
                        context.getRequester(),
                        filter,
                        pageable);

        Set<Long> configIds = configPage.getContent()
                .stream()
                .map(PricingConfig::getId)
                .collect(Collectors.toSet());

        List<PricingConfigMethod> methods = pricingConfigMethodRepo.findByPricingConfigIdIn(configIds);

        // Enrich methods mỗi config
        Map<Long, Set<String>> methodMap = methods.stream()
                .collect(Collectors.groupingBy(
                        PricingConfigMethod::getPricingConfigId,
                        Collectors.mapping(PricingConfigMethod::getPricingMethod, Collectors.toSet())));

        List<PricingConfigData> content = configPage.getContent()
                        .stream()
                        .map(config -> {
                            PricingConfigData dto = new PricingConfigData();
                            dto.setConfig(config.toDTO());
                            dto.setPricingMethods(methodMap.getOrDefault(config.getId(), Collections.emptySet()));
                            return dto;
                        }).toList();

        return new PageImpl<>(content, pageable, configPage.getTotalElements());
    }

    public List<PricingConfigData> getEffectiveConfigs(RequestContext context, Instant businessDate) {

        List<PricingConfig> configs = pricingConfigRepo
                .findByStatusAndCompanyId(Constants.ENTITY_ACTIVE, context.getCompanyId());

        configs = configs.stream().filter(r -> isEffective(r, businessDate)).toList();

        if (configs.isEmpty()) {
            return Collections.emptyList();
        }

        Set<Long> configIds = configs.stream().map(PricingConfig::getId).collect(Collectors.toSet());

        List<PricingConfigMethod> methods = pricingConfigMethodRepo.findByPricingConfigIdIn(configIds);

        Map<Long, Set<String>> methodMap = methods.stream()
                .collect(Collectors.groupingBy(PricingConfigMethod::getPricingConfigId,
                        Collectors.mapping(PricingConfigMethod::getPricingMethod, Collectors.toSet())));

        List<PricingConfigData> result = new ArrayList<>();

        for (PricingConfig config : configs) {
            PricingConfigData dto = new PricingConfigData();
            dto.setConfig(config.toDTO());
            dto.setPricingMethods(methodMap.getOrDefault(config.getId(), Collections.emptySet()));
            result.add(dto);
        }

        return result;
    }

    private boolean isEffective(PricingConfig config, Instant businessDate) {

        if (config.getEffectiveFrom() != null
                && businessDate.isBefore(config.getEffectiveFrom())) {
            return false;
        }

        return config.getEffectiveTo() == null
                || !businessDate.isAfter(config.getEffectiveTo());
    }

    private void validateCreateRequest(PricingConfigRequest request){

        if (request.getEffectiveFrom().isAfter(request.getEffectiveTo())) {
            throw new BusinessException("effectiveFrom phải nhỏ hơn hoặc bằng effectiveTo");
        }

        LocalDate fromDate = request.getEffectiveFrom().atZone(DateUtils.DEFAULT_ZONE_ID).toLocalDate();
        if (fromDate.getDayOfMonth() != 1) {
            throw new BusinessException("Ngày hiệu lực phải là ngày đầu tiên của tháng");
        }
        LocalDate toDate = request.getEffectiveTo().atZone(DateUtils.DEFAULT_ZONE_ID).toLocalDate();
        if (toDate.getDayOfMonth() != toDate.lengthOfMonth()) {
            throw new BusinessException("Ngày hết hiệu lực phải là ngày cuối cùng của tháng");
        }

        boolean hasInvalidMethod = request.getMethods()
                .stream()
                .anyMatch(StringUtils::isBlank);

        if (hasInvalidMethod) {
            throw new BusinessException("Phương pháp tính giá không hợp lệ");
        }

    }

    private PricingConfig createPricingConfig(RequestContext context, PricingConfigRequest request){
        Config configMain = configRepo.findTopByCompanyIdAndTypeAndStatusOrderByCreateDateDesc(
                        context.getCompanyId(),
                        ITEM_SITE,
                        ApplicationConstants.STATUS_ACTIVE)
                .orElseGet(() -> createConfigMain(context, request));
        PricingConfig config = new PricingConfig();
        config.setId(SnowflakeId.getInstance().nextId());
        config.setEffectiveFrom(request.getEffectiveFrom());
        config.setEffectiveTo(request.getEffectiveTo());
        config.setPeriod(DateTimeFormatter
                .ofPattern("yyyyMM")
                .withZone(DateUtils.DEFAULT_ZONE_ID)
                .format(request.getEffectiveTo()));
        config.setConfigType(Objects.toString(configMain.getConfig().get("type"), CONFIG_TYPE));
        config.setCompanyId(context.getCompanyId());
        config.setCreateBy(context.getRequester());
        config.setStatus(request.getStatus());
        // Xoa config cu
        deActiveOldConfig(context, request);
        return pricingConfigRepo.save(config);
    }

    private List<PricingConfigMethod> createPricingConfigMethod(RequestContext context,
                                                                PricingConfigRequest request,
                                                                PricingConfig config) {
        List<PricingConfigMethod> result = new ArrayList<>();
        for (String item : request.getMethods()) {
            PricingConfigMethod method = new PricingConfigMethod();
            method.setCompanyId(context.getCompanyId());
            method.setCreateBy(context.getRequester());
            method.setPricingMethod(item);
            method.setPricingConfigId(config.getId());
            result.add(method);
        }
        return pricingConfigMethodRepo.saveAll(result);
    }

    private Config createConfigMain(RequestContext context, PricingConfigRequest request){
        String configType = StringUtils.defaultIfBlank(request.getConfigType(), CONFIG_TYPE);
        Config configMain = new Config();
        configMain.setCompanyId(context.getCompanyId());
        configMain.setCreateBy(context.getRequester());
        configMain.setType(!StringUtils.isBlank(request.getType()) ? request.getType() : ITEM_SITE);
        configMain.setConfig(Map.of("type", configType));
        return configRepo.save(configMain);
    }

    private void deActiveOldConfig(RequestContext context, PricingConfigRequest request){
        if (request.getStatus().equals(ApplicationConstants.STATUS_INACTIVE)) {
            pricingConfigRepo.deleteAllByCompanyId(context.getCompanyId());
        }
    }

    private PricingConfigData buildResult(PricingConfig config, List<PricingConfigMethod> methods){
        Set<String> pricingMethods = methods.stream()
                .map(PricingConfigMethod::getPricingMethod)
                .collect(Collectors.toSet());
        PricingConfigData result = new PricingConfigData();
        result.setConfig(config.toDTO());
        result.setPricingMethods(pricingMethods);
        return result;
    }

    private PricingConfig updatePricingConfig(RequestContext context, PricingConfigRequest request, Long id){
        PricingConfig config = pricingConfigRepo.findByCompanyIdAndId(context.getCompanyId(), id).
                orElseThrow(() -> new BusinessException("Pricing config not found"));
        config.updateFrom(request);
        // Xoa config active cu
        deActiveOldConfig(context, request);
        // Xoa methods cu
        deletePricingConfigMethods(id);
        return pricingConfigRepo.save(config);
    }

    private void deletePricingConfigMethods(Long pricingConfigId){
        pricingConfigMethodRepo.deleteByPricingConfigId(pricingConfigId);
    }
}
