package com.xdp.inv.service;

import com.xdp.inv.dto.response.StockLimitResult;
import com.xdp.inv.model.Config;
import com.xdp.inv.repository.ConfigRepo;
import com.xdp.inv.utils.helper.ConfigUtils;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.Map;

@Service
@Slf4j
@RequiredArgsConstructor
public class ConfigService {

    private final static String ITEM_SITE = "item_site";
    private final static String SCALE = "scale";
    private final static String STOCK_LIMIT = "stock_limit";


    private final ConfigRepo repo;

    public boolean isCompany(RequestContext context) {
        Config config = repo
                .findTopByCompanyIdAndTypeAndStatusOrderByCreateDateDesc(
                        context.getCompanyId(), ITEM_SITE, ApplicationConstants.STATUS_ACTIVE
                )
                .orElseThrow(() -> new BusinessException(
                        ApplicationConstants.ValidationCode.item_site_config_required));
        boolean company = isCompany(config.getConfig());

        // Kiểm toàn bộ cấp tồn của công ty, kể cả dòng inactive/khác type. Không được lọc theo
        // site đang thao tác vì sẽ bỏ sót tồn cấp cũ và âm thầm sinh thêm một cấp quản lý giá.
        if (repo.hasIncompatibleItemSiteScope(context.getCompanyId(), company)) {
            throw new BusinessException(ApplicationConstants.ValidationCode.item_site_config_changed);
        }
        return company;
    }

    public static boolean isCompany(Map<String, Object> config) {
        Object type = config == null ? null : config.get("type");
        if (type == null || !("COMPANY".equalsIgnoreCase(type.toString())
                || "SITE".equalsIgnoreCase(type.toString()))) {
            throw new BusinessException(ApplicationConstants.ValidationCode.item_site_config_required);
        }

        return "COMPANY".equalsIgnoreCase(type.toString());
    }

    public int getScale(Long cid) {
        return getScaleConfig(cid).amountScale();
    }

    public int getExScale(Long cid) {
        return getScaleConfig(cid).quantityScale();
    }

    public ScaleConfig getScaleConfig(Long cid) {
        Config config = repo.findTopByCompanyIdAndTypeAndStatusOrderByCreateDateDesc(
                cid, SCALE, ApplicationConstants.STATUS_ACTIVE).orElse(null);
        Map<String, Object> configParams = config != null ? config.getConfig() : null;
        return new ScaleConfig(
                Math.max(0, ConfigUtils.getInt(configParams, "scale", 0)),
                Math.max(0, ConfigUtils.getInt(configParams, "ex", 3)));
    }

    public StockLimitResult.Mode stockLimitMode(RequestContext context) {
        return repo.findTopByCompanyIdAndTypeAndStatusOrderByCreateDateDesc(
                context.getCompanyId(), STOCK_LIMIT, ApplicationConstants.STATUS_ACTIVE)
                .map(config -> {
                    Object mode = config.getConfig() == null ? null : config.getConfig().get("mode");
                    try {
                        return mode == null ? StockLimitResult.Mode.WARN
                                : StockLimitResult.Mode.valueOf(mode.toString().toUpperCase(java.util.Locale.ROOT));
                    } catch (IllegalArgumentException ex) {
                        return StockLimitResult.Mode.WARN;
                    }
                }).orElse(StockLimitResult.Mode.WARN);
    }

    public StockLimitResult.Mode saveStockLimitMode(RequestContext context, StockLimitResult.Mode mode) {
        if (mode == null) {
            throw new BusinessException(ApplicationConstants.ValidationCode.request_invalid);
        }
        Config config = repo.findTopByCompanyIdAndTypeAndStatusOrderByCreateDateDesc(
                context.getCompanyId(), STOCK_LIMIT, ApplicationConstants.STATUS_ACTIVE)
                .orElseGet(() -> Config.builder().companyId(context.getCompanyId()).type(STOCK_LIMIT)
                        .status(ApplicationConstants.STATUS_ACTIVE).build());
        config.setConfig(Map.of("mode", mode.name()));
        repo.save(config);
        return mode;
    }

    public record ScaleConfig(int amountScale, int quantityScale) {}

}
