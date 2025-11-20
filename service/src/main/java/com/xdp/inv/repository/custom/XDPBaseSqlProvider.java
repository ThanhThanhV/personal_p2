package com.xdp.inv.repository.custom;

import com.xdp.lib.dto.RequestContext;

import javax.sql.DataSource;

public interface XDPBaseSqlProvider {

    StringBuilder getInsertSql();

    StringBuilder getUpdateSql();

    StringBuilder getDeleteSql();

    StringBuilder getDeleteOtherSql();

    DataSource getDataSource(RequestContext requestContext);

    default int getBatchSize() {
        return 3500; // Mac dinh
    }


}