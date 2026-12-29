package com.microsoft.aediumbackend.agent.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.microsoft.aediumbackend.agent.entity.AgentPendingAction;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface AgentPendingActionMapper extends BaseMapper<AgentPendingAction> {
}
