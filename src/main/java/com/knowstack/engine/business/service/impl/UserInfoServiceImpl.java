package com.knowstack.engine.business.service.impl;

import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.knowstack.engine.business.entity.UserInfo;
import com.knowstack.engine.business.mapper.UserInfoMapper;
import com.knowstack.engine.business.service.UserInfoService;
import org.springframework.stereotype.Service;

/**
 * 客户信息表 Service 实现类
 */
@Service
public class UserInfoServiceImpl extends ServiceImpl<UserInfoMapper, UserInfo> implements UserInfoService {
}
