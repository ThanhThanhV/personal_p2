package com.xdp.inv.repository.custom;

public interface XDPBaseSqlProvider {

    StringBuilder getInsertSql();

    StringBuilder getUpdateSql();

    StringBuilder getDeleteSql();

    default int getBatchSize() {
        return 3500; // Mac dinh
    }

}