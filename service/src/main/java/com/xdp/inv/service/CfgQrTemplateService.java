package com.xdp.inv.service;

import com.xdp.inv.dto.CfgQrTemplateDTO;
import com.xdp.inv.dto.QrFieldConfigDTO;
import com.xdp.inv.model.CfgQrTemplate;
import com.xdp.inv.repository.CfgQrTemplateRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.exceptions.EntityNotFoundException;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.*;

@Service
@Slf4j
@RequiredArgsConstructor
public class CfgQrTemplateService {

    private final CfgQrTemplateRepo repo;

    public List<QrFieldConfigDTO> getAvailableFields(String businessType) {
        if (businessType == null) {
            businessType = "ITEM";
        }
        List<QrFieldConfigDTO> fields = new ArrayList<>();
        switch (businessType.toUpperCase()) {
            case "INV_GR" -> {
                fields.add(new QrFieldConfigDTO("invHeaderCode", "Mã phiếu kho", true, 1));
                fields.add(new QrFieldConfigDTO("itemCode", "Mã hàng hóa", true, 2));
                fields.add(new QrFieldConfigDTO("itemName", "Tên hàng hóa", true, 3));
                fields.add(new QrFieldConfigDTO("unitCode", "Mã đơn vị tính", true, 4));
                fields.add(new QrFieldConfigDTO("quantity", "Số lượng", true, 5));
                fields.add(new QrFieldConfigDTO("lotCode", "Số lô", true, 6));
                fields.add(new QrFieldConfigDTO("warehouseCode", "Mã kho nhập", true, 7));
                fields.add(new QrFieldConfigDTO("locationCode", "Mã vị trí kho", false, 8));
                fields.add(new QrFieldConfigDTO("serialNo", "Số Serial", false, 9));
                fields.add(new QrFieldConfigDTO("siteCode", "Nhà máy", false, 10));
            }
            case "INV_GI" -> {
                fields.add(new QrFieldConfigDTO("invHeaderCode", "Mã phiếu kho", true, 1));
                fields.add(new QrFieldConfigDTO("itemCode", "Mã hàng hóa", true, 2));
                fields.add(new QrFieldConfigDTO("itemName", "Tên hàng hóa", true, 3));
                fields.add(new QrFieldConfigDTO("unitCode", "Mã đơn vị tính", true, 4));
                fields.add(new QrFieldConfigDTO("quantity", "Số lượng", true, 5));
                fields.add(new QrFieldConfigDTO("lotCode", "Số lô", true, 6));
                fields.add(new QrFieldConfigDTO("warehouseCode", "Mã kho xuất", true, 7));
                fields.add(new QrFieldConfigDTO("locationCode", "Mã vị trí kho", false, 8));
                fields.add(new QrFieldConfigDTO("serialNo", "Số Serial", false, 9));
                fields.add(new QrFieldConfigDTO("siteCode", "Nhà máy", false, 10));
            }
            case "ITEM" -> {
                fields.add(new QrFieldConfigDTO("itemCode", "Mã hàng hóa", true, 1));
                fields.add(new QrFieldConfigDTO("itemName", "Tên hàng hóa", true, 2));
            }
            default -> {
                fields.add(new QrFieldConfigDTO("code", "Mã đối tượng", true, 1));
                fields.add(new QrFieldConfigDTO("name", "Tên đối tượng", true, 2));
            }
        }
        return fields;
    }

    public CfgQrTemplateDTO getDefaultTemplate(RequestContext context, String businessType) {
        Long cid = context.getCompanyId();
        String bType = StringUtils.defaultIfBlank(businessType, "ITEM").toUpperCase();

        Optional<CfgQrTemplate> opt = repo.findFirstByCompanyIdAndBusinessTypeAndIsDefaultTrueAndStatus(
                cid, bType, ApplicationConstants.STATUS_ACTIVE);

        if (opt.isEmpty()) {
            opt = repo.findFirstByCompanyIdAndBusinessTypeAndStatusOrderByModifiedDateDesc(
                    cid, bType, ApplicationConstants.STATUS_ACTIVE);
        }

        if (opt.isPresent()) {
            return toDTO(opt.get());
        }

        return createVirtualDefaultTemplate(cid, bType);
    }

    public Page<CfgQrTemplateDTO> searchTemplates(RequestContext context, String businessType, String keyword, Integer status, Pageable pageable) {
        Long cid = context.getCompanyId();
        String bType = StringUtils.isNotBlank(businessType) ? businessType.trim() : null;
        String kw = StringUtils.isNotBlank(keyword) ? keyword.trim() : null;

        Page<CfgQrTemplate> page = repo.searchTemplates(cid, status, bType, kw, pageable);
        List<CfgQrTemplateDTO> dtos = page.getContent().stream().map(this::toDTO).toList();
        return new PageImpl<>(dtos, pageable, page.getTotalElements());
    }

    public List<CfgQrTemplateDTO> listTemplates(RequestContext context, Integer status) {
        Long cid = context.getCompanyId();
        List<CfgQrTemplate> list = (status != null)
                ? repo.findAllByCompanyIdAndStatusOrderByCreateDateDesc(cid, status)
                : repo.findAllByCompanyIdOrderByCreateDateDesc(cid);
        return list.stream().map(this::toDTO).toList();
    }

    public CfgQrTemplateDTO getById(RequestContext context, Long id) {
        CfgQrTemplate entity = repo.findById(id)
                .filter(t -> Objects.equals(t.getCompanyId(), context.getCompanyId()))
                .orElseThrow(() -> new EntityNotFoundException("QR Template not found with id: " + id));
        return toDTO(entity);
    }

    @Transactional
    public CfgQrTemplateDTO create(RequestContext context, CfgQrTemplateDTO req) {
        Long cid = context.getCompanyId();
        String requester = context.getRequester();
        Instant now = Instant.now();

        if (StringUtils.isBlank(req.getTemplateCode())) {
            throw new BusinessException("Template code is required");
        }
        if (StringUtils.isBlank(req.getTemplateName())) {
            throw new BusinessException("Template name is required");
        }
        if (StringUtils.isBlank(req.getBusinessType())) {
            throw new BusinessException("Business type is required");
        }

        repo.findByCompanyIdAndTemplateCode(cid, req.getTemplateCode().trim())
                .ifPresent(existing -> {
                    throw new BusinessException("Template code already exists: " + req.getTemplateCode());
                });

        String dataType = StringUtils.defaultIfBlank(req.getDataType(), req.getBusinessType().trim().toUpperCase());
        int status = (req.getStatus() != null) ? req.getStatus() : ApplicationConstants.STATUS_ACTIVE;

        CfgQrTemplate entity = CfgQrTemplate.builder()
                .companyId(cid)
                .templateCode(req.getTemplateCode().trim())
                .templateName(req.getTemplateName().trim())
                .businessType(req.getBusinessType().trim().toUpperCase())
                .dataType(dataType)
                .separatorChar(StringUtils.defaultIfBlank(req.getSeparatorChar(), "|"))
                .fieldsConfig(req.getFieldsConfig() != null ? req.getFieldsConfig() : Collections.emptyList())
                .paperSize(StringUtils.defaultIfBlank(req.getPaperSize(), "A4"))
                .paperWidth(req.getPaperWidth())
                .paperHeight(req.getPaperHeight())
                .labelWidth(req.getLabelWidth() != null ? req.getLabelWidth() : BigDecimal.valueOf(75.0))
                .labelHeight(req.getLabelHeight() != null ? req.getLabelHeight() : BigDecimal.valueOf(50.0))
                .labelGap(req.getLabelGap() != null ? req.getLabelGap() : BigDecimal.valueOf(3.0))
                .printQtyMode(StringUtils.defaultIfBlank(req.getPrintQtyMode(), "FIXED"))
                .defaultCopies(req.getDefaultCopies() != null ? req.getDefaultCopies() : 1)
                .description(req.getDescription())
                .isDefault(Boolean.TRUE.equals(req.getIsDefault()))
                .zone1Field(StringUtils.defaultIfBlank(req.getZone1Field(), "NONE"))
                .zone1CustomText(req.getZone1CustomText())
                .zone3Field(StringUtils.defaultIfBlank(req.getZone3Field(), "itemCode"))
                .qrSize(req.getQrSize())
                .qrPosition(StringUtils.defaultIfBlank(req.getQrPosition(), "LEFT"))
                .customDescription(req.getCustomDescription())
                .displayTextFields(req.getDisplayTextFields())
                .status(status)
                .version(1L)
                .createBy(requester)
                .createDate(now)
                .updateBy(requester)
                .modifiedDate(now)
                .build();

        if (Boolean.TRUE.equals(entity.getIsDefault())) {
            repo.unsetOtherDefaults(cid, entity.getBusinessType(), entity.getId());
        }

        CfgQrTemplate saved = repo.save(entity);
        return toDTO(saved);
    }

    @Transactional
    public CfgQrTemplateDTO update(RequestContext context, Long id, CfgQrTemplateDTO req) {
        Long cid = context.getCompanyId();
        String requester = context.getRequester();
        Instant now = Instant.now();

        CfgQrTemplate entity = repo.findById(id)
                .filter(t -> Objects.equals(t.getCompanyId(), cid))
                .orElseThrow(() -> new EntityNotFoundException("QR Template not found with id: " + id));

        if (StringUtils.isNotBlank(req.getTemplateName())) {
            entity.setTemplateName(req.getTemplateName().trim());
        }
        if (StringUtils.isNotBlank(req.getBusinessType())) {
            entity.setBusinessType(req.getBusinessType().trim().toUpperCase());
        }
        if (StringUtils.isNotBlank(req.getDataType())) {
            entity.setDataType(req.getDataType().trim());
        } else if (StringUtils.isNotBlank(req.getBusinessType())) {
            entity.setDataType(req.getBusinessType().trim().toUpperCase());
        }
        if (StringUtils.isNotBlank(req.getSeparatorChar())) {
            entity.setSeparatorChar(req.getSeparatorChar().trim());
        }
        if (req.getFieldsConfig() != null) {
            entity.setFieldsConfig(req.getFieldsConfig());
        }
        if (StringUtils.isNotBlank(req.getPaperSize())) {
            entity.setPaperSize(req.getPaperSize().trim());
        }
        if (req.getPaperWidth() != null) {
            entity.setPaperWidth(req.getPaperWidth());
        }
        if (req.getPaperHeight() != null) {
            entity.setPaperHeight(req.getPaperHeight());
        }
        if (req.getLabelWidth() != null) {
            entity.setLabelWidth(req.getLabelWidth());
        }
        if (req.getLabelHeight() != null) {
            entity.setLabelHeight(req.getLabelHeight());
        }
        if (req.getLabelGap() != null) {
            entity.setLabelGap(req.getLabelGap());
        }
        if (StringUtils.isNotBlank(req.getPrintQtyMode())) {
            entity.setPrintQtyMode(req.getPrintQtyMode().trim());
        }
        if (req.getDefaultCopies() != null) {
            entity.setDefaultCopies(req.getDefaultCopies());
        }
        if (req.getDescription() != null) {
            entity.setDescription(req.getDescription());
        }
        if (req.getIsDefault() != null) {
            entity.setIsDefault(req.getIsDefault());
            if (Boolean.TRUE.equals(req.getIsDefault())) {
                repo.unsetOtherDefaults(cid, entity.getBusinessType(), entity.getId());
            }
        }
        if (req.getStatus() != null) {
            entity.setStatus(req.getStatus());
            if (req.getStatus() == ApplicationConstants.STATUS_INACTIVE) {
                entity.setIsDefault(false);
            }
        }
        if (req.getZone1Field() != null) {
            entity.setZone1Field(req.getZone1Field().trim());
        }
        if (req.getZone1CustomText() != null) {
            entity.setZone1CustomText(req.getZone1CustomText());
        }
        if (req.getZone3Field() != null) {
            entity.setZone3Field(req.getZone3Field().trim());
        }
        if (req.getQrSize() != null) {
            entity.setQrSize(req.getQrSize());
        }
        if (req.getQrPosition() != null) {
            entity.setQrPosition(req.getQrPosition().trim());
        }
        if (req.getCustomDescription() != null) {
            entity.setCustomDescription(req.getCustomDescription());
        }
        if (req.getDisplayTextFields() != null) {
            entity.setDisplayTextFields(req.getDisplayTextFields());
        }

        entity.setUpdateBy(requester);
        entity.setModifiedDate(now);

        CfgQrTemplate saved = repo.save(entity);
        return toDTO(saved);
    }

    @Transactional
    public void delete(RequestContext context, Long id) {
        Long cid = context.getCompanyId();

        CfgQrTemplate entity = repo.findById(id)
                .filter(t -> Objects.equals(t.getCompanyId(), cid))
                .orElseThrow(() -> new EntityNotFoundException("QR Template not found with id: " + id));

        repo.delete(entity);
    }

    @Transactional
    public CfgQrTemplateDTO setDefault(RequestContext context, Long id) {
        Long cid = context.getCompanyId();
        String requester = context.getRequester();
        Instant now = Instant.now();

        CfgQrTemplate entity = repo.findById(id)
                .filter(t -> Objects.equals(t.getCompanyId(), cid))
                .orElseThrow(() -> new EntityNotFoundException("QR Template not found with id: " + id));

        repo.unsetOtherDefaults(cid, entity.getBusinessType(), entity.getId());
        entity.setIsDefault(true);
        entity.setStatus(ApplicationConstants.STATUS_ACTIVE);
        entity.setUpdateBy(requester);
        entity.setModifiedDate(now);

        CfgQrTemplate saved = repo.save(entity);
        return toDTO(saved);
    }

    private CfgQrTemplateDTO createVirtualDefaultTemplate(Long cid, String businessType) {
        List<QrFieldConfigDTO> defaultFields = getAvailableFields(businessType);
        List<Map<String, Object>> fieldsConfig = new ArrayList<>();
        for (QrFieldConfigDTO f : defaultFields) {
            Map<String, Object> map = new HashMap<>();
            map.put("key", f.getKey());
            map.put("label", f.getLabel());
            map.put("enabled", f.getEnabled());
            map.put("order", f.getOrder());
            fieldsConfig.add(map);
        }

        return CfgQrTemplateDTO.builder()
                .companyId(cid)
                .templateCode("DEFAULT_" + businessType)
                .templateName("Cấu hình mặc định " + businessType)
                .businessType(businessType)
                .dataType(businessType)
                .separatorChar("|")
                .fieldsConfig(fieldsConfig)
                .paperSize("A4")
                .paperWidth(BigDecimal.valueOf(210.0))
                .paperHeight(BigDecimal.valueOf(297.0))
                .labelWidth(BigDecimal.valueOf(75.0))
                .labelHeight(BigDecimal.valueOf(50.0))
                .labelGap(BigDecimal.valueOf(3.0))
                .printQtyMode("FIXED")
                .defaultCopies(1)
                .description("Cấu hình hệ thống mặc định")
                .isDefault(true)
                .status(ApplicationConstants.STATUS_ACTIVE)
                .build();
    }

    private CfgQrTemplateDTO toDTO(CfgQrTemplate entity) {
        if (entity == null) return null;
        return CfgQrTemplateDTO.builder()
                .id(entity.getId())
                .companyId(entity.getCompanyId())
                .templateCode(entity.getTemplateCode())
                .templateName(entity.getTemplateName())
                .businessType(entity.getBusinessType())
                .dataType(entity.getDataType())
                .separatorChar(entity.getSeparatorChar())
                .fieldsConfig(entity.getFieldsConfig())
                .paperSize(entity.getPaperSize())
                .paperWidth(entity.getPaperWidth())
                .paperHeight(entity.getPaperHeight())
                .labelWidth(entity.getLabelWidth())
                .labelHeight(entity.getLabelHeight())
                .labelGap(entity.getLabelGap())
                .printQtyMode(entity.getPrintQtyMode())
                .defaultCopies(entity.getDefaultCopies())
                .description(entity.getDescription())
                .isDefault(entity.getIsDefault())
                .status(entity.getStatus())
                .zone1Field(entity.getZone1Field())
                .zone1CustomText(entity.getZone1CustomText())
                .zone3Field(entity.getZone3Field())
                .qrSize(entity.getQrSize())
                .qrPosition(entity.getQrPosition())
                .customDescription(entity.getCustomDescription())
                .displayTextFields(entity.getDisplayTextFields())
                .createDate(entity.getCreateDate())
                .createBy(entity.getCreateBy())
                .modifiedDate(entity.getModifiedDate())
                .updateBy(entity.getUpdateBy())
                .build();
    }
}
