package com.xdp.inv.repository;

/** Projection giao dich ACTIVE moi nhat dung de tong hop vong doi serial. */
public interface LatestActiveSerialTransaction {

    Long getSerialId();

    String getTransaction();
}
