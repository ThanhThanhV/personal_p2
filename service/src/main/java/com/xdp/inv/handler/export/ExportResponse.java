package com.xdp.inv.handler.export;

import com.xdp.inv.dto.response.WarehouseResponse;
import com.xdp.md.sdk.dto.OrgDTO;
import com.xdp.md.sdk.dto.UnitInfo;
import com.xdp.scm_inv.sdk.dto.ItemDTO;
import com.xdp.scm_inv.sdk.dto.SiteDTO;
import com.xdp.scm_inv.sdk.dto.WarehouseDTO;
import com.xdp.scm_inv.sdk.dto.XDPBaseDTO;
import com.xdp.scm_inv.sdk.dto.crm.VendorDTO;
import com.xdp.scm_inv.sdk.dto.erp.AccountRefDTO;
import com.xdp.scm_inv.sdk.dto.erp.TaxDTO;
import com.xdp.scm_inv.sdk.dto.erp.TermDTO;
import com.xdp.scm_po.sdk.dto.GrTransactionDTO;
import com.xdp.scm_so.sdk.dto.DoTransactionDTO;
import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

@Setter
@Getter
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
// Thong tin du lieu chung
public class ExportResponse<H extends XDPBaseDTO> {

    @Builder.Default
    Map<Long, Map<String, Object>> companyMap = Collections.emptyMap();

    @Builder.Default
    Map<String, Map<String, Object>> userInfoMap = Collections.emptyMap();

    @Builder.Default
    Map<String, UnitInfo> unitInfoMap = Collections.emptyMap();

    @Builder.Default
    Map<String, VendorDTO> vendorDTOMap = Collections.emptyMap();

    @Builder.Default
    Map<String, TaxDTO> taxDTOMap = Collections.emptyMap();

    @Builder.Default
    Map<String, TermDTO> termDTOMap = Collections.emptyMap();

    @Builder.Default
    Map<String, AccountRefDTO> accountDTOMap = Collections.emptyMap();

    @Builder.Default
    Map<Long, OrgDTO> orgDTOMap = Collections.emptyMap();

    @Builder.Default
    Map<Long, Map<String, Object>> orgMap = Collections.emptyMap();

    @Builder.Default
    Map<String, SiteDTO> siteDTOMap = Collections.emptyMap();

    @Builder.Default
    Map<String, ItemDTO> itemDTOMap = Collections.emptyMap();

    @Builder.Default
    Map<String, WarehouseDTO> warehouseDTOMap = Collections.emptyMap();

    @Builder.Default
    Map<String, WarehouseResponse> warehousePathMap = Collections.emptyMap();

    @Builder.Default
    Map<Long, GrTransactionDTO> grTransactionDTOMap = Collections.emptyMap();

    @Builder.Default
    Map<Long, DoTransactionDTO> doTransactionDTOMap = Collections.emptyMap();

    @Builder.Default
    Set<Long> headerIds = ConcurrentHashMap.newKeySet();

    @Builder.Default
    List<H> headers = new CopyOnWriteArrayList<>();

}
