package com.peerpick.service.impl;

import cn.hutool.core.util.StrUtil;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.peerpick.dto.Result;
import com.peerpick.dto.UserDTO;
import com.peerpick.entity.Blog;
import com.peerpick.entity.BlogComments;
import com.peerpick.mapper.BlogCommentsMapper;
import com.peerpick.service.IBlogService;
import com.peerpick.service.IBlogCommentsService;
import com.peerpick.utils.SystemConstants;
import com.peerpick.utils.UserHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import jakarta.annotation.Resource;
import java.util.List;

/**
 * <p>
 *  服务实现类
 * </p>
 *
 */
@Service
public class BlogCommentsServiceImpl extends ServiceImpl<BlogCommentsMapper, BlogComments> implements IBlogCommentsService {

    @Resource
    private IBlogService blogService;

    @Override
    @Transactional
    public Result saveComment(BlogComments blogComments) {
        if (blogComments == null || blogComments.getBlogId() == null) {
            return Result.fail("探店id不能为空");
        }
        if (StrUtil.isBlank(blogComments.getContent())) {
            return Result.fail("评论内容不能为空");
        }
        UserDTO user = UserHolder.getUser();
        if (user == null) {
            return Result.fail("请先登录");
        }
        if (getBlogById(blogComments.getBlogId()) == null) {
            return Result.fail("笔记不存在");
        }

        blogComments.setUserId(user.getId());
        if (blogComments.getParentId() == null) {
            blogComments.setParentId(0L);
        }
        if (blogComments.getAnswerId() == null) {
            blogComments.setAnswerId(0L);
        }
        if (blogComments.getLiked() == null) {
            blogComments.setLiked(0);
        }
        if (blogComments.getStatus() == null) {
            blogComments.setStatus(Boolean.FALSE);
        }

        if (!saveCommentRecord(blogComments)) {
            return Result.fail("新增评论失败");
        }
        if (!incrementBlogCommentCount(blogComments.getBlogId())) {
            throw new IllegalStateException("更新笔记评论数失败");
        }
        return Result.ok(blogComments.getId());
    }

    @Override
    public Result queryBlogComments(Long blogId, Integer current, Long parentId) {
        if (blogId == null) {
            return Result.fail("探店id不能为空");
        }
        int pageNo = current == null || current < 1 ? 1 : current;
        long targetParentId = parentId == null ? 0L : parentId;
        return Result.ok(loadComments(blogId, targetParentId, pageNo));
    }

    protected Blog getBlogById(Long blogId) {
        return blogService.getById(blogId);
    }

    protected boolean saveCommentRecord(BlogComments blogComments) {
        return save(blogComments);
    }

    protected boolean incrementBlogCommentCount(Long blogId) {
        return blogService.update()
                .setSql("comments = comments + 1")
                .eq("id", blogId)
                .update();
    }

    protected List<BlogComments> loadComments(Long blogId, Long parentId, Integer current) {
        Page<BlogComments> page = query()
                .eq("blog_id", blogId)
                .eq("parent_id", parentId)
                .eq("status", false)
                .orderByDesc("liked")
                .orderByDesc("create_time")
                .page(new Page<>(current, SystemConstants.MAX_PAGE_SIZE));
        return page.getRecords();
    }
}
