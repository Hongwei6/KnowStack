package com.knowstack.engine.business.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.knowstack.engine.business.entity.StaffInfo;
import org.apache.ibatis.annotations.Mapper;

/**
 * 员工信息表 Mapper
 */
@Mapper
public interface StaffInfoMapper extends BaseMapper<StaffInfo> {
}
