package com.microsoft.aediumbackend.agent.mapper;

import com.microsoft.aediumbackend.agent.dto.AgentUserProfileRow;
import com.microsoft.aediumbackend.agent.dto.AgentUserRow;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

@Mapper
public interface AgentUserMapper {

    @Select("select u.id, u.username, u.image as avatar, up.bio, up.about, "
            + "u.follower_count as followerCount, u.following_count as followingCount, "
            + "u.create_time as memberSince "
            + "from `user` u left join user_profile up on u.id = up.user_id and up.is_delete = 0 "
            + "where u.id = #{userId} and u.is_delete = 0 limit 1")
    AgentUserProfileRow findPublicProfile(@Param("userId") Long userId);

    @Select("select id, username, image as avatar from `user` "
            + "where is_delete = 0 and username like concat('%', #{keyword}, '%') "
            + "order by id desc limit #{limit}")
    List<AgentUserRow> searchUsers(@Param("keyword") String keyword, @Param("limit") int limit);
}
