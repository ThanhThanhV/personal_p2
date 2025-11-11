package com.xdp.inv.repository.custom;

public interface XDPBaseSqlProvider {

    StringBuilder getInsertSql();

    StringBuilder getUpdateSql();

    StringBuilder getDeleteSql();

    StringBuilder getDeleteOtherSql();

    default int getBatchSize() {
        return 3500; // Mac dinh
    }

}