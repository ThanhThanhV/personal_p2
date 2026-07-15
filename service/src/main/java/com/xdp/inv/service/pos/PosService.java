package com.xdp.inv.service.pos;

import com.xdp.inv.dto.md.CurrencyDTO;
import com.xdp.lib.utils.MapperUtils;
import com.xdp.scm_inv.sdk.dto.pos.DoDetailsDTO;
import com.xdp.scm_inv.sdk.dto.pos.DoHeaderDTO;
import com.xdp.scm_inv.sdk.dto.pos.DoPaymentDTO;
import com.xdp.scm_inv.sdk.dto.pos.PosEventConstants;
import com.xdp.scm_inv.sdk.dto.pos.PosEventMessage;
import com.xdp.inv.model.Category;
import com.xdp.inv.model.Item;
import com.xdp.inv.model.ItemExchange;
import com.xdp.inv.model.Warehouse;
import com.xdp.inv.model.pos.DoDetails;
import com.xdp.inv.model.pos.DoHeader;
import com.xdp.inv.model.pos.DoPayment;
import com.xdp.inv.repository.*;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.md.sdk.dto.UnitDTO;
import com.xdp.md.sdk.dto.crm.CustomerDTO;
import com.xdp.md.sdk.dto.erp.PaymentMethodDTO;
import com.xdp.md.sdk.dto.erp.SegmentValueDTO;
import com.xdp.md.sdk.dto.erp.TaxDTO;
import com.xdp.lib.exceptions.EntityNotFoundException;
import com.xdp.lib.utils.Constants;
import com.xdp.scm_inv.sdk.dto.pos.DoHeaderLogDto;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.ObjectUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.math.BigDecimal;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import com.xdp.inv.model.pos.DoHeaderLog;

@Slf4j
@Service
@RequiredArgsConstructor
public class PosService {
    private final DoHeaderLogService doHeaderLogService;
    private final DoHeaderRepo doHeaderRepo;
    private final DoDetailsRepo detailsRepo;
    private final DoPaymentRepo doPaymentRepo;
    private final ErpMdModuleService erpMdModuleService;
    private final SoModuleService soModuleService;
    private final DoProducerService doProducerService;
    private final ItemRepo itemRepo;
    private final WarehouseRepo warehouseRepo;
    private final ItemExchangeRepo itemExchangeRepo;
    private final DoHeaderLogRepo doHeaderLogRepo;
    private final ObjectMapper objectMapper;
    private final CategoryRepo categoryRepo;

    @Transactional
    public DoHeaderDTO create(Long cid, String uid, DoHeaderDTO request) throws Exception {
        // 1. Xác định CREATE hay UPDATE trước để ghi log đúng type
        DoHeader doHeader = doHeaderRepo.findByCompanyIdAndBillId(cid, request.getBillId()).orElse(null);
        String actionType = doHeader == null ? PosEventConstants.EVENT_CREATE : PosEventConstants.EVENT_UPDATE;

        // 2. LUÔN log request trước khi xử lý (trong transaction riêng)
        String requestId = doHeaderLogService.logRequest(cid, uid, request, actionType);

        try {
            // 3. Validation
            if (ObjectUtils.isEmpty(request.getDetails())) {
                throw new BusinessException("Danh sách hàng hóa không được để trống");
            }

            // 4. Xử lý logic chính
            String message = setDataPOSV2(cid, uid, request);
            if (message != null) {
                throw new BusinessException(message);
            }
            boolean update = false;
//            DoHeaderOldDto doHeaderOldDto = new DoHeaderOldDto();
            if (doHeader == null) {
                doHeader = DoHeader.of(request);
                doHeader.setId(null);
            } else {
                if (PosEventConstants.INTEGRATION_STATUS_CANCELLED.equals(doHeader.getState())) {
                    throw new BusinessException("Mã billId này đã bị hủy: " + request.getBillId());
                }
                if (PosEventConstants.STATE_APPROVED.equals(doHeader.getState())) {
                    throw new BusinessException("Mã billId này đã được duyệt không được phép cập nhật: " + request.getBillId());
                }
//                throw new BusinessException("4012", "Đã tồn tại mã billId: " + doHeader.getBillId() + " chức năng hiện không cho phép cập nhật!");

                // revet lại data trước khi cập nhật
//                try {
//                    List<ArTransHeaderShareDto> arTransHeaderShareDtos = erpAccountingService.getListByDo(cid, uid, doHeader.getId().toString());
//                    // Kiểm tra nếu có bất kỳ record nào có transStage = 3
//                    boolean hasApprovedPayment = arTransHeaderShareDtos.stream().anyMatch(dto -> dto.getTransStage() != null && dto.getTransStage() == 3);
//
//                    if (hasApprovedPayment) {
//                        throw new BusinessException("Không thể cập nhật. Thanh toán đã được duyệt.");
//                    }
//                    List<Long> arIds = arTransHeaderShareDtos.stream().map(ArTransHeaderShareDto::getId).toList();
//                    doHeaderOldDto.setArIds(arIds);
//                } catch (Exception e) {
//                    throw new BusinessException("Xảy ra lỗi xử lý lại data đơn bán háng trước đó trước: " + e.getMessage());
//                }
//                 Cập nhật tất cả các trường từ request
                doHeader.setDoCode(request.getDoCode());
                doHeader.setDoName(request.getDoName());
                doHeader.setBillId(request.getBillId());
                doHeader.setCustomerId(request.getCustomerId());
                doHeader.setDeliDate(request.getDeliDate());
                doHeader.setDeliReqDate(request.getDeliReqDate());
                doHeader.setDoStage(request.getDoStage());
                doHeader.setSoType(request.getSoType());
                doHeader.setModule(request.getModule());
                doHeader.setFuncType(request.getFuncType());
                doHeader.setRefId(request.getRefId());
                doHeader.setCurrencyId(request.getCurrencyId());
                doHeader.setCurrencyCode(request.getCurrencyCode());
                doHeader.setCustomerCode(request.getCustomerCode());
                doHeader.setDescription(request.getDescription());
                doHeader.setCenterId(request.getCenterId());
                doHeader.setObjectType(request.getObjectType());
                doHeader.setIsReturn(request.getIsReturn());
                doHeader.setProcessInstanceId(request.getProcessInstanceId());
                doHeader.setState(request.getState());
                doHeader.setInvoiceDate(request.getInvoiceDate());
                doHeader.setInvoiceSerial(request.getInvoiceSerial());
                doHeader.setInvoiceFormat(request.getInvoiceFormat());
                doHeader.setInvoiceNo(request.getInvoiceNo());
                doHeader.setSegmentValueId(request.getSegmentValueId());
                update = true;
                // 1. Lấy danh sách DoDetails hiện có từ database
//                List<DoDetails> existingDetails = detailsRepo.findByCompanyIdAndDoId(cid, doHeader.getId());
//                doHeaderOldDto.setDoHeader(doHeader);
//                doHeaderOldDto.setCid(cid);
//                doHeaderOldDto.setUid(uid);
//                doHeaderOldDto.setDetails(existingDetails);
            }

            doHeader.setFuncType(21);
            doHeader.setCompanyId(cid);
            doHeader.setCreateBy(uid);
            doHeader.setUpdateBy(uid);

            // cập nhật tổng tiền hàng
            setPriceByDetail(doHeader, request.getDetails());
            doHeader.setWarehouseStatus("PENDING");
            doHeader.setInvoiceStatus("PENDING");
            doHeader.setPaymentStatus("PENDING");
            doHeader.setBomStatus("PENDING");
            doHeader.setState("PENDING");
            doHeader = doHeaderRepo.save(doHeader);

            // Xử lý DoDetails
            if (request.getDetails() != null) {
                DoHeader finalDoHeader = doHeader;


                // 1. Lấy danh sách DoDetails hiện có từ database
                List<DoDetails> existingDetails = detailsRepo.findByCompanyIdAndDoId(cid, finalDoHeader.getId());

                // 2. Lấy danh sách ID từ request (để xác định record nào cần giữ lại)
                Set<Long> requestDetailIds = request.getDetails().stream().map(DoDetailsDTO::getId).filter(Objects::nonNull).collect(Collectors.toSet());

                // 3. XÓA: Tìm và xóa các records không có trong request
                List<DoDetails> detailsToDelete = existingDetails.stream().filter(detail -> !requestDetailIds.contains(detail.getId())).collect(Collectors.toList());

                if (!detailsToDelete.isEmpty()) {
                    detailsRepo.deleteAll(detailsToDelete);
                }

                // 4. THÊM/SỬA: Xử lý các records từ request
                var doDetailsList = request.getDetails().stream().map(doDetailsDTO -> {

                    DoDetails doDetails;

                    if (doDetailsDTO.getId() != null) {
                        // SỬA: Tìm record hiện có và cập nhật
                        doDetails = existingDetails.stream().filter(d -> d.getId().equals(doDetailsDTO.getId())).findFirst().orElse(new DoDetails());

                        // Cập nhật các trường từ DTO
                        doDetails.setItemCode(doDetailsDTO.getItemCode());
                        doDetails.setCenterId(doDetailsDTO.getCenterId());
                        doDetails.setInvOrganizationId(doDetailsDTO.getInvOrganizationId());
                        doDetails.setConvertUnitId(doDetailsDTO.getConvertUnitId());
                        doDetails.setConvertUnitCode(doDetailsDTO.getConvertUnitCode());
                        doDetails.setGift(doDetailsDTO.getGift());
                        doDetails.setQuantity(doDetailsDTO.getQuantity());
                        doDetails.setDiscount(doDetailsDTO.getDiscount());
                        doDetails.setDiscountAmt(doDetailsDTO.getDiscountAmt());
                        doDetails.setUnitPrice(doDetailsDTO.getUnitPrice());
                        doDetails.setPrice(doDetailsDTO.getPrice());
                        doDetails.setTaxId(doDetailsDTO.getTaxId());
                        doDetails.setTaxAmount(doDetailsDTO.getTaxAmount());
                        doDetails.setTotalPrice(doDetailsDTO.getTotalPrice());
                        doDetails.setDoId(doDetailsDTO.getDoId());
                        doDetails.setLotCode(doDetailsDTO.getLotCode());
                        doDetails.setLotItemId(doDetailsDTO.getLotItemId());
                        doDetails.setPositionId(doDetailsDTO.getPositionId());
                        doDetails.setValuationClassId(doDetailsDTO.getValuationClassId());
                        doDetails.setTotalPriceFromTax(doDetailsDTO.getTotalPriceFromTax());
                        doDetails.setProfitCenter(doDetailsDTO.getProfitCenter());
                        doDetails.setIndexItem(doDetailsDTO.getIndexItem());
                        doDetails.setItemConvertUnitQuantity(doDetailsDTO.getItemConvertUnitQuantity());
                    } else {
                        // THÊM: Tạo record mới
                        doDetails = DoDetails.of(cid, uid, doDetailsDTO);
                        doDetails.setId(null);
                    }
                    doDetails.setCompanyId(cid);
                    doDetails.setUpdateBy(uid);
                    doDetails.setCreateBy(uid);
                    doDetails.setDoId(finalDoHeader.getId());
                    return doDetails;
                }).collect(Collectors.toList());

                detailsRepo.saveAll(doDetailsList);
            }

            // Xử lý DoPayment
            if (request.getPayment() != null) {
                DoHeader finalDoHeader = doHeader;
                Map<String, PaymentMethodDTO> methodDTOMap = erpMdModuleService.listPaymentMethods(cid, uid).stream().collect(Collectors.toMap(PaymentMethodDTO::getPaymentCode, Function.identity(), (existing, replacement) -> existing));

                // 1. Lấy danh sách DoPayment hiện có từ database
                List<DoPayment> existingPayments = doPaymentRepo.findByCompanyIdAndDoId(cid, finalDoHeader.getId());

                // 2. Lấy danh sách ID từ request (để xác định record nào cần giữ lại)
                Set<Long> requestPaymentIds = request.getPayment().stream().map(DoPaymentDTO::getId).filter(Objects::nonNull).collect(Collectors.toSet());

                // 3. XÓA: Tìm và xóa các records không có trong request
                List<DoPayment> paymentsToDelete = existingPayments.stream().filter(payment -> !requestPaymentIds.contains(payment.getId())).collect(Collectors.toList());

                if (!paymentsToDelete.isEmpty()) {
                    doPaymentRepo.deleteAll(paymentsToDelete);
                }

                // 4. THÊM/SỬA: Xử lý các records từ request
                var doPaymentsList = request.getPayment().stream().map(doPaymentDTO -> {
                    if (Objects.isNull(doPaymentDTO.getPaymentMethod())) {
                        throw new BusinessException("Trường paymentMethod không được để trống");
                    }
                    PaymentMethodDTO paymentMethodDTO = methodDTOMap.get(doPaymentDTO.getPaymentMethod());
                    if (paymentMethodDTO == null) {
                        throw new BusinessException("Mã thanh toán không tồn tại paymentMethod: " + doPaymentDTO.getPaymentMethod());
                    }

                    DoPayment doPayment;
                    if (doPaymentDTO.getId() != null) {
                        // SỬA: Tìm record hiện có và cập nhật
                        doPayment = existingPayments.stream().filter(p -> p.getId().equals(doPaymentDTO.getId())).findFirst().orElse(new DoPayment());

                        // Cập nhật các trường từ DTO - cần bổ sung các trường theo DoPaymentDTO
                        doPayment.setPaymentAmt(doPaymentDTO.getPaymentAmt());
                        doPayment.setPaymentMethod(doPaymentDTO.getPaymentMethod());
                        doPayment.setPaymentMethodId(paymentMethodDTO.getId());

                    } else {
                        // THÊM: Tạo record mới
                        doPayment = new DoPayment();
                        doPayment.setPaymentAmt(doPaymentDTO.getPaymentAmt());
                        doPayment.setPaymentMethod(doPaymentDTO.getPaymentMethod());
                        doPayment.setPaymentMethodId(paymentMethodDTO.getId());
                    }
                    doPayment.setCompanyId(cid);
                    doPayment.setUpdateBy(uid);
                    doPayment.setCreateBy(uid);
                    doPayment.setDoId(finalDoHeader.getId());
                    return doPayment;
                }).collect(Collectors.toList());
                doPaymentRepo.saveAll(doPaymentsList);
            }

            DoHeaderDTO finalDTO = convertToFullDTO(cid, doHeader);

            // create() chỉ lưu DB và trả về — KHÔNG gửi Kafka.
            // Kafka event sẽ được gửi khi approve() được gọi.
            doHeaderLogService.logSuccess(requestId, doHeader.getId());
            return finalDTO;

        } catch (Exception e) {
            // 5. THẤT BẠI: Log error trong transaction riêng
            String errorMessage = e.getMessage();
            doHeaderLogService.logFailure(requestId, errorMessage, request);
            throw e;
        }
    }

    private Map<String, Long> getCustomerCodeInfo(Long cid, String uid) {
        List<CustomerDTO> customerDTOS = erpMdModuleService.listCustomer(cid, uid);
        return collectToMap(customerDTOS, CustomerDTO::getAccountCode, CustomerDTO::getId);
    }

    private Map<String, Long> getSoTypeInfo(Long cid, String uid) {
        List<Map<String, Object>> soTypes = soModuleService.listSoType(cid, uid);

        return soTypes.stream()
                .filter(map -> map.get("code") != null && map.get("id") != null)
                .collect(Collectors.toMap(
                        map -> map.get("code").toString(),
                        map -> Long.parseLong(map.get("id").toString()),
                        (existing, replacement) -> existing
                ));
    }

    private Map<String, Long> getCurrencyCodeInfo(Long cid, String uid) {
        List<CurrencyDTO> result = erpMdModuleService.listCurrency(cid, uid);
        return collectToMap(result, CurrencyDTO::getCode, CurrencyDTO::getId);
    }

    private Map<String, Long> getUnitInfo(Long cid, String uid) {
        List<UnitDTO> result = erpMdModuleService.getListUnit(cid, uid);
        return collectToMap(result, UnitDTO::getCode, UnitDTO::getId);
    }

    private Map<String, Long> getTaxCodeInfo(Long cid, String uid) {
        List<TaxDTO> result = erpMdModuleService.listTax(cid, uid);
        return collectToMap(result, TaxDTO::getTaxCode, TaxDTO::getId);
    }

    public <T, K, V> Map<K, V> collectToMap(List<T> items, Function<T, K> keyMapper, Function<T, V> valueMapper) {
        if (ObjectUtils.isEmpty(items)) {
            return new HashMap<>();
        }
        return items.stream().collect(Collectors.toMap(keyMapper, valueMapper, (existing, replacement) -> existing));
    }

    public <T, K, V> Map<K, V> collectToMap(Collection<T> items, Function<T, K> keyMapper, Function<T, V> valueMapper) {
        if (ObjectUtils.isEmpty(items)) {
            return new HashMap<>();
        }
        return items.stream().collect(Collectors.toMap(keyMapper, valueMapper, (existing, replacement) -> existing));
    }

    private Long getIdOrThrow(Map<String, Long> map, String code, String errorCode, String errorMessage) {
        Long id = map.get(code);
        if (id == null) {
            throw new BusinessException(errorCode, errorMessage);
        }
        return id;
    }


    public String setDataPOSV2(Long cid, String uid, DoHeaderDTO request) {
        Map<String, Long> customerMap = getCustomerCodeInfo(cid, uid);
        Map<String, Long> soTypeMap = getSoTypeInfo(cid, uid);
        Map<String, Long> currencyMap = getCurrencyCodeInfo(cid, uid);

        request.setCustomerId(getIdOrThrow(customerMap, request.getCustomerCode(), "ERR-4011", "Mã khách hàng không hợp lệ"));
        request.setSoType(getIdOrThrow(soTypeMap, request.getSoTypeCode(), "ERR-4011", "Mã loại đơn hàng không hợp lệ"));
        request.setCurrencyId(getIdOrThrow(currencyMap, request.getCurrencyCode(), "ERR-4011", "Mã tiền không hợp lệ"));
        request.setObjectType(1);
        request.setRefId(null);

//        Map<Long, Item> itemDTOS = erpMdModuleService.getAllItem(cid, uid);
        Map<Long, Item> itemDTOS = itemRepo.findByCompanyId(cid)
                .stream()
                .collect(Collectors.toMap(
                        item -> item.getId(), // Key
                        item -> item,         // Value
                        (existing, replacement) -> existing
                ));
        Map<String, Long> itemMap = new ConcurrentHashMap<>();
        Map<String, Item> itemMapObject = new ConcurrentHashMap<>();
        Map<Long, Item> longItemMap = new ConcurrentHashMap<>();
        itemDTOS.values().parallelStream().forEach(item -> {
            itemMapObject.put(item.getCode(), item);
            longItemMap.put(item.getId(), item);
            itemMap.put(item.getCode(), item.getId());
        });
//        Map<String, Long> invOrgMap = erpMdModuleService.listInvOrganization(cid, uid).parallelStream().collect(Collectors.toMap(InvOrganizationDTO::getInvOrganizationCode, InvOrganizationDTO::getId));
        Map<String, Long> invOrgMap = warehouseRepo.findByCompanyId(cid)
                .stream()
                .collect(Collectors.toMap(
                        Warehouse::getCode, // Key
                        Warehouse::getId,         // Value
                        (existing, replacement) -> existing
                ));

//        Map<Long, List<ItemConvertUnitDTO>> convertUnitMap = erpMdModuleService.getAllItemConvertUnit(cid, uid, ENTITY_ACTIVE).stream().filter(x -> x.getItemCode() != null && x.getConvertUnitId() != null).collect(Collectors.groupingBy(ItemConvertUnitDTO::getItemId, Collectors.toList()));

        Map<String, List<ItemExchange>> convertUnitMap = itemExchangeRepo.findByCompanyId(cid)
                .stream()
                .filter(x -> x.getItemCode() != null && x.getFromUnit() != null)
                .collect(Collectors.groupingBy(ItemExchange::getItemCode, Collectors.toList()));

        Map<String, Long> unitMap = getUnitInfo(cid, uid);
        Map<String, Long> taxMap = getTaxCodeInfo(cid, uid);
        List<SegmentValueDTO> segmentValueList = erpMdModuleService.listSegmentValueAll(cid, uid);
//        Map<String, Long> segmentValueMap = segmentValueList.parallelStream().filter(e -> e.getSegmentId() != null && e.getSegmentId().equals(1L) && ("Ginza Sushi Ichi".equals(e.getSegmentValueName()) || "Mellow six".equals(e.getSegmentValueName()))).collect(Collectors.toMap(SegmentValueDTO::getSegmentValueName, SegmentValueDTO::getId, (existing, replacement) -> existing));
        Map<String, Long> segmentValueMap = segmentValueList.parallelStream()
                .collect(Collectors.toMap(SegmentValueDTO::getSegmentValueCode, SegmentValueDTO::getId, (existing, replacement) -> existing));

        // Loại hàng hóa thuộc 4 loại này FG001, FG002, TPDU001, TPDV001 thì ko tính kho
        Set<Long> ignoredGoodsTypeIds = categoryRepo.findByCompanyIdAndType(cid, "goods-type")
                .stream()
                .filter(c -> c.getCode() != null && PosEventConstants.IGNORED_GOODS_TYPE_CODES.contains(c.getCode()))
                .map(Category::getId)
                .collect(Collectors.toSet());

        StringBuilder errorMessage = new StringBuilder();
        for (DoDetailsDTO doDetailsDTO : request.getDetails()) {

            // map data trung gian mã code của v1 - v2
            if (doDetailsDTO.getTaxCode() != null && doDetailsDTO.getTaxCode().equals("8")) {
                doDetailsDTO.setTaxCode("DR_VAT8");
            }
            if (doDetailsDTO.getTaxCode() != null && doDetailsDTO.getTaxCode().equals("5")) {
                doDetailsDTO.setTaxCode("DR_VAT5");
            }
            if (doDetailsDTO.getTaxCode() != null && doDetailsDTO.getTaxCode().equals("10")) {
                doDetailsDTO.setTaxCode("DR_VAT10");
            }
            if (doDetailsDTO.getProfitCenterCode() != null && doDetailsDTO.getProfitCenterCode().equals("Ginza Sushi Ichi")) {
                doDetailsDTO.setProfitCenterCode("GSI");
            }
            if (doDetailsDTO.getProfitCenterCode() != null && doDetailsDTO.getProfitCenterCode().equals("Mellow six")) {
                doDetailsDTO.setProfitCenterCode("MS");
            }

            // Validate itemId
            Long itemId = itemMap.get(doDetailsDTO.getItemCode());
            if (itemId != null) {
                doDetailsDTO.setItemId(itemId);
            } else {
                errorMessage.append("Mã HHVT không hợp lệ: ").append(doDetailsDTO.getItemCode()).append("; ");
                doDetailsDTO.setDetailError("ERR-4011: Mã HHVT không hợp lệ :" + doDetailsDTO.getItemCode());
                continue;
            }

            Item item = longItemMap.get(doDetailsDTO.getItemId());
            Long goodsTypeId = item != null ? item.getGoodsTypeId() : null;

            if (goodsTypeId == null) {
                throw new BusinessException("Không tìm thấy nhóm hàng hóa của itemCode: " + doDetailsDTO.getItemCode());
            }

            // Loại FG001, FG002, TPDU001, TPDV001 => không validate kho
            if (!ignoredGoodsTypeIds.contains(goodsTypeId)) {
                // Validate invOrganizationId
                String billId = request.getBillId();
                String prefix = "";
                if (billId != null) {
                    int dashIndex = billId.indexOf("-");
                    if (dashIndex > 0) {
                        prefix = billId.substring(0, dashIndex);
                    }
                }

                String invOrgCode = "";
                String itemCode = doDetailsDTO.getItemCode();
                if (itemCode != null) {
                    if (PosEventConstants.MELLOW_SIX.equals(prefix)) { // MELLOW_SIX ("5020")
                        if (itemCode.toUpperCase().startsWith("F")) {
                            invOrgCode = "ML00000102"; // Kho bếp Mellow SiX
                        } else if (itemCode.toUpperCase().startsWith("B")) {
                            invOrgCode = "ML00000101"; // Kho bếp Kho Bar
                        }
                    } else if (PosEventConstants.GIZA_CODE.equals(prefix)) { // GIZA_CODE ("5018")
                        if (itemCode.toUpperCase().startsWith("B")) {
                            invOrgCode = "ML00000103"; // Kho sake
                        } else if (itemCode.toUpperCase().startsWith("F")) {
                            invOrgCode = "GZ00000101"; // Kho Sushi Ichi
                        }
                    }
                }

                if (invOrgCode.isEmpty()) {
                    errorMessage.append("Không tìm thấy mã kho của item ").append(doDetailsDTO.getItemCode());
                    doDetailsDTO.setDetailError("ERR-4011: Không tìm thấy mã kho của item " + doDetailsDTO.getItemCode());
                    continue;
                }

                Long invOrganizationId = invOrgMap.get(invOrgCode);
                if (invOrganizationId != null) {
                    doDetailsDTO.setInvOrganizationId(invOrganizationId);
                } else {
                    errorMessage.append("Không tìm thấy mã kho ").append(invOrgCode);
                    doDetailsDTO.setDetailError("ERR-4011: Không tìm thấy mã kho " + invOrgCode);
                    continue;
                }
            }

            // Validate taxId
            Long taxId = taxMap.get(doDetailsDTO.getTaxCode());
            if (taxId != null) {
                doDetailsDTO.setTaxId(taxId);
            } else {
                errorMessage.append("Mã thuế không hợp lệ: ").append(doDetailsDTO.getTaxCode()).append(" của item (").append(doDetailsDTO.getItemCode()).append(") ").append("; ");
                doDetailsDTO.setDetailError("ERR-4011: Mã thuế không hợp lệ " + doDetailsDTO.getTaxCode());
                continue;
            }

            if (doDetailsDTO.getTaxAmount() == null) {
//                errorMessage.append("Số tiền thuế không được để trống ").append(" của item (").append(doDetailsDTO.getItemCode()).append(") ").append("; ");
//                doDetailsDTO.setDetailError("ERR-4011: Tiền thuế không được để trống");
//                continue;
                BigDecimal totalPrice = Optional.ofNullable(doDetailsDTO.getTotalPrice()).orElse(BigDecimal.ZERO);
                BigDecimal priceFromTax = Optional.ofNullable(doDetailsDTO.getTotalPriceFromTax()).orElse(BigDecimal.ZERO);
                doDetailsDTO.setTaxAmount(totalPrice.subtract(priceFromTax));
            }

            // Validate profitCenter
            Long profitCenter = segmentValueMap.get(doDetailsDTO.getProfitCenterCode());
            if (profitCenter != null) {
                doDetailsDTO.setProfitCenter(profitCenter);
                doDetailsDTO.setSegmentValueId(profitCenter);
            } else {
                errorMessage.append("Mã đối tượng quản trị không hợp lệ: ").append(doDetailsDTO.getProfitCenterCode()).append(" của item (").append(doDetailsDTO.getItemCode()).append(") ").append("; ");
                doDetailsDTO.setDetailError("ERR-4011: Mã đối tượng quản trị không hợp lệ " + doDetailsDTO.getProfitCenterCode());
                continue;
            }

            // Validate unitId
            Long unitId = unitMap.get(doDetailsDTO.getConvertUnitCode());
            if (unitId != null) {
                doDetailsDTO.setConvertUnitId(unitId);
            } else {
                errorMessage.append("Đơn vị tính không hợp lệ: ").append(doDetailsDTO.getConvertUnitCode()).append(" của item (").append(doDetailsDTO.getItemCode()).append(") ").append("; ");
                doDetailsDTO.setDetailError("ERR-4011: Đơn vị tính không hợp lệ " + doDetailsDTO.getConvertUnitCode());
                continue;
            }

            // Validate convertUnit
            List<ItemExchange> convertUnitDTOS = convertUnitMap.get(doDetailsDTO.getItemCode());
            if (ObjectUtils.isEmpty(convertUnitDTOS)) {
                errorMessage.append("Không tìm thấy đơn vị chuyển đổi của item: ").append(doDetailsDTO.getItemCode()).append("; ");
                doDetailsDTO.setDetailError("ERR-4011: Không tìm thấy đơn vị chuyển đổi: " + doDetailsDTO.getConvertUnitCode());
            } else {
                ItemExchange convertUnitDTO = convertUnitDTOS.stream().filter(x -> x.getFromUnit().equals(doDetailsDTO.getConvertUnitCode())).findFirst().orElse(null);

                if (convertUnitDTO != null) {
                    doDetailsDTO.setItemConvertUnitQuantity(Optional.ofNullable(convertUnitDTO.getRate()).orElse(BigDecimal.ONE));
                } else {
                    errorMessage.append("Không tìm thấy đơn vị chuyển đổi convertUnitCode: ").append(doDetailsDTO.getConvertUnitCode()).append(" của item (").append(doDetailsDTO.getItemCode()).append(") ").append("; ");
                    doDetailsDTO.setDetailError("ERR-4011: Không tìm thấy đơn vị chuyển đổi convertUnitCode: " + doDetailsDTO.getConvertUnitCode());
                }
            }
        }


        // 1. Tính tổng (Tiền trước thuế + Tiền thuế) từ danh sách chi tiết
        BigDecimal totalDetailsAmount = request.getDetails().stream().map(detail -> {
            BigDecimal beforeTax = Optional.ofNullable(detail.getTotalPriceFromTax()).orElse(BigDecimal.ZERO);
            BigDecimal tax = Optional.ofNullable(detail.getTaxAmount()).orElse(BigDecimal.ZERO);
            return beforeTax.add(tax);
        }).reduce(BigDecimal.ZERO, BigDecimal::add);

        // 2. Tính tổng tiền thanh toán từ danh sách payment
        BigDecimal totalPaymentAmount = Optional.ofNullable(request.getPayment()).orElse(Collections.emptyList()).stream().map(p -> Optional.ofNullable(p.getPaymentAmt()).orElse(BigDecimal.ZERO)).reduce(BigDecimal.ZERO, BigDecimal::add);

        // 3. So sánh và bắt lỗi nếu lệch nhau
        // Sử dụng compareTo để so sánh BigDecimal chính xác hơn (tránh lỗi 0.00 != 0)
        if (totalDetailsAmount.compareTo(totalPaymentAmount) != 0) {
            errorMessage.append("Tổng tiền chi tiết (").append(totalDetailsAmount).append(") không khớp với tổng thanh toán (").append(totalPaymentAmount).append("). Lệch: ").append(totalDetailsAmount.subtract(totalPaymentAmount)).append("; ");
        }
        return errorMessage.length() > 0 ? errorMessage.toString() : null;
    }

    private void setPriceByDetail(DoHeader doHeader, List<DoDetailsDTO> request) {
        BigDecimal totalPrice = BigDecimal.ZERO;
        for (DoDetailsDTO item : request) {
            totalPrice = totalPrice.add(item.getTotalPrice());
        }
        doHeader.setTotalPrice(totalPrice);
    }


    /**
     * Duyệt danh sách DO và gửi batch Kafka event để các service xử lý kho/hóa đơn/thanh toán.
     *
     * Luồng:
     * 1. Set state = APPROVED cho tất cả doIds
     * 2. Reset warehouseStatus/invoiceStatus/paymentStatus/bomStatus = PENDING
     * 3. Lấy full DTO (kể cả details, payment)
     * 4. afterCommit → gửi batch PosEventMessage.ofCreate(list)
     */
    @Transactional
    public List<DoHeaderDTO> approve(Long cid, String uid, List<Long> doIds) {
        if (ObjectUtils.isEmpty(doIds)) {
            throw new BusinessException("Danh sách doIds không được để trống");
        }

        List<DoHeader> doHeaders = doHeaderRepo.findByIdIn(new HashSet<>(doIds));
        List<DoHeaderDTO> results = new ArrayList<>();

        for (DoHeader doHeader : doHeaders) {
            if (!cid.equals(doHeader.getCompanyId())) {
                log.warn("---> PosService.approve() ---> doId={} không thuộc cid={}, skip", doHeader.getId(), cid);
                continue;
            }

            String state = doHeader.getState();
            if (!PosEventConstants.INTEGRATION_STATUS_PENDING.equals(state)) {
                log.warn("---> PosService.approve() ---> doId={} không ở trạng thái PENDING, state={}, skip", doHeader.getId(), state);
                continue;
            }

            doHeader.setState(PosEventConstants.STATE_APPROVED);
            doHeader.setWarehouseStatus(PosEventConstants.INTEGRATION_STATUS_PENDING);
            doHeader.setInvoiceStatus(PosEventConstants.INTEGRATION_STATUS_PENDING);
            doHeader.setPaymentStatus(PosEventConstants.INTEGRATION_STATUS_PENDING);
            doHeader.setBomStatus(PosEventConstants.INTEGRATION_STATUS_PENDING);
            doHeader.setUpdateBy(uid);
            doHeaderRepo.save(doHeader);

            DoHeaderDTO fullDTO = convertToFullDTO(cid, doHeader);
            results.add(fullDTO);
            log.info("---> PosService.approve() ---> doId={}, billId={} approved", doHeader.getId(), doHeader.getBillId());
        }

        if (!results.isEmpty()) {
            String billIds = results.stream().map(DoHeaderDTO::getBillId).collect(Collectors.joining(", "));
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    try {
                        PosEventMessage event = PosEventMessage.ofCreate(cid, uid, results);
                        doProducerService.send(event);
                        log.info("---> PosService.approve() afterCommit ---> Kafka sent billIds=[{}], traceId={}", billIds, event.getTraceId());
                    } catch (Exception e) {
                        log.error("---> PosService.approve() ---> Kafka failed billIds=[{}]: {}", billIds, e.getMessage(), e);
                    }
                }
            });
        }

        return results;
    }

    @Transactional
    public DoHeader processSynCancel(Long cid, String uid, DoHeaderDTO request) {
        String requestId = doHeaderLogService.logRequest(cid, uid, request, PosEventConstants.EVENT_CANCEL);

        try {
            if (ObjectUtils.isEmpty(request.getBillId())) {
                throw new BusinessException("billId không được để trống");
            }

            // 1. Tìm DoHeader theo billId
            DoHeader doHeader = doHeaderRepo.findByCompanyIdAndBillId(cid, request.getBillId())
                    .orElseThrow(() -> new BusinessException("Không tìm thấy đơn hàng với billId: " + request.getBillId()));

            // 2. Kiểm tra đã hủy chưa
            if (PosEventConstants.INTEGRATION_STATUS_CANCELLED.equals(doHeader.getState())) {
                throw new BusinessException("Mã billId này đã bị hủy rồi: " + request.getBillId());
            }

            // 3. Cập nhật state = CANCELLED (Kafka sẽ tự update các integration status)
            doHeader.setState(PosEventConstants.INTEGRATION_STATUS_CANCELLED);
            doHeader.setUpdateBy(uid);
            doHeaderRepo.save(doHeader);

            // 4. Sau commit → gửi Kafka CANCEL event để các service xử lý reverse
            DoHeaderDTO finalDTO = convertToFullDTO(cid, doHeader);
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    try {
                        PosEventMessage cancelEvent = PosEventMessage.ofCancel(cid, uid, finalDTO);
                        doProducerService.send(cancelEvent);
                        log.info("---> PosService.processSynCancel() afterCommit ---> Kafka CANCEL sent, billId={}, traceId={}",
                                finalDTO.getBillId(), cancelEvent.getTraceId());
                    } catch (Exception e) {
                        log.error("---> PosService.processSynCancel() ---> Failed to send CANCEL Kafka event: {}", e.getMessage(), e);
                    }
                }
            });

            doHeaderLogService.logSuccess(requestId, doHeader.getId());
            return doHeader;

        } catch (Exception e) {
            doHeaderLogService.logFailure(requestId, e.getMessage(), request);
            throw e;
        }
    }

    @Transactional
    public Object processSynInvoice(Long cid, String uid, DoHeaderDTO request) {
        String requestId = doHeaderLogService.logRequest(cid, uid, request, PosEventConstants.SYNC_INVOICE);

        try {
            if (ObjectUtils.isEmpty(request.getBillId())) {
                throw new BusinessException("billId không được để trống");
            }

            DoHeader doHeader = doHeaderRepo.findByCompanyIdAndBillId(cid, request.getBillId())
                    .orElseThrow(() -> new BusinessException("Không tìm thấy đơn hàng với billId: " + request.getBillId()));

            if (PosEventConstants.DO_STATE_DELETE.equals(doHeader.getState())) {
                throw new BusinessException("Mã billId này đã bị hủy rồi: " + request.getBillId());
            }

            // Cập nhật thông tin hóa đơn vào DoHeader
            doHeader.setInvoiceNo(request.getInvoiceNo());
            doHeader.setInvoiceDate(request.getInvoiceDate());
            doHeader.setInvoiceFormat(request.getInvoiceFormat());
            doHeader.setInvoiceSerial(request.getInvoiceSerial());
            doHeader.setUpdateBy(uid);
            doHeader.setInvoiceStatus(PosEventConstants.INTEGRATION_STATUS_PENDING);
            doHeaderRepo.save(doHeader);

            DoHeaderDTO fullDTO = convertToFullDTO(cid, doHeader);
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    try {
                        PosEventMessage event = PosEventMessage.ofSyncInvoice(cid, uid, fullDTO);
                        doProducerService.send(event);
                        log.info("---> PosService.processSynInvoice() afterCommit ---> Kafka SYNC_INVOICE sent billId={}, traceId={}",
                                fullDTO.getBillId(), event.getTraceId());
                    } catch (Exception e) {
                        log.error("---> PosService.processSynInvoice() ---> Kafka failed billId={}: {}", fullDTO.getBillId(), e.getMessage(), e);
                    }
                }
            });

            doHeaderLogService.logSuccess(requestId, doHeader.getId());
            return fullDTO;

        } catch (Exception e) {
            doHeaderLogService.logFailure(requestId, e.getMessage(), request);
            throw e;
        }
    }

    private DoHeaderDTO convertToFullDTO(Long cid, DoHeader doHeader) {
        DoHeaderDTO dto = doHeader.toDTO();
        List<DoDetails> savedDetails = detailsRepo.findByCompanyIdAndDoId(cid, doHeader.getId());
        if (savedDetails != null) {
            dto.setDetails(DoDetails.toDTOs(savedDetails));
        }
        List<DoPayment> savedPayments = doPaymentRepo.findByCompanyIdAndDoId(cid, doHeader.getId());
        if (savedPayments != null) {
            List<DoPaymentDTO> paymentDTOs = savedPayments.stream().map(p -> {
                DoPaymentDTO paymentDTO = new DoPaymentDTO();
                com.xdp.lib.utils.MapperUtils.copy(p, paymentDTO);
                return paymentDTO;
            }).collect(Collectors.toList());
            dto.setPayment(paymentDTOs);
        }
        return dto;
    }

    public Page<DoHeaderDTO> searchDo(Long cid, com.xdp.inv.dto.request.DoSearchRequest req, Pageable pageable) {
        List<Long> doIds = resolveDetailFilterDoIds(cid, req);
        if (doIds != null && doIds.isEmpty()) return org.springframework.data.domain.Page.empty(pageable);
        return doHeaderRepo.search(cid, req.getSearch(), req.getFromDate(), req.getToDate(), doIds, pageable).map(doHeader -> {
            DoHeaderDTO dto = doHeader.toDTO();
            List<DoDetails> details = detailsRepo.findByCompanyIdAndDoId(cid, dto.getId());
            if (details != null) dto.setDetails(DoDetails.toDTOs(details));
            List<DoPayment> payments = doPaymentRepo.findByCompanyIdAndDoId(cid, dto.getId());
            if (payments != null) {
                dto.setPayment(payments.stream().map(p -> {
                    DoPaymentDTO paymentDTO = new DoPaymentDTO();
                    MapperUtils.copy(p, paymentDTO);
                    return paymentDTO;
                }).collect(Collectors.toList()));
            }
            return dto;
        });
    }

    public List<DoHeaderDTO> getAllDo(Long cid, com.xdp.inv.dto.request.DoSearchRequest req) {
        List<Long> doIds = resolveDetailFilterDoIds(cid, req);
        if (doIds != null && doIds.isEmpty()) return List.of();
        List<DoHeader> headers = doHeaderRepo.searchAll(cid, req.getSearch(), req.getFromDate(), req.getToDate(), doIds);
        if (headers.isEmpty()) return List.of();

        Set<Long> headerIds = headers.stream().map(DoHeader::getId).collect(Collectors.toSet());

        Map<Long, List<DoDetails>> detailsMap = detailsRepo.findByCompanyIdAndDoIdIn(cid, headerIds)
                .stream().collect(Collectors.groupingBy(DoDetails::getDoId));

        Map<Long, List<DoPayment>> paymentsMap = doPaymentRepo.findByCompanyIdAndDoIdIn(cid, headerIds)
                .stream().collect(Collectors.groupingBy(DoPayment::getDoId));

        return headers.stream().map(doHeader -> {
            DoHeaderDTO dto = doHeader.toDTO();
            dto.setDetails(DoDetails.toDTOs(detailsMap.getOrDefault(dto.getId(), List.of())));
            dto.setPayment(paymentsMap.getOrDefault(dto.getId(), List.of()).stream().map(p -> {
                DoPaymentDTO paymentDTO = new DoPaymentDTO();
                MapperUtils.copy(p, paymentDTO);
                return paymentDTO;
            }).collect(Collectors.toList()));
            return dto;
        }).collect(Collectors.toList());
    }

    private List<Long> resolveDetailFilterDoIds(Long cid, com.xdp.inv.dto.request.DoSearchRequest req) {
        if (ObjectUtils.isEmpty(req.getItemCodes()) && ObjectUtils.isEmpty(req.getInvOrganizationIds())) return null;
        return detailsRepo.findDoIdsByDetailFilters(cid, req.getItemCodes(), req.getInvOrganizationIds());
    }

    public Page<DoHeaderLog> filterLogs(Long cid, String processingStatus, String state, String search, Pageable pageable) {
        return doHeaderLogRepo.filter(processingStatus, state, search, cid, pageable);
    }

    @Transactional
    public void retryIntegration(Long cid, String uid, List<Long> doIds) throws Exception {
        if (ObjectUtils.isEmpty(doIds)) {
            throw new BusinessException("Danh sách doIds không được để trống");
        }

        List<DoHeaderDTO> results = new ArrayList<>();
        for (Long doId : doIds) {
            DoHeader doHeader = doHeaderRepo.findByCompanyIdAndId(cid, doId)
                    .orElseThrow(() -> new BusinessException("Không tìm thấy chứng từ với ID: " + doId));

            // Tự detect flag theo status ERROR — chỉ retry luồng đang lỗi
            boolean warehouse = PosEventConstants.INTEGRATION_STATUS_ERROR.equals(doHeader.getWarehouseStatus());
            boolean invoice   = PosEventConstants.INTEGRATION_STATUS_ERROR.equals(doHeader.getInvoiceStatus());
            boolean payment   = PosEventConstants.INTEGRATION_STATUS_ERROR.equals(doHeader.getPaymentStatus());
            boolean bom       = PosEventConstants.INTEGRATION_STATUS_ERROR.equals(doHeader.getBomStatus());

            if (!warehouse && !invoice && !payment && !bom) {
                log.info("---> PosService.retryIntegration() ---> doId={} không có luồng nào lỗi, skip", doId);
                continue;
            }

            if (warehouse) { doHeader.setWarehouseStatus(PosEventConstants.INTEGRATION_STATUS_PENDING); doHeader.setWarehouseErrors(null); }
            if (invoice)   { doHeader.setInvoiceStatus(PosEventConstants.INTEGRATION_STATUS_PENDING);   doHeader.setInvoiceErrors(null);   }
            if (payment)   { doHeader.setPaymentStatus(PosEventConstants.INTEGRATION_STATUS_PENDING);   doHeader.setPaymentErrors(null);   }
            if (bom)       { doHeader.setBomStatus(PosEventConstants.INTEGRATION_STATUS_PENDING);       doHeader.setBomErrors(null);       }

            doHeader.setUpdateBy(uid);
            doHeaderRepo.save(doHeader);

            DoHeaderDTO fullDTO = convertToFullDTO(cid, doHeader);
            results.add(fullDTO);
            log.info("---> PosService.retryIntegration() ---> doId={}, warehouse={}, invoice={}, payment={}, bom={}",
                    doId, warehouse, invoice, payment, bom);
        }

        if (!results.isEmpty()) {
            String billIds = results.stream().map(DoHeaderDTO::getBillId).collect(Collectors.joining(", "));
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    try {
                        PosEventMessage event = PosEventMessage.ofCreate(cid, uid, results);
                        doProducerService.send(event);
                        log.info("---> PosService.retryIntegration() afterCommit ---> Kafka sent billIds=[{}], traceId={}", billIds, event.getTraceId());
                    } catch (Exception e) {
                        log.error("---> PosService.retryIntegration() ---> Kafka failed billIds=[{}]: {}", billIds, e.getMessage(), e);
                    }
                }
            });
        }
    }

    public DoHeaderLogDto getLogDetail(Long cid, String uid, Long id) {
        DoHeaderLog d = doHeaderLogRepo.findById(id).orElseThrow(() -> new BusinessException("Không tìm thấy thông tin với id: " + id));
        DoHeaderLogDto doHeaderLogDto = new DoHeaderLogDto();
        try {
            // Copy các trường cơ bản
            MapperUtils.copy(d, doHeaderLogDto, "detailsData", "paymentData");

            // Deserialize JSON strings
            if (d.getDetailsData() != null && !d.getDetailsData().isEmpty()) {
                List<DoDetailsDTO> detailsList = objectMapper.readValue(d.getDetailsData(), new TypeReference<List<DoDetailsDTO>>() {
                });
                doHeaderLogDto.setDetailsData(detailsList);
            } else {
                doHeaderLogDto.setDetailsData(List.of()); // Empty list thay vì null
            }

            if (d.getPaymentData() != null && !d.getPaymentData().isEmpty()) {
                List<DoPaymentDTO> paymentList = objectMapper.readValue(d.getPaymentData(), new TypeReference<List<DoPaymentDTO>>() {
                });
                doHeaderLogDto.setPaymentData(paymentList);
            } else {
                doHeaderLogDto.setPaymentData(List.of()); // Empty list thay vì null
            }

        } catch (Exception e) {
            log.error("Error deserializing JSON for requestId: {}", d.getRequestId(), e);
            // Fallback: Set empty lists và log error
            doHeaderLogDto.setDetailsData(List.of());
            doHeaderLogDto.setPaymentData(List.of());
        }

        return doHeaderLogDto;
    }

    public DoHeaderDTO getById(Long cid, Long id, String uid) {
        DoHeader doHeader = doHeaderRepo.findByCompanyIdAndId(cid, id).orElseThrow(() -> new EntityNotFoundException(DoHeader.class, id));
        DoHeaderDTO doHeaderDTO = new DoHeaderDTO();
        MapperUtils.copy(doHeader, doHeaderDTO);
        var exitDetails = detailsRepo.findByCompanyIdAndStatusAndDoIdOrderByCreateDateAsc(cid, Constants.ENTITY_ACTIVE, id);
        List<DoDetailsDTO> doDetailsDTOS = DoDetails.toDTOs(exitDetails);
        doHeaderDTO.setDetails(doDetailsDTOS);
        List<DoPaymentDTO> paymentDTOS = doPaymentRepo.findByCompanyIdAndDoId(cid, doHeader.getId()).stream().map(x -> MapperUtils.map(x, DoPaymentDTO.class)).toList();
        doHeaderDTO.setPayment(paymentDTOS);
        return doHeaderDTO;
    }
}
