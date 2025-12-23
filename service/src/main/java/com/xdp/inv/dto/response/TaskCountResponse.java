package com.xdp.inv.dto.response;

public interface TaskCountResponse {

    Long getCountAll();

    Long getCountPending();

    Long getCountApproved();

    Long getCountRequest();

}
