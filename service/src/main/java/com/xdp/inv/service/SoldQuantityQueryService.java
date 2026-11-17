package com.xdp.inv.service;

import com.xdp.inv.repository.InvHeaderRepo;
import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.dto.SoldQuantityLineDTO;
import com.xdp.scm_inv.sdk.dto.search.SoldQuantitySearch;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * SL da xuat ban (GI-SO) trong ky - nguon Q_xuat cho B11a (cum Gia thanh mrp-service). Khac
 * {@link GrProdReceiptQueryService}/{@link GiProdIssueQueryService} o cho da gom (SUM) san tu tang
 * query (InvHeaderRepo.findSoldQuantities) vi caller chi can tong theo item, khong can chi tiet dong.
 */
@Service
@RequiredArgsConstructor
public class SoldQuantityQueryService {

    private final InvHeaderRepo invHeaderRepo;
    private final MdInventoryCatalog mdCatalog;

    @Transactional(readOnly = true)
    public List<SoldQuantityLineDTO> search(RequestContext context, SoldQuantitySearch search) {
        List<SoldQuantityLineDTO> lines = invHeaderRepo.findSoldQuantities(
                context.getCompanyId(), search.getFromDate(), search.getToDate());
        mdCatalog.enrichCatalogRows(context, lines);
        return lines;
    }
}
