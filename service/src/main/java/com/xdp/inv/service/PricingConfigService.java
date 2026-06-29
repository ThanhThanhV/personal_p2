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
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.DateUtils;
import com.xdp.scm_inv.sdk.utils.StringUtils;
import jakarta.transaction.Transactional;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.util.*;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class PricingConfigService {

    private final PricingConfigRepo pricingConfigRepo;
    private final PricingConfigMethodRepo pricingConfigMethodRepo;
    private final ConfigRepo configRepo;

    @Transactional
    public Config createMain(RequestContext context, String config, String type) {
        Config existing = configRepo.findTopByCompanyIdAndStatusOrderByCreateDateDesc(
                        context.getCompanyId(), ApplicationConstants.STATUS_ACTIVE)
                .orElse(null);

        if (existing != null) {
            throw new BusinessException("Config already exists");
        }

        Map<String, Object> configs = new HashMap<>();
        configs.put("type", config);

        Config newConfig = Config.builder()
                .createBy(context.getRequester())
                .companyId(context.getCompanyId())
                .type(type)
                .config(configs)
                .build();

        return configRepo.save(newConfig);
    }

    public Config getMainDetails(RequestContext context){
        return configRepo.findTopByCompanyIdAndStatusOrderByCreateDateDesc(
                        context.getCompanyId(), ApplicationConstants.STATUS_ACTIVE)
                .orElse(null);
    }

    @Transactional
    public PricingConfigData create(RequestContext context, PricingConfigRequest request){
        normalizedRequest(request);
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

    public List<PricingConfigData> getEffectiveConfigs(RequestContext context, String configPeriod) {

        List<PricingConfig> configs = pricingConfigRepo
                .findByStatusAndCompanyIdAndPeriod(Constants.ENTITY_ACTIVE, context.getCompanyId(), configPeriod);

        if (configs.isEmpty()) {
            return Collections.emptyList();
        }

        Set<Long> configIds = configs.stream().map(PricingConfig::getId).collect(Collectors.toSet());

        List<PricingConfigMethod> methods = pricingConfigMethodRepo.findByPricingConfigIdIn(configIds);

        if (methods.isEmpty()){
           throw new BusinessException("Pricing methods config not found");
        }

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
        Config configMain = configRepo.findTopByCompanyIdAndStatusOrderByCreateDateDesc(
                        context.getCompanyId(),
                        ApplicationConstants.STATUS_ACTIVE)
                .orElseThrow(() -> new BusinessException("Please create config main first"));

        PricingConfig config = pricingConfigRepo
                .findByPeriodAndCompanyId(request.getPeriod(), context.getCompanyId()).orElse(null);

        if (config != null) {
            throw new BusinessException("Config for this period is already exist");
        }else {
            config = new PricingConfig();
        }

        Map<String, Object> configMap = configMain.getConfig();
        if (configMap == null) {
            throw new BusinessException("Main config is empty");
        }

        Object type = configMap.get("type");
        if (type == null) {
            throw new BusinessException("Main config type is missing");
        }

        config.setConfigType(type.toString());
        config.setEffectiveFrom(request.getEffectiveFrom());
        config.setEffectiveTo(request.getEffectiveTo());
        config.setPeriod(request.getPeriod());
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

    private void normalizedRequest(PricingConfigRequest request) {
        if (request.getMethods() == null) {
            request.setMethods(new HashSet<>());
        }

        if(request.getAvgMethod() != null && !request.getAvgMethod().isEmpty()) {
            request.getMethods().add(request.getAvgMethod());
        }
    }
}
