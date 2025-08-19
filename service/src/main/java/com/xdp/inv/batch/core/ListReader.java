package com.xdp.inv.batch.core;

import com.xdp.inv.dto.RequestContext;
import com.xdp.inv.utils.ApplicationConstants;
import com.xdp.lib.exceptions.BusinessException;

import java.util.List;

public abstract class ListReader<T> implements DataReader<T> {

    @Override
    public String getType() {
        return ApplicationConstants.ReaderType.list.name();
    }

    @Override
    public void validateSource(RequestContext context, List<T> raws) throws Exception {
        if (raws == null) {
            throw new BusinessException(ApplicationConstants.ValidationCode.batch_parameters_required);
        }
        if (raws.isEmpty()) {
            throw new BusinessException(ApplicationConstants.ValidationCode.batch_empty_data_source);
        }
    }
}
