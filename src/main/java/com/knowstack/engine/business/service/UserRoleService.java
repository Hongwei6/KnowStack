package com.knowstack.engine.business.service;


import com.knowstack.engine.chat.entity.ChatParam;
import com.knowstack.engine.rag.constant.RoleEnum;

public interface UserRoleService {

    public RoleEnum getUserRole(ChatParam chatParam);
}
