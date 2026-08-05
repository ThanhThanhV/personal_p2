package com.xdp.inv.handler.export;

import com.xdp.inv.dto.response.WarehouseResponse;
import com.xdp.inv.service.WarehouseLocationService;
import com.xdp.inv.service.WarehouseService;
import com.xdp.inv.service.external.ExecuteCrmMdService;
import com.xdp.inv.service.external.ExecuteErpMdService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.md.sdk.dto.UnitInfo;
import com.xdp.md.sdk.shared.OrgSharedService;
import com.xdp.md.sdk.shared.UnitSharedService;
import com.xdp.scm_inv.sdk.client.ItemClient;
import com.xdp.scm_inv.sdk.client.SiteClient;
import com.xdp.scm_inv.sdk.client.WarehouseClient;
import com.xdp.scm_inv.sdk.dto.ItemDTO;
import com.xdp.scm_inv.sdk.dto.SiteDTO;
import com.xdp.scm_inv.sdk.dto.WarehouseDTO;
import com.xdp.scm_inv.sdk.dto.crm.VendorDTO;
import com.xdp.scm_inv.sdk.dto.erp.AccountRefDTO;
import com.xdp.scm_inv.sdk.dto.erp.TaxDTO;
import com.xdp.scm_inv.sdk.dto.erp.TermDTO;
import com.xdp.scm_inv.sdk.utils.IdCollector;
import com.xdp.scm_po.sdk.api.SharedGrTransactionAPI;
import com.xdp.scm_po.sdk.dto.GrTransactionDTO;
import com.xdp.scm_so.sdk.api.SharedDoTransactionAPI;
import com.xdp.scm_so.sdk.dto.DoTransactionDTO;
import com.xdp.user.share.UserService;
import jakarta.annotation.PreDestroy;
import lombok.AccessLevel;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.ObjectUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;

import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

@Service
@Slf4j
@FieldDefaults(level = AccessLevel.PUBLIC)
public class ExportReferenceLoader {

    @Autowired
    ItemClient itemClient;

    @Autowired
    WarehouseClient warehouseClient;

    @Autowired
    SiteClient siteClient;

    @Autowired
    WarehouseService warehouseService;

    @Autowired
    WarehouseLocationService warehouseLocationService;

    @Autowired
    SharedGrTransactionAPI sharedGrTransactionAPI;

    @Autowired
    SharedDoTransactionAPI sharedDoTransactionAPI;

    @Autowired
    ExecuteCrmMdService executeCrmMdService;

    @Autowired
    ExecuteErpMdService executeErpMdService;

    @Autowired
    OrgSharedService orgSharedService;

    @Autowired
    UnitSharedService unitSharedService;

    @Autowired
    UserService userService;

    @Autowired
    @Qualifier("ioPool")
    ExecutorService IO_POOL;

    @Autowired
    @Qualifier("cpuPool")
    ExecutorService CPU_POOL;

    @PreDestroy
    public void shutdownPools() {
        log.info("---> Shutting down common thread pools ---> AbstractImportHandler()");
        IO_POOL.shutdown();
        CPU_POOL.shutdown();
    }

    public CompletableFuture<Map<String, UnitInfo>> loadUnitInfoMap(
            RequestContext context
    ) {
        return CompletableFuture.supplyAsync(
                () -> unitSharedService.getUnitByCompany(context.getCompanyId()),
                IO_POOL
        ).exceptionally(e -> {
            log.error("---> Error fetching Unit Info: ", e);
            return Map.of();
        });
    }

    public CompletableFuture<Map<String, ItemDTO>> loadItemMap(
            RequestContext context,
            IdCollector idCollector
    ) {
        if (ObjectUtils.isEmpty(idCollector.getItemCodes())) {
            return CompletableFuture.completedFuture(Map.of());
        }

        Set<String> itemCodes = new HashSet<>(idCollector.getItemCodes());

        return CompletableFuture.supplyAsync(
                () -> itemClient.getMapByCodes(context, itemCodes),
                IO_POOL
        ).exceptionally(e -> {
            log.error("---> Error fetching Item: ", e);
            return Map.of();
        });
    }

    public CompletableFuture<Map<String, WarehouseDTO>> loadWarehouseMap(
            RequestContext context,
            IdCollector idCollector
    ) {
        if (ObjectUtils.isEmpty(idCollector.getWarehouseCodes())) {
            return CompletableFuture.completedFuture(Map.of());
        }
        return CompletableFuture.supplyAsync(
                () -> warehouseClient.getMapByCodes(
                        context,
                        idCollector.getWarehouseCodes()
                ),
                IO_POOL
        ).exceptionally(e -> {
            log.error("---> Error fetching Warehouse: ", e);
            return Map.of();
        });
    }

    public CompletableFuture<Map<String, WarehouseResponse>> loadWarehousePathMap(
            RequestContext context,
            IdCollector idCollector
    ) {
        if (ObjectUtils.isEmpty(idCollector.getLocationCodes())) {
            return CompletableFuture.completedFuture(Map.of());
        }
        java.util.function.Supplier<Map<String, WarehouseResponse>> supplier = () -> {
            try (Stream<WarehouseResponse> stream = warehouseLocationService.findWarehouseByCodes(
                    context, idCollector.getLocationCodes())) {
                return stream.collect(Collectors.toMap(
                        WarehouseResponse::getCode,
                        Function.identity(),
                        (a, b) -> a
                ));
            }
        };
        return CompletableFuture.supplyAsync(supplier, IO_POOL)
                .exceptionally(e -> {
                    log.error("---> Error fetching Warehouse Path: ", e);
                    return Map.of();
                });
    }

    public CompletableFuture<Map<String, SiteDTO>> loadSiteMap(
            RequestContext context,
            IdCollector idCollector
    ) {
        if (ObjectUtils.isEmpty(idCollector.getSiteCodes())) {
            return CompletableFuture.completedFuture(Map.of());
        }
        return CompletableFuture.supplyAsync(
                () -> siteClient.getMapByCodes(
                        context,
                        idCollector.getSiteCodes()
                ),
                IO_POOL
        ).exceptionally(e -> {
            log.error("---> Error fetching Site: ", e);
            return Map.of();
        });
    }

    public CompletableFuture<Map<String, VendorDTO>> loadVendorMap(
            RequestContext context,
            IdCollector idCollector
    ) {
        if (ObjectUtils.isEmpty(idCollector.getSupplierCodes())) {
            return CompletableFuture.completedFuture(Map.of());
        }
        return CompletableFuture.supplyAsync(
                () -> executeCrmMdService.getVendorByMap(context, idCollector.getSupplierCodes()),
                IO_POOL
        ).exceptionally(e -> {
            log.error("---> Error fetching Vendor: ", e);
            return Map.of();
        });
    }

    public CompletableFuture<Map<String, TaxDTO>> loadTaxMap(
            RequestContext context,
            IdCollector idCollector
    ) {
        if (ObjectUtils.isEmpty(idCollector.getTaxCodes())) {
            return CompletableFuture.completedFuture(Map.of());
        }
        return CompletableFuture.supplyAsync(
                () -> executeErpMdService.getTaxByMap(context, idCollector.getTaxCodes()),
                IO_POOL
        ).exceptionally(e -> {
            log.error("---> Error fetching Tax: ", e);
            return Map.of();
        });
    }

    public CompletableFuture<Map<String, TermDTO>> loadTermMap(
            RequestContext context,
            IdCollector idCollector
    ) {
        if (ObjectUtils.isEmpty(idCollector.getTermCodes())) {
            return CompletableFuture.completedFuture(Map.of());
        }
        return CompletableFuture.supplyAsync(
                () -> executeErpMdService.getTermByMap(context, idCollector.getTermCodes()),
                IO_POOL
        ).exceptionally(e -> {
            log.error("---> Error fetching Term: ", e);
            return Map.of();
        });
    }

    public CompletableFuture<Map<String, AccountRefDTO>> loadAccountMap(
            RequestContext context,
            IdCollector idCollector
    ) {
        if (ObjectUtils.isEmpty(idCollector.getAccountCodes())) {
            return CompletableFuture.completedFuture(Map.of());
        }
        return CompletableFuture.supplyAsync(
                () -> executeErpMdService.getAccountByMap(context, idCollector.getAccountCodes()),
                IO_POOL
        ).exceptionally(e -> {
            log.error("---> Error fetching Account: ", e);
            return Map.of();
        });
    }

    public CompletableFuture<Map<Long, Map<String, Object>>> loadOrgInfoMap(
            RequestContext context,
            IdCollector idCollector
    ) {
        if (ObjectUtils.isEmpty(idCollector.getOrgIds())) {
            return CompletableFuture.completedFuture(Map.of());
        }
        return CompletableFuture.supplyAsync(() -> {
            try {
                return orgSharedService.getOrgInfos(
                        context.getCompanyId(),
                        context.getRequester(),
                        new HashSet<>(idCollector.getOrgIds())
                );
            } catch (Exception e) {
                log.error("---> Error fetching Org: ", e);
                return Map.of();
            }
        }, IO_POOL);
    }

    public CompletableFuture<Map<String, Map<String, Object>>> loadUserInfoMap(
            RequestContext context,
            IdCollector idCollector
    ) {
        if (ObjectUtils.isEmpty(idCollector.getUserIds())) {
            return CompletableFuture.completedFuture(Map.of());
        }
        return CompletableFuture.supplyAsync(() -> {
            try {
                return userService.getUserInfo(context.getCompanyId(), idCollector.getUserIds());
            } catch (Exception e) {
                log.error("---> Error fetching User Info: ", e);
                return Map.of();
            }
        }, IO_POOL);
    }

    public CompletableFuture<Map<Long, GrTransactionDTO>> loadGrTransactionMap(
            RequestContext context,
            IdCollector idCollector
    ) {
        if (ObjectUtils.isEmpty(idCollector.getRefIds())) {
            return CompletableFuture.completedFuture(Map.of());
        }

        return CompletableFuture.supplyAsync(
                () -> Optional.ofNullable(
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
                        )),
                IO_POOL
        ).exceptionally(e -> {
            log.error("---> Error fetching Gr Transaction: ", e);
            return Map.of();
        });
    }

    public CompletableFuture<Map<Long, DoTransactionDTO>> loadDoTransactionMap(
            RequestContext context,
            IdCollector idCollector
    ) {
        if (ObjectUtils.isEmpty(idCollector.getRefIds())) {
            return CompletableFuture.completedFuture(Map.of());
        }

        return CompletableFuture.supplyAsync(
                () -> Optional.ofNullable(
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
                        )),
                IO_POOL
        ).exceptionally(e -> {
            log.error("---> Error fetching Do Transaction: ", e);
            return Map.of();
        });
    }

    public Map<Long, DoTransactionDTO> getDoTransactionMap(
            RequestContext context,
            IdCollector idCollector
    ) {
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

    public Map<Long, GrTransactionDTO> getGrTransactionMap(
            RequestContext context,
            IdCollector idCollector
    ) {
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

    public Map<String, WarehouseResponse> getWarehousePathMap(
            RequestContext context,
            IdCollector idCollector
    ) {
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

}
