package com.knowstack.engine.business.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.knowstack.engine.business.entity.CarOrder;
import org.apache.ibatis.annotations.Mapper;

/**
 * 车辆订单 Mapper 接口
 */
@Mapper
public interface CarOrderMapper extends BaseMapper<CarOrder> {
}
