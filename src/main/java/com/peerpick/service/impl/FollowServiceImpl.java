package com.peerpick.service.impl;

import cn.hutool.core.bean.BeanUtil;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.peerpick.dto.Result;
import com.peerpick.dto.UserDTO;
import com.peerpick.entity.Follow;
import com.peerpick.mapper.FollowMapper;
import com.peerpick.service.IFollowService;
import com.peerpick.service.IUserService;
import com.peerpick.utils.UserHolder;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import jakarta.annotation.Resource;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * <p>
 * 服务实现类
 * </p>
 *
 */
@Service
public class FollowServiceImpl extends ServiceImpl<FollowMapper, Follow> implements IFollowService {

    private static final String FOLLOW_KEY_PREFIX = "follows:";

    @Resource
    private StringRedisTemplate stringRedisTemplate;
    @Resource
    private IUserService userService;

    @Override
    public Result follow(Long followUserId, Boolean isFollow) {
        UserDTO user = UserHolder.getUser();
        if (user == null) {
            return Result.fail("请先登录");
        }
        Long userId = user.getId();
        if (followUserId == null) {
            return Result.fail("关注用户不能为空");
        }
        if (userId.equals(followUserId)) {
            return Result.fail("不能关注自己");
        }
        if (isFollow == null) {
            return Result.fail("操作类型不能为空");
        }
        String key = FOLLOW_KEY_PREFIX + userId;
        if (isFollow) {
            if (hasFollowRelation(userId, followUserId)) {
                return Result.ok();
            }
            if (saveFollowRelation(userId, followUserId)) {
                addFollowCache(key, followUserId);
            }
        } else {
            if (!hasFollowRelation(userId, followUserId)) {
                return Result.ok();
            }
            if (removeFollowRelation(userId, followUserId)) {
                removeFollowCache(key, followUserId);
            }
        }
        return Result.ok();
    }

    @Override
    public Result isFollow(Long followUserId) {
        // 1.获取登录用户
        Long userId = UserHolder.getUser().getId();
        // 2.查询是否关注 select count(*) from tb_follow where user_id = ? and follow_user_id = ?
        Long count = query().eq("user_id", userId).eq("follow_user_id", followUserId).count();
        // 3.判断
        return Result.ok(count > 0);
    }

    @Override
    public Result followCommons(Long id) {
        // 1.获取当前用户
        Long userId = UserHolder.getUser().getId();
        String key = FOLLOW_KEY_PREFIX + userId;
        // 2.求交集
        String key2 = FOLLOW_KEY_PREFIX + id;
        Set<String> intersect = stringRedisTemplate.opsForSet().intersect(key, key2);
        if (intersect == null || intersect.isEmpty()) {
            // 无交集
            return Result.ok(Collections.emptyList());
        }
        // 3.解析id集合
        List<Long> ids = intersect.stream().map(Long::valueOf).collect(Collectors.toList());
        // 4.查询用户
        List<UserDTO> users = userService.listByIds(ids)
                .stream()
                .map(user -> BeanUtil.copyProperties(user, UserDTO.class))
                .collect(Collectors.toList());
        return Result.ok(users);
    }

    protected boolean hasFollowRelation(Long userId, Long followUserId) {
        return query().eq("user_id", userId).eq("follow_user_id", followUserId).count() > 0;
    }

    protected boolean saveFollowRelation(Long userId, Long followUserId) {
        Follow follow = new Follow();
        follow.setUserId(userId);
        follow.setFollowUserId(followUserId);
        return save(follow);
    }

    protected boolean removeFollowRelation(Long userId, Long followUserId) {
        return remove(new QueryWrapper<Follow>()
                .eq("user_id", userId)
                .eq("follow_user_id", followUserId));
    }

    protected void addFollowCache(String key, Long followUserId) {
        stringRedisTemplate.opsForSet().add(key, followUserId.toString());
    }

    protected void removeFollowCache(String key, Long followUserId) {
        stringRedisTemplate.opsForSet().remove(key, followUserId.toString());
    }
}
