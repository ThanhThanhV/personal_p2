package com.xdp.inv.service;

import com.xdp.inv.dto.config.PricingConfigDTO;
import com.xdp.inv.dto.config.PricingConfigData;
import com.xdp.inv.dto.filter.PricingConfigFilter;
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
    private static final String configType = "pricing_config";

    @Transactional
    public Config createMain(RequestContext context, String config, String type) {
        Config existing = configRepo.findTopByCompanyIdAndStatusAndTypeOrderByCreateDateDesc(
                        context.getCompanyId(), ApplicationConstants.STATUS_ACTIVE, configType)
                .orElse(null);

        if (existing != null) {
            throw new BusinessException("Config already exists");
        }

        Map<String, Object> configs = new HashMap<>();
        configs.put("type", config);

        Config newConfig = Config.builder()
                .createBy(context.getRequester())
                .companyId(context.getCompanyId())
                .type(configType)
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
    public PricingConfigData create(RequestContext context, PricingConfigData request){
        normalizedRequest(request);
        validateCreateRequest(request);
        PricingConfig config = createPricingConfig(context, request);
        List<PricingConfigMethod> methods = createPricingConfigMethod(context, request, config);
        return buildResult(config, methods);
    }

    @Transactional
    public PricingConfigData update(RequestContext context, Long id, PricingConfigData request) {
        validateCreateRequest(request);
        PricingConfig config = updatePricingConfig(context, request, id);
        normalizedRequest(request);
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
        Page<PricingConfigDTO> configPage = pricingConfigRepo.search(
                        context.getCompanyId(),
                        context.getRequester(),
                        filter,
                        pageable);

        Set<Long> configIds = configPage.getContent()
                .stream()
                .map(PricingConfigDTO::getId)
                .collect(Collectors.toSet());

        List<PricingConfigMethod> methods = pricingConfigMethodRepo.findByPricingConfigIdIn(configIds);

        Map<Long, PricingConfigData> methodMap = new HashMap<>();

        // Enrich methods mỗi config
        for (PricingConfigMethod method : methods) {
            PricingConfigData data = methodMap.computeIfAbsent(
                    method.getPricingConfigId(),
                    id -> new PricingConfigData());

            String pricingMethod = ApplicationConstants.PricingMethod.canonicalValue(method.getPricingMethod());

            if (ApplicationConstants.PricingMethod.isAverage(pricingMethod)
                    || ApplicationConstants.PricingMethod.AVERAGE_PERIOD.getValue().equals(pricingMethod)) {
                data.setAvgMethod(pricingMethod);
            } else {
                if (data.getPricingMethods() == null) {
                    data.setPricingMethods(new HashSet<>());
                }
                data.getPricingMethods().add(pricingMethod);
            }
        }

        List<PricingConfigData> content = configPage.getContent()
                .stream()
                .map(config -> {
                    PricingConfigData data = methodMap.getOrDefault(config.getId(), new PricingConfigData());
                    data.setConfig(config);
                    if (data.getPricingMethods() == null) {
                        data.setPricingMethods(Collections.emptySet());
                    }
                    return data;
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

    private void validateCreateRequest(PricingConfigData request){

        if (request.getConfig().getEffectiveFrom().isAfter(request.getConfig().getEffectiveTo())) {
            throw new BusinessException("effectiveFrom phải nhỏ hơn hoặc bằng effectiveTo");
        }

        LocalDate fromDate = request.getConfig().getEffectiveFrom().atZone(DateUtils.DEFAULT_ZONE_ID).toLocalDate();
        if (fromDate.getDayOfMonth() != 1) {
            throw new BusinessException("Ngày hiệu lực phải là ngày đầu tiên của tháng");
        }
        LocalDate toDate = request.getConfig().getEffectiveTo().atZone(DateUtils.DEFAULT_ZONE_ID).toLocalDate();
        if (toDate.getDayOfMonth() != toDate.lengthOfMonth()) {
            throw new BusinessException("Ngày hết hiệu lực phải là ngày cuối cùng của tháng");
        }

        boolean hasInvalidMethod = request.getPricingMethods()
                .stream()
                .anyMatch(StringUtils::isBlank);

        if (hasInvalidMethod) {
            throw new BusinessException("Phương pháp tính giá không hợp lệ");
        }

    }

    private PricingConfig createPricingConfig(RequestContext context, PricingConfigData request){
        Config configMain = configRepo.findTopByCompanyIdAndStatusAndTypeOrderByCreateDateDesc(
                        context.getCompanyId(),
                        ApplicationConstants.STATUS_ACTIVE, configType)
                .orElseThrow(() -> new BusinessException("Please create config main first"));

        PricingConfig config = pricingConfigRepo
                .findByPeriodAndCompanyId(request.getConfig().getPeriod(), context.getCompanyId()).orElse(null);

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
        config.setEffectiveFrom(request.getConfig().getEffectiveFrom());
        config.setEffectiveTo(request.getConfig().getEffectiveTo());
        config.setPeriod(request.getConfig().getPeriod());
        config.setCompanyId(context.getCompanyId());
        config.setCreateBy(context.getRequester());
        config.setStatus(request.getConfig().getStatus());

        return pricingConfigRepo.save(config);
    }

    private List<PricingConfigMethod> createPricingConfigMethod(RequestContext context,
                                                                PricingConfigData request,
                                                                PricingConfig config) {
        List<PricingConfigMethod> result = new ArrayList<>();
        for (String item : request.getPricingMethods()) {
            PricingConfigMethod method = new PricingConfigMethod();
            method.setCompanyId(context.getCompanyId());
            method.setCreateBy(context.getRequester());
            method.setPricingMethod(ApplicationConstants.PricingMethod.canonicalValue(item));
            method.setPricingConfigId(config.getId());
            result.add(method);
        }
        return pricingConfigMethodRepo.saveAll(result);
    }

    private PricingConfigData buildResult(PricingConfig config, List<PricingConfigMethod> methods) {
        Set<String> pricingMethods = new HashSet<>();
        String avgMethod = null;

        for (PricingConfigMethod method : methods) {
            String pricingMethod = ApplicationConstants.PricingMethod.canonicalValue(method.getPricingMethod());

            if (ApplicationConstants.PricingMethod.isAverage(pricingMethod)
                    || ApplicationConstants.PricingMethod.AVERAGE_PERIOD.getValue().equals(pricingMethod)) {
                avgMethod = pricingMethod;
            } else {
                pricingMethods.add(pricingMethod);
            }
        }

        PricingConfigData result = new PricingConfigData();
        result.setConfig(config.toDTO());
        result.setPricingMethods(pricingMethods);
        result.setAvgMethod(avgMethod);

        return result;
    }

    private PricingConfig updatePricingConfig(RequestContext context, PricingConfigData request, Long id){
        PricingConfig config = pricingConfigRepo.findByCompanyIdAndId(context.getCompanyId(), id).
                orElseThrow(() -> new BusinessException("Pricing config not found"));
        PricingConfig configRequest = pricingConfigRepo
                .findByPeriodAndCompanyId(request.getConfig().getPeriod(), context.getCompanyId()).orElse(null);
        if (!config.getPeriod().equals(request.getConfig().getPeriod()) && configRequest != null) {
            throw new BusinessException("Pricing config for this period already exist");
        }

        config.updateFrom(request);
        // Xoa methods cu
        deletePricingConfigMethods(id);
        return pricingConfigRepo.save(config);
    }

    private void deletePricingConfigMethods(Long pricingConfigId){
        pricingConfigMethodRepo.deleteByPricingConfigId(pricingConfigId);
    }

    private void normalizedRequest(PricingConfigData request) {
        if (request.getPricingMethods() == null) {
            request.setPricingMethods(new HashSet<>());
        }

        if(request.getAvgMethod() != null && !request.getAvgMethod().isEmpty()) {
            request.getPricingMethods().add(request.getAvgMethod());
        }
    }
}
