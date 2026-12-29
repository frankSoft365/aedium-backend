package com.microsoft.aediumbackend.agent.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.microsoft.aediumbackend.agent.entity.AgentConversation;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.time.LocalDateTime;
import java.util.List;

@Mapper
public interface AgentConversationMapper extends BaseMapper<AgentConversation> {

    // 逻辑删除插件会拦截 wrapper 查询/删除，物理清理必须走原生 SQL
    @Select("SELECT id FROM agent_conversation WHERE is_delete = 1 AND update_time < #{cutoff}")
    List<Long> selectPurgeableIds(@Param("cutoff") LocalDateTime cutoff);

    @Delete("DELETE FROM agent_conversation WHERE is_delete = 1 AND update_time < #{cutoff}")
    int purgeDeletedBefore(@Param("cutoff") LocalDateTime cutoff);
}