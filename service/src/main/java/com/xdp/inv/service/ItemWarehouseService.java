package com.xdp.inv.service;

import com.xdp.inv.dto.RequestContext;
import com.xdp.inv.dto.request.WarehouseRequest;
import com.xdp.inv.dto.response.WarehouseSiteResponse;
import com.xdp.inv.dto.search.BasicSearch;
import com.xdp.inv.model.Warehouse;
import com.xdp.inv.repository.ItemWarehouseRepo;
import com.xdp.inv.repository.WarehouseRepo;
import com.xdp.inv.utils.ApplicationConstants;
import com.xdp.inv.utils.MapUtils;
import com.xdp.kafka.dto.EventRequest;
import com.xdp.kafka.service.EventPublish;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.exceptions.EntityNotFoundException;
import com.xdp.lib.utils.StaticContextAccessor;
import com.xdp.scm_inv.sdk.dto.ItemWarehouseDTO;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

@Service
@Slf4j
@RequiredArgsConstructor
@FieldDefaults(level = lombok.AccessLevel.PRIVATE)
public class ItemWarehouseService {

    final ItemWarehouseRepo repo;

    @Transactional(readOnly = true)
    public List<ItemWarehouseDTO> findByItemId(RequestContext context, Long itemId, Integer status) {
        return repo.getItemWareHouseDTOsBy(context.getCompanyId(), itemId, status).toList();
    }

}