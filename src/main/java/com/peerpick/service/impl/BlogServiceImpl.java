package com.peerpick.service.impl;

import cn.hutool.core.bean.BeanUtil;
import cn.hutool.core.util.StrUtil;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.peerpick.dto.Result;
import com.peerpick.dto.ScrollResult;
import com.peerpick.dto.UserDTO;
import com.peerpick.entity.Blog;
import com.peerpick.entity.Follow;
import com.peerpick.entity.User;
import com.peerpick.mapper.BlogMapper;
import com.peerpick.service.IBlogService;
import com.peerpick.service.IFollowService;
import com.peerpick.service.IUserService;
import com.peerpick.utils.SystemConstants;
import com.peerpick.utils.UserHolder;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ZSetOperations;
import org.springframework.stereotype.Service;

import jakarta.annotation.Resource;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import static com.peerpick.utils.RedisConstants.BLOG_LIKED_KEY;
import static com.peerpick.utils.RedisConstants.FEED_KEY;

/**
 * <p>
 * 服务实现类
 * </p>
 *
 */
@Service
public class BlogServiceImpl extends ServiceImpl<BlogMapper, Blog> implements IBlogService {

    @Resource
    private IUserService userService;

    @Resource
    private StringRedisTemplate stringRedisTemplate;

    @Resource
    private IFollowService followService;

    @Override
    public Result queryHotBlog(Integer current) {
        // 根据用户查询
        Page<Blog> page = query()
                .orderByDesc("liked")
                .page(new Page<>(current, SystemConstants.MAX_PAGE_SIZE));
        // 获取当前页数据
        List<Blog> records = page.getRecords();
        // 查询用户
        records.forEach(blog -> {
            this.queryBlogUser(blog);
            this.isBlogLiked(blog);
        });
        return Result.ok(records);
    }

    @Override
    public Result queryBlogById(Long id) {
        // 1.查询blog
        Blog blog = getById(id);
        if (blog == null) {
            return Result.fail("笔记不存在！");
        }
        // 2.查询blog有关的用户
        queryBlogUser(blog);
        // 3.查询blog是否被点赞
        isBlogLiked(blog);
        return Result.ok(blog);
    }

    private void isBlogLiked(Blog blog) {
        // 1.获取登录用户
        UserDTO user = UserHolder.getUser();
        if (user == null) {
            // 用户未登录，无需查询是否点赞
            return;
        }
        Long userId = user.getId();
        // 2.判断当前登录用户是否已经点赞
        String key = "blog:liked:" + blog.getId();
        Double score = stringRedisTemplate.opsForZSet().score(key, userId.toString());
        blog.setIsLike(score != null);
    }

    @Override
    public Result likeBlog(Long id) {
        // 1.获取登录用户
        UserDTO user = UserHolder.getUser();
        if (user == null) {
            return Result.fail("请先登录");
        }
        if (id == null) {
            return Result.fail("笔记不存在！");
        }
        Blog blog = loadBlog(id);
        if (blog == null) {
            return Result.fail("笔记不存在！");
        }
        Long userId = user.getId();
        // 2.判断当前登录用户是否已经点赞
        String key = BLOG_LIKED_KEY + id;
        Double score = getBlogLikeScore(key, userId);
        if (score == null) {
            // 3.如果未点赞，可以点赞
            // 3.1.数据库点赞数 + 1
            boolean isSuccess = incrementBlogLike(id);
            // 3.2.保存用户到Redis的set集合  zadd key value score
            if (isSuccess) {
                addBlogLikeToCache(key, userId);
            }
        } else {
            // 4.如果已点赞，取消点赞
            // 4.1.数据库点赞数 -1
            boolean isSuccess = decrementBlogLike(id);
            // 4.2.把用户从Redis的set集合移除
            if (isSuccess) {
                removeBlogLikeFromCache(key, userId);
            }
        }
        return Result.ok();
    }

    protected Blog loadBlog(Long id) {
        return getById(id);
    }

    protected Double getBlogLikeScore(String key, Long userId) {
        return stringRedisTemplate.opsForZSet().score(key, userId.toString());
    }

    protected boolean incrementBlogLike(Long id) {
        return update().setSql("liked = liked + 1").eq("id", id).update();
    }

    protected boolean decrementBlogLike(Long id) {
        return update().setSql("liked = liked - 1").eq("id", id).update();
    }

    protected void addBlogLikeToCache(String key, Long userId) {
        stringRedisTemplate.opsForZSet().add(key, userId.toString(), System.currentTimeMillis());
    }

    protected void removeBlogLikeFromCache(String key, Long userId) {
        stringRedisTemplate.opsForZSet().remove(key, userId.toString());
    }

    @Override
    public Result queryBlogLikes(Long id) {
        String key = BLOG_LIKED_KEY + id;
        // 1.查询top5的点赞用户 zrange key 0 4
        Set<String> top5 = stringRedisTemplate.opsForZSet().range(key, 0, 4);
        if (top5 == null || top5.isEmpty()) {
            return Result.ok(Collections.emptyList());
        }
        // 2.解析出其中的用户id
        List<Long> ids = top5.stream().map(Long::valueOf).collect(Collectors.toList());
        String idStr = StrUtil.join(",", ids);
        // 3.根据用户id查询用户 WHERE id IN ( 5 , 1 ) ORDER BY FIELD(id, 5, 1)
        List<UserDTO> userDTOS = userService.query()
                .in("id", ids).last("ORDER BY FIELD(id," + idStr + ")").list()
                .stream()
                .map(user -> BeanUtil.copyProperties(user, UserDTO.class))
                .collect(Collectors.toList());
        // 4.返回
        return Result.ok(userDTOS);
    }

    @Override
    public Result saveBlog(Blog blog) {
        // 1.获取登录用户
        UserDTO user = UserHolder.getUser();
        blog.setUserId(user.getId());
        // 2.保存探店笔记
        boolean isSuccess = save(blog);
        if(!isSuccess){
            return Result.fail("新增笔记失败!");
        }
        // 3.查询笔记作者的所有粉丝 select * from tb_follow where follow_user_id = ?
        List<Follow> follows = followService.query().eq("follow_user_id", user.getId()).list();
        // 4.推送笔记id给所有粉丝
        for (Follow follow : follows) {
            // 4.1.获取粉丝id
            Long userId = follow.getUserId();
            // 4.2.推送
            String key = FEED_KEY + userId;
            stringRedisTemplate.opsForZSet().add(key, blog.getId().toString(), System.currentTimeMillis());
        }
        // 5.返回id
        return Result.ok(blog.getId());
    }

    @Override
    public Result queryBlogOfFollow(Long max, Integer offset) {
        // 1.获取当前用户
        Long userId = UserHolder.getUser().getId();
        Set<ZSetOperations.TypedTuple<String>> typedTuples = queryFeedEntries(userId, max, offset);
        if (typedTuples == null || typedTuples.isEmpty()) {
            return Result.ok(buildScrollResult(Collections.emptyList(), normalizeMinTime(max), normalizeOffset(offset)));
        }
        // 4.解析数据：blogId、minTime（时间戳）、offset
        List<Long> ids = new ArrayList<>(typedTuples.size());
        long minTime = 0; // 2
        int os = 1; // 2
        for (ZSetOperations.TypedTuple<String> tuple : typedTuples) { // 5 4 4 2 2
            // 4.1.获取id
            ids.add(Long.valueOf(tuple.getValue()));
            // 4.2.获取分数(时间戳）
            long time = tuple.getScore().longValue();
            if(time == minTime){
                os++;
            }else{
                minTime = time;
                os = 1;
            }
        }
        os = resolveOffset(max, offset, minTime, os);

        // 5.根据id查询blog
        List<Blog> blogs = loadBlogsByIds(ids);
        enrichBlogs(blogs);

        // 6.封装并返回
        return Result.ok(buildScrollResult(blogs, minTime, os));
    }

    protected Set<ZSetOperations.TypedTuple<String>> queryFeedEntries(Long userId, Long max, Integer offset) {
        String key = FEED_KEY + userId;
        return stringRedisTemplate.opsForZSet()
                .reverseRangeByScoreWithScores(key, 0, normalizeMinTime(max), normalizeOffset(offset), 2);
    }

    protected List<Blog> loadBlogsByIds(List<Long> ids) {
        if (ids == null || ids.isEmpty()) {
            return Collections.emptyList();
        }
        String idStr = StrUtil.join(",", ids);
        return query().in("id", ids).last("ORDER BY FIELD(id," + idStr + ")").list();
    }

    protected void enrichBlogs(List<Blog> blogs) {
        for (Blog blog : blogs) {
            queryBlogUser(blog);
            isBlogLiked(blog);
        }
    }

    protected ScrollResult buildScrollResult(List<?> blogs, long minTime, int offset) {
        ScrollResult result = new ScrollResult();
        result.setList(blogs);
        result.setMinTime(minTime);
        result.setOffset(offset);
        return result;
    }

    protected long normalizeMinTime(Long max) {
        return max == null ? 0L : max;
    }

    protected int normalizeOffset(Integer offset) {
        return offset == null || offset < 0 ? 0 : offset;
    }

    protected int resolveOffset(Long max, Integer offset, long minTime, int duplicateCount) {
        int normalizedOffset = normalizeOffset(offset);
        return max != null && minTime == max ? duplicateCount : duplicateCount + normalizedOffset;
    }

    private void queryBlogUser(Blog blog) {
        Long userId = blog.getUserId();
        User user = userService.getById(userId);
        blog.setName(user.getNickName());
        blog.setIcon(user.getIcon());
    }
}
