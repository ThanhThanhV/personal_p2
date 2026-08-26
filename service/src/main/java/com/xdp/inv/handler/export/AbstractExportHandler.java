package com.xdp.inv.handler.export;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.xdp.inv.dto.response.WarehouseResponse;
import com.xdp.inv.service.ItemService;
import com.xdp.inv.service.SiteService;
import com.xdp.inv.service.WarehouseLocationService;
import com.xdp.inv.service.WarehouseService;
import com.xdp.inv.service.external.ExecuteMdService;
import com.xdp.inv.utils.MapUtils;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.utils.MapperUtils;
import com.xdp.md.sdk.dto.UnitInfo;
import com.xdp.md.sdk.shared.EmployeeSharedService;
import com.xdp.md.sdk.shared.UnitSharedService;
import com.xdp.scm_inv.sdk.dto.*;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.DateUtils;
import com.xdp.scm_inv.sdk.utils.IdCollector;
import com.xdp.scm_po.sdk.api.SharedGrTransactionAPI;
import com.xdp.scm_po.sdk.dto.GrTransactionDTO;
import com.xdp.scm_so.sdk.api.SharedDoTransactionAPI;
import com.xdp.scm_so.sdk.dto.DoTransactionDTO;
import com.xdp.storage.share.dto.*;
import com.xdp.storage.share.external.AttachmentShareApi;
import com.xdp.user.share.UserService;
import com.xdp.workflow.sdk.service.WorkflowApi;
import io.vertx.core.json.JsonObject;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.ObjectUtils;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;

import java.time.Instant;
import java.util.*;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import java.util.stream.Stream;

@Slf4j
public abstract class AbstractExportHandler<H extends XDPBaseDTO, T extends BaseTransactionDTO> implements ExportHandler {

    @Value("${spring.application.name:scm-inv-service}")
    protected String application;

    protected final ObjectMapper mapper = new ObjectMapper();

    @Autowired
    protected ItemService itemService;

    @Autowired
    protected WarehouseService warehouseService;

    @Autowired
    protected WarehouseLocationService warehouseLocationService;

    @Autowired
    protected SiteService siteService;

    @Autowired
    protected UnitSharedService unitSharedService;

    @Autowired
    protected UserService userService;

    @Autowired
    protected SharedDoTransactionAPI sharedDoTransactionAPI;

    @Autowired
    protected SharedGrTransactionAPI sharedGrTransactionAPI;

    @Autowired
    protected ExecuteMdService executeMdService;

    @Autowired
    protected WorkflowApi workflowApi;

    @Autowired
    protected AttachmentShareApi attachmentShareApi;

    // @Autowired
    // protected AttachmentShareV2Api attachmentShareV2Api;

    @Autowired
    protected EmployeeSharedService employeeSharedService;

    @Override
    public ExportResult process(RequestContext context, ExportRequest request) {
        if (ObjectUtils.isEmpty(request) || ObjectUtils.isEmpty(request.getIds())) {
            throw new BusinessException(ApplicationConstants.ValidationCode.request_required);
        }

        // Loai ket xuat
        ApplicationConstants.ExportType exportType = ApplicationConstants.ExportType.fromValue(request.getExportType());

        ExportResult result = ExportResult.builder()
                .application(this.application)
                .refType(getTemplate().getValue())
                .build();

        List<Map<String, Object>> infos = new ArrayList<>();

        // Lay du lieu File
        AttachmentResponse attachmentResponse = getAttachment(context, exportType);

        // Lay du lieu Headers
        List<H> headers = getHeaders(context, request.getIds());

        // Lay du lieu dung chung
        ExportResponse<H> response = initData(context, headers);

        headers.forEach(header -> {
            List<Map<String, Object>> fillTransactions = new ArrayList<>();
            Map<String, Object> fillHeader = new HashMap<>();

            // Bind Header
            bindInfoHeader(context, fillHeader, header, response);

            // Bind Header Site
            String firstSiteCode = ObjectUtils.isNotEmpty(getTransactions(header)) ? getTransactions(header).get(0).getSiteCode() : null;
            bindInfoBusinessSite(fillHeader, firstSiteCode, response);

            // Bind Business Header
            bindInfoBusinessHeader(context, fillHeader, header, response);

            // Bind Business TransDate
            bindInfoBusinessTransDate(fillHeader, getTransDate(header), response);

            // Bind Business DocumentDate
            bindInfoBusinessDocumentDate(fillHeader, getDocumentDate(header), response);

            // Bind Business Workflow
            bindInfoBusinessWorkflow(context, fillHeader, getHeaderId(header), getEntityName(), getRootType());

            int count = 1;
            for (T transaction : getTransactions(header)) {
                Map<String, Object> fillTransaction = new HashMap<>();
                fillTransaction.put("no", count++);

                // Bind Business Site
                bindInfoBusinessSite(fillTransaction, transaction.getSiteCode(), response);

                // Bind Info transaction
                bindInfoTransaction(context, fillTransaction, header, transaction, response);

                // Bind Info Business Transaction
                bindInfoBusinessTransaction(context, fillTransaction, header, transaction, response);

                // Add du lieu
                fillTransactions.add(fillTransaction);
            }
            fillHeader.put("transactions", fillTransactions);

            log.info("---> Data Export Header: {}, Payload: {}", header.getCode(), JsonObject.mapFrom(fillHeader));

            // Clone File
            AttachmentActionResponse attachmentActionResponse = cloneAttachment(context, attachmentResponse, header.getId());

            // Xu ly Fill du lieu
            Map<String, Object> actionResult = actionFillAttachment(context, header.getId(), fillHeader, request.isToPdf(), attachmentActionResponse);
            infos.add(actionResult);
        });

        result.setInfos(infos);
        return result;
    }

    public AttachmentResponse getAttachment(RequestContext context, ApplicationConstants.ExportType exportType) {
        Map<String, Object> templateData = executeMdService.getTemplateDataByGroup(context, getTemplate().getValue(), exportType);

        if (ObjectUtils.isEmpty(templateData)) {
            throw new BusinessException(ApplicationConstants.ValidationCode.not_found_template);
        }

        String id = String.valueOf(MapUtils.getLong(templateData, "id"));
        String code = MapUtils.getString(templateData, "code");

        List<AttachmentResponse> attachmentResponses = attachmentShareApi.getByRefId(
                context.getCompanyId(), context.getRequester(), "ui-md", code, id
        );

        if (ObjectUtils.isEmpty(attachmentResponses)) {
            throw new BusinessException(ApplicationConstants.ValidationCode.not_found_file);
        }

        return attachmentResponses.getFirst();
    }

    public AttachmentActionResponse cloneAttachment(RequestContext context,
                                                    AttachmentResponse attachment,
                                                    Long headerId) {
        CloneAttachmentDTO cloneAttachmentDTO = new CloneAttachmentDTO();
        cloneAttachmentDTO.setSrcAttachment(buildAttachment(attachment));
        cloneAttachmentDTO.setTargetAttachment(buildAttachment(headerId));

        // Lay du lieu Clone
        List<AttachmentActionResponse> attachmentActionResponses = attachmentShareApi
                .clone(context.getCompanyId(), context.getRequester(), cloneAttachmentDTO);

        if (ObjectUtils.isEmpty(attachmentActionResponses)) {
            throw new BusinessException(ApplicationConstants.ValidationCode.not_found_file_clone);
        }
        return attachmentActionResponses.getFirst();
    }

    public Map<String, Object> actionFillAttachment(RequestContext context,
                                                    Long headerId,
                                                    Map<String, Object> data,
                                                    boolean toPdf,
                                                    AttachmentActionResponse attachment) {
        ActionRequest actionRequest = MapperUtils.map(attachment, ActionRequest.class);
        actionRequest.setCompanyId(context.getCompanyId());
        actionRequest.setRequester(context.getRequester());

        String locate = Optional.ofNullable(context.getLocale()).orElse("vi");

        Map<String, Object> props = new HashMap<>(data);
        actionRequest.setProps(props);
        actionRequest.setIds(Set.of(attachment.getId()));

        Set<String> actions = new HashSet<>(Set.of(ApplicationConstants.AttachmentAction.fill.name()));
        if (toPdf) {
            actions.addAll(Set.of(
                    ApplicationConstants.AttachmentAction.toPdf.name(),
                    ApplicationConstants.AttachmentAction.topdf.name()
            ));
        }
        actionRequest.setAction(actions);

        // Xu ly Fill file
        List<AttachmentResponse> responses = attachmentShareApi.action(
                context.getCompanyId(), context.getRequester(), locate, actionRequest
        );

        AttachmentResponse response = mapper.convertValue(responses.getFirst(), AttachmentResponse.class);
        if (ObjectUtils.isEmpty(response)) {
            throw new BusinessException(ApplicationConstants.ValidationCode.not_found_file_fill);
        }

        Map<String, Object> result = new HashMap<>();
        result.put("refId", headerId);
        result.put("attachmentId", response.getId());
        result.put("fileId", response.getFile().getId());

        return result;
    }

    public AttachmentRequest buildAttachment(AttachmentResponse attachment) {
        return AttachmentRequest.builder()
                .application(attachment.getApplication())
                .refType(attachment.getRefType())
                .refId(attachment.getRefId())
                .build();
    }

    public AttachmentRequest buildAttachment(Long headerId) {
        return AttachmentRequest.builder()
                .application(this.application)
                .refType(getTemplate().getValue())
                .refId(String.valueOf(headerId))
                .build();
    }

    private ExportResponse<H> initData(RequestContext context, List<H> headers) {
        if (ObjectUtils.isEmpty(headers)) {
            throw new BusinessException(ApplicationConstants.ValidationCode.request_required);
        }

        // Gom thong tin Id de tim kiem
        IdCollector idCollector = collectAllIds(headers);

        // Query song song du lieu
        ExportResponse<H> response = loadReferences(context, idCollector);

        // Gan du lieu Headers
        response.setHeaders(headers);

        return response;
    }

    private IdCollector collectAllIds(List<H> headers) {
        IdCollector result = new IdCollector();

        // HEADER
        for (H header : headers) {
            if (ObjectUtils.isNotEmpty(header.getCreateBy())) {
                result.addUserId(header.getCreateBy());
            }
            if (ObjectUtils.isNotEmpty(header.getUpdateBy())) {
                result.addUserId(header.getUpdateBy());
            }

            collectAllId(result, header);

            // TRANSACTION
            for (T transaction : getTransactions(header)) {
                if (ObjectUtils.isNotEmpty(transaction.getItemCode())) {
                    result.addItemCode(transaction.getItemCode());
                }
                if (ObjectUtils.isNotEmpty(transaction.getWarehouseCode())) {
                    result.addWarehouseCode(transaction.getWarehouseCode());
                }
                if (ObjectUtils.isNotEmpty(transaction.getSiteCode())) {
                    result.addSiteCode(transaction.getSiteCode());
                }
                if (ObjectUtils.isNotEmpty(transaction.getRefCode())) {
                    result.addRefCode(transaction.getRefCode());
                }
                if (ObjectUtils.isNotEmpty(transaction.getRefId())) {
                    result.addRefId(transaction.getRefId());
                }

                collectAllId(result, transaction);
            }
        }

        return result;
    }

    // Lay du lieu dung chung trong DB
    protected ExportResponse<H> loadReferences(
            RequestContext context,
            IdCollector idCollector
    ) {
        ExportResponse<H> response = new ExportResponse<>();

        try {
            // Lay danh sach Don vi tinh
            Map<String, UnitInfo> unitInfoMap = unitSharedService.getUnitByCompany(context.getCompanyId());
            response.setUnitInfoMap(unitInfoMap != null ? unitInfoMap : Collections.emptyMap());

            // Lay danh sach du lieu Item
            List<ItemDTO> items = ObjectUtils.isNotEmpty(idCollector.getItemCodes())
                    ? itemService.findByCodes(context, idCollector.getItemCodes())
                    : Collections.emptyList();
            response.setItemDTOMap(items.stream().collect(Collectors.toMap(
                    ItemDTO::getCode,
                    Function.identity(),
                    (existing, replacement) -> existing
            )));
            log.debug("----> Load {} items for export", response.getItemDTOMap());

            // Lay du lieu Warehouse
            List<WarehouseDTO> warehouses = ObjectUtils.isNotEmpty(idCollector.getWarehouseCodes())
                    ? warehouseService.findByCodes(context, idCollector.getWarehouseCodes())
                    : Collections.emptyList();
            response.setWarehouseDTOMap(warehouses.stream().collect(Collectors.toMap(
                    WarehouseDTO::getCode,
                    Function.identity(),
                    (existing, replacement) -> existing
            )));
            log.debug("----> Load {} warehouses for export", response.getWarehouseDTOMap());
            // Lay du lieu Site
            List<SiteDTO> sites = ObjectUtils.isNotEmpty(idCollector.getSiteCodes())
                    ? siteService.findByCodes(context, idCollector.getSiteCodes())
                    : Collections.emptyList();
            response.setSiteDTOMap(sites.stream().collect(Collectors.toMap(
                    SiteDTO::getCode,
                    Function.identity(),
                    (existing, replacement) -> existing
            )));
            log.debug("----> Load {} sites for export", response.getSiteDTOMap());
            // Additional
            loadAdditionalReferences(context, idCollector, response);

            // Lay du lieu nguoi dung
            if (ObjectUtils.isNotEmpty(idCollector.getUserIds())) {
                try {
                    Map<String, Map<String, Object>> userInfo = userService.getUserInfo(context.getCompanyId(), idCollector.getUserIds());
                    response.setUserInfoMap(userInfo != null ? userInfo : Collections.emptyMap());
                } catch (Exception e) {
                    log.error("---> Failed to load user info: ", e);
                }
            }

            // Lay du lieu cong ty
            try {
                Map<Long, Map<String, Object>> companyInfo = userService.getCompanies(context.getCompanyId(), Set.of(context.getCompanyId()));
                log.debug("----> Load {} companies for export", companyInfo != null ? companyInfo.size() : 0);
                response.setCompanyMap(companyInfo != null ? companyInfo : Collections.emptyMap());
            } catch (Exception e) {
                log.error("---> Failed to load company info: ", e);
            }

            return response;
        } catch (Exception e) {
            throw new BusinessException("---> Failed to load reference data: ", e);
        }
    }

    protected abstract void collectAllId(IdCollector idCollector, H header);

    protected abstract void collectAllId(IdCollector idCollector, T transaction);

    protected abstract Long getHeaderId(H header);

    protected abstract String getEntityName();

    protected abstract String getRootType();

    protected abstract Instant getTransDate(H header);

    protected abstract Instant getDocumentDate(H header);

//    protected abstract Long getProcessInstanceId(H header);

    protected abstract List<H> getHeaders(RequestContext context, Set<Long> ids);

    protected abstract List<T> getTransactions(H header);

    protected void bindInfoHeader(RequestContext context, Map<String, Object> data, H header, ExportResponse<H> response) {
        Map<String, Object> createBy = response.getUserInfoMap().getOrDefault(header.getCreateBy(), new HashMap<>());
        data.put("createBy", MapUtils.getString(createBy, "fullName", header.getCreateBy()));

        if (!Objects.equals(header.getCreateBy(), header.getUpdateBy())) {
            Map<String, Object> updateBy = response.getUserInfoMap().getOrDefault(header.getUpdateBy(), new HashMap<>());
            data.put("updateBy", MapUtils.getString(updateBy, "fullName", header.getUpdateBy()));
        }

        data.put("code", header.getCode());
        data.put("createDate", DateUtils.formatDate(header.getCreateDate(), DateUtils.PATTERN_DATE_FORMAT_DMY));
        data.put("modifiedDate", DateUtils.formatDate(header.getModifiedDate(), DateUtils.PATTERN_DATE_FORMAT_DMY));

        // Trang thai
        data.put("statusName", ApplicationConstants.CommonStatus.toText(header.getStatus()));

        // Cong ty
        Map<String, Object> company = safeGetMap(response.getCompanyMap(), header.getCompanyId());
        data.put("companyId", header.getCompanyId());
        data.put("companyName", MapUtils.getString(company, "name", StringUtils.EMPTY));

        // Thong tin nhan vien
        Map<String, Object> employeeInfo = employeeSharedService.getEmployeeInfo(context.getCompanyId(), header.getCreateBy());
        data.put("createByOrgName", MapUtils.getString(employeeInfo, "orgName", StringUtils.EMPTY));
    }

    protected abstract void bindInfoBusinessHeader(RequestContext context, Map<String, Object> data, H header, ExportResponse<H> response);

    protected void bindInfoBusinessSite(Map<String, Object> data, String siteCode, ExportResponse<H> response) {
        // Lay du lieu Site
        SiteDTO siteDTO = safeGet(response.getSiteDTOMap(), siteCode, SiteDTO::new);
        String code = siteDTO != null && ObjectUtils.isNotEmpty(siteDTO.getCode()) ? siteDTO.getCode() : siteCode;
        String name = siteDTO != null ? siteDTO.getName() : null;

        String displaySiteName = ObjectUtils.isNotEmpty(code) && ObjectUtils.isNotEmpty(name)
                ? String.format("%s - %s", code, name)
                : (ObjectUtils.isNotEmpty(name) ? name : (ObjectUtils.isNotEmpty(code) ? code : StringUtils.EMPTY));

        data.put("siteCode", Optional.ofNullable(code).orElse(StringUtils.EMPTY));
        data.put("siteName", displaySiteName);
        if (siteDTO != null && ObjectUtils.isNotEmpty(siteDTO.getAddress())) {
            data.put("siteAddress", siteDTO.getAddress());
        }
    }

    protected void bindInfoBusinessTransDate(Map<String, Object> data, Instant transDate, ExportResponse<H> response) {
        // Ngay nhan hang du kien
        data.put("transDate", safeFormatDate(transDate));
        data.put("transDateDay", DateUtils.getDay(transDate));
        data.put("transDateMonth", DateUtils.getMonth(transDate));
        data.put("transDateYear", DateUtils.getYear(transDate));
    }

    protected void bindInfoBusinessDocumentDate(Map<String, Object> data, Instant documentDate, ExportResponse<H> response) {
        // Ngay chung tu
        data.put("documentDate", safeFormatDate(documentDate));
        data.put("documentDateDay", DateUtils.getDay(documentDate));
        data.put("documentDateMonth", DateUtils.getMonth(documentDate));
        data.put("documentDateYear", DateUtils.getYear(documentDate));
    }

    @SuppressWarnings("unchecked")
    protected void bindInfoBusinessWorkflow(
            RequestContext context,
            Map<String, Object> data,
            Long id,
            String entityName,
            String rootType) {
        if (ObjectUtils.isEmpty(id) || StringUtils.isBlank(entityName) || StringUtils.isBlank(rootType)) {
            data.put("workflowInfos", Collections.emptyList());
            return;
        }

        // Call workflow service
        List<Map<String, Object>> workflowApiHistoryByApps = workflowApi.getHistoryByApp(context, id, entityName, rootType);
        Map<String, Object> workflow = ObjectUtils.isNotEmpty(workflowApiHistoryByApps)
                ? workflowApiHistoryByApps.getLast()
                : null;

        if (ObjectUtils.isEmpty(workflow)) {
            return;
        }

        List<Map<String, Object>> workflowInfos = new ArrayList<>();

        // process_key
        String processKey = MapUtils.getString(workflow, "processKey");

        // business_code
        Map<String, Object> wfData = (Map<String, Object>) workflow.get("data");
        String businessCode = extractBusinessCode(wfData);

        // Collect responsibleIds
        Set<String> responsibleIds = new HashSet<>();

        List<Map<String, Object>> activities = (List<Map<String, Object>>) workflow.get("activities");

        if (ObjectUtils.isEmpty(activities)) {
            return;
        }

        for (Map<String, Object> activity : activities) {
            List<Map<String, Object>> tasks = (List<Map<String, Object>>) activity.get("tasks");

            if (ObjectUtils.isEmpty(tasks)) {
                continue;
            }

            for (Map<String, Object> task : tasks) {
                String responsibleId = MapUtils.getString(task, "responsibleId");
                if (StringUtils.isNotBlank(responsibleId)) {
                    responsibleIds.add(responsibleId);
                }
            }
        }

        // Call user service
        Map<String, Map<String, Object>> userMap = Map.of();
        if (!responsibleIds.isEmpty()) {
            try {
                userMap = userService.getUserInfo(context.getCompanyId(), responsibleIds);
            } catch (Exception ignore) {

            }
        }

        // Map activities -> tasks
        for (Map<String, Object> activity : activities) {
            // build stateCode -> stateName map
            Map<String, String> stateMap = new HashMap<>();
            List<Map<String, Object>> states =
                    (List<Map<String, Object>>) activity.get("states");

            if (ObjectUtils.isNotEmpty(states)) {
                for (Map<String, Object> state : states) {
                    String code = MapUtils.getString(state, "code");
                    String name = MapUtils.getString(state, "name");
                    if (code != null) {
                        stateMap.put(code, name);
                    }
                }
            }

            List<Map<String, Object>> tasks = (List<Map<String, Object>>) activity.get("tasks");

            if (ObjectUtils.isEmpty(tasks)) {
                continue;
            }

            for (Map<String, Object> task : tasks) {
                Map<String, Object> wfInfo = new HashMap<>();

                wfInfo.put("businessCode", businessCode);
                wfInfo.put("processKey", processKey);
                wfInfo.put("taskName", MapUtils.getString(task, "name"));

                // close_on: epoch milli -> Instant
                Object closeOnObj = task.get("closeOn");
                if (closeOnObj instanceof Number number) {
                    Instant closeOn = Instant.ofEpochMilli(number.longValue());
                    wfInfo.put(
                            "closeOn",
                            DateUtils.formatDate(closeOn, DateUtils.PATTERN_DATE_FORMAT_DMY)
                    );
                } else {
                    wfInfo.put("closeOn", null);
                }

                // state_name
                String stateCode = MapUtils.getString(task, "state");
                wfInfo.put("stateName", stateMap.get(stateCode));

                // responsible
                String responsibleId = MapUtils.getString(task, "responsibleId");
                wfInfo.put("responsibleId", responsibleId);

                Map<String, Object> user = responsibleId != null ? userMap.get(responsibleId) : null;

                wfInfo.put("responsibleName", user != null ? MapUtils.getString(user, "fullName") : null);

                workflowInfos.add(wfInfo);
            }
        }
        data.put("workflowInfos", workflowInfos);
    }

    @SuppressWarnings("unchecked")
    private String extractBusinessCode(Map<String, Object> data) {
        if (data == null) return null;

        Map<String, Object> invHeader = (Map<String, Object>) data.get("inv_header");
        if (invHeader != null && invHeader.get("code") != null) {
            return invHeader.get("code").toString();
        }

        Map<String, Object> invAudit = (Map<String, Object>) data.get("inv_audit");
        if (invAudit != null && invAudit.get("code") != null) {
            return invAudit.get("code").toString();
        }

        return data.get("code") != null ? data.get("code").toString() : null;
    }

    protected void bindInfoTransaction(RequestContext context, Map<String, Object> data, H header, T transaction, ExportResponse<H> response) {
        // Lay du lieu hang hoa
        ItemDTO itemDTO = safeGet(response.getItemDTOMap(), transaction.getItemCode(), () -> null);
        String itemCode = (itemDTO != null && ObjectUtils.isNotEmpty(itemDTO.getCode())) ? itemDTO.getCode() : transaction.getItemCode();
        String itemName = (itemDTO != null && ObjectUtils.isNotEmpty(itemDTO.getName())) ? itemDTO.getName() : transaction.getItemName();
        data.put("itemCode", itemCode);
        data.put("itemName", itemName);

        // Lay du lieu Kho
        if (ObjectUtils.isNotEmpty(transaction.getWarehouseCode())) {
            WarehouseDTO warehouseDTO = safeGet(response.getWarehouseDTOMap(), transaction.getWarehouseCode(), () -> null);
            String warehouseCode = (warehouseDTO != null && ObjectUtils.isNotEmpty(warehouseDTO.getCode())) ? warehouseDTO.getCode() : transaction.getWarehouseCode();
            String warehouseName = (warehouseDTO != null && ObjectUtils.isNotEmpty(warehouseDTO.getName())) ? warehouseDTO.getName() : transaction.getWarehouseName();
            data.put("warehouseCode", warehouseCode);
            data.put("warehouseName", warehouseName);
        }

        // Lay du lieu Site
        if (ObjectUtils.isNotEmpty(transaction.getSiteCode())) {
            SiteDTO siteDTO = safeGet(response.getSiteDTOMap(), transaction.getSiteCode(), () -> null);
            String siteCode = (siteDTO != null && ObjectUtils.isNotEmpty(siteDTO.getCode())) ? siteDTO.getCode() : transaction.getSiteCode();
            String siteName = (siteDTO != null && ObjectUtils.isNotEmpty(siteDTO.getName())) ? siteDTO.getName() : transaction.getSiteName();
            data.put("siteCode", siteCode);
            data.put("siteName", siteName);
            if (siteDTO != null && ObjectUtils.isNotEmpty(siteDTO.getAddress())) {
                data.put("siteAddress", siteDTO.getAddress());
            }
        }

        // Lay du lieu don vi tinh
        UnitInfo unitInfo = safeGet(response.getUnitInfoMap(), transaction.getUnit(), () -> null);
        String unitCode = (unitInfo != null && ObjectUtils.isNotEmpty(unitInfo.getCode())) ? unitInfo.getCode() : transaction.getUnit();
        String unitName = (unitInfo != null && ObjectUtils.isNotEmpty(unitInfo.getName())) ? unitInfo.getName() : null;
        data.put("unitCode", unitCode);
        data.put("unitName", unitName);

        // Tham chieu
        data.put("refHeaderCode", ObjectUtils.isNotEmpty(transaction.getRefHeaderCode()) ? transaction.getRefHeaderCode() : StringUtils.EMPTY);

        // So luong
        data.put("quantity", ObjectUtils.isNotEmpty(transaction.getQuantity()) ? transaction.getQuantity() : StringUtils.EMPTY);
    }

    protected abstract void bindInfoBusinessTransaction(RequestContext context, Map<String, Object> data, H header, T transaction, ExportResponse<H> response);

    protected abstract void loadAdditionalReferences(
            RequestContext context,
            IdCollector idCollector,
            ExportResponse<H> response
    );

    protected Map<String, Object> safeGetMap(Map<Long, Map<String, Object>> source, Long id) {
        return id == null ? Collections.emptyMap() : source.getOrDefault(id, Collections.emptyMap());
    }

    protected <K, V> V safeGet(
            Map<K, V> map,
            K key,
            Supplier<V> defaultSupplier
    ) {
        if (map == null || key == null) {
            return defaultSupplier.get();
        }
        return map.getOrDefault(key, defaultSupplier.get());
    }

    protected String safeFormatDate(Instant date, String pattern) {
        return date == null
                ? StringUtils.EMPTY
                : DateUtils.formatDate(date, pattern);
    }

    protected String safeFormatDate(Instant date) {
        return safeFormatDate(date, DateUtils.PATTERN_DATE_FORMAT_DMY);
    }

    protected Map<String, WarehouseResponse> getWarehousePathMap(RequestContext context, IdCollector idCollector) {
        if (ObjectUtils.isEmpty(idCollector.getLocationCodes())) {
            return Map.of();
        }
        try (Stream<WarehouseResponse> stream = warehouseLocationService.findWarehouseByCodes(
                context, idCollector.getLocationCodes())) {
            return stream.collect(Collectors.toMap(
                    res -> ObjectUtils.isNotEmpty(res.getLocationCode()) ? res.getLocationCode() : res.getCode(),
                    Function.identity(),
                    (a, b) -> a
            ));
        }
    }

    protected Map<Long, DoTransactionDTO> getDoTransactionMap(RequestContext context, IdCollector idCollector) {
        if (ObjectUtils.isEmpty(idCollector.getRefIds())) {
            return Map.of();
        }

        return Optional.ofNullable(
                        sharedDoTransactionAPI.getByIds(
                                context,
                                idCollector.getRefIds()
                        )
                )
                .orElseGet(List::of)
                .stream()
                .filter(Objects::nonNull)
                .collect(Collectors.toMap(
                        DoTransactionDTO::getId,
                        Function.identity(),
                        (a, b) -> a
                ));
    }

    protected Map<Long, GrTransactionDTO> getGrTransactionMap( RequestContext context, IdCollector idCollector) {
        if (ObjectUtils.isEmpty(idCollector.getRefIds())) {
            return Map.of();
        }

        return Optional.ofNullable(
                        sharedGrTransactionAPI.getByIds(
                                context,
                                idCollector.getRefIds()
                        )
                )
                .orElseGet(List::of)
                .stream()
                .filter(Objects::nonNull)
                .collect(Collectors.toMap(
                        GrTransactionDTO::getId,
                        Function.identity(),
                        (a, b) -> a
                ));
    }

}
