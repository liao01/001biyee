package com.jiawa.lyw.service;

import cn.hutool.core.util.IdUtil;
import com.github.pagehelper.PageHelper;
import com.github.pagehelper.PageInfo;
import com.jiawa.lyw.context.LoginMemberContext;
import com.jiawa.lyw.config.StorageProperties;
import com.jiawa.lyw.domain.*;
import com.jiawa.lyw.enums.PostStatusEnum;
import com.jiawa.lyw.exception.BusinessException;
import com.jiawa.lyw.exception.BusinessExceptionEnum;
import com.jiawa.lyw.mapper.*;
import com.jiawa.lyw.req.*;
import com.jiawa.lyw.resp.*;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.Date;
import java.util.List;
import java.util.concurrent.TimeUnit;

@Service

@Slf4j
public class PostService {
    @Autowired
    private PostMapper postMapper;

    @Autowired
    private PostImageMapper postImageMapper;

    @Autowired
    private tagsMapper tagsMapper;

    @Autowired
    private postTagMapper postTagMapper;

    @Autowired
    private PostMapperCust postMapperCust;

    @Autowired
    private ApplicationEventPublisher eventPublisher;

    @Autowired
    private PostCategoryService postCategoryService;

    @Autowired
    private StorageProperties storageProperties;

    @Resource
    private StringRedisTemplate stringRedisTemplate;

    @Resource
    private UserFollowService userFollowService;

    void saveApproved(PostReq req, long authorId, long postID) throws IOException {
        postCategoryService.requireEnabled(req.getCategoryCode());
        List<PostReq.PostImage> images = req.getImages();
        if (images == null || images.isEmpty() || images.size() > 8) throw new BusinessException(BusinessExceptionEnum.IMAGE_NO_ERROR);
        var decoded = images.stream().map(img -> PostImageInput.decode(img.getImageUrl())).toList();
        if (decoded.stream().mapToLong(image -> image.bytes().length).sum() > 4L * 1024 * 1024)
            throw new IllegalArgumentException("图片总大小不能超过 4 MiB");

        Date now = new Date();

        log.info("开始保存帖子开始:{}", postID);

        Post post = new Post();
        post.setId(postID);
        post.setUserId(authorId);
        post.setTitle(req.getTitle());
        post.setContent(req.getContent());
        post.setStatus(PostStatusEnum.OPEN.getCode());
        post.setCategoryCode(req.getCategoryCode());
        post.setCreateTime(now);
        post.setUpdateTime(now);
        postMapper.insert(post);

        log.info("保存帖子图片开始:{}", postID);
        Path uploadDir = storageProperties.postsDir();
        Files.createDirectories(uploadDir);

        var createdFiles = new java.util.ArrayList<Path>();
        if (org.springframework.transaction.support.TransactionSynchronizationManager.isSynchronizationActive()) {
            org.springframework.transaction.support.TransactionSynchronizationManager.registerSynchronization(new org.springframework.transaction.support.TransactionSynchronization() {
                @Override public void afterCompletion(int status) {
                    if (status != STATUS_COMMITTED) for (Path file : createdFiles) {
                        try { Files.deleteIfExists(file); } catch (IOException failure) { log.warn("清理回滚图片失败", failure); }
                    }
                }
            });
        }
        for (int i = 0; i < images.size(); i++) {
            PostReq.PostImage img = images.get(i);
            var image = decoded.get(i);
            String newFileName = java.util.UUID.randomUUID().toString().replace("-", "") + image.suffix();
            Path destination = uploadDir.resolve(newFileName);
            Files.createFile(destination);
            createdFiles.add(destination);
            Files.write(destination, image.bytes(), java.nio.file.StandardOpenOption.WRITE);

            // 保存到数据库
            PostImage postImage = new PostImage();
            postImage.setId(IdUtil.getSnowflakeNextId());
            postImage.setPostId(postID);
            postImage.setImageUrl("/uploads/" + newFileName); // 数据库存储相对路径
            postImage.setSeq(img.getSeq());
            postImage.setDescription(img.getDescription() != null ? img.getDescription() : "");
            postImageMapper.insert(postImage);
        }


        // 保存标签逻辑保持不变
        log.info("保存tag表开始:{}", postID);
        for (PostReq.TagDTO tagDTO : req.getTags() == null ? List.<PostReq.TagDTO>of() : req.getTags()) {
            String tagName = tagDTO.getName();
            tagsExample tagsExample = new tagsExample();
            tagsExample.createCriteria().andNameEqualTo(tagName);

            long count = tagsMapper.countByExample(tagsExample);
            Long tagId;
            if (count == 0) {
                tags newTag = new tags();
                newTag.setId(IdUtil.getSnowflakeNextId());
                newTag.setName(tagName);
                tagsMapper.insert(newTag);
                tagId = newTag.getId();
            } else {
                List<tags> existingTags = tagsMapper.selectByExample(tagsExample);
                tagId = existingTags.get(0).getId();
            }

            postTag postTag = new postTag();
            postTag.setId(IdUtil.getSnowflakeNextId());
            postTag.setPostId(postID);
            postTag.setTagId(tagId);
            postTagMapper.insert(postTag);
        }

        // Redis 今日新增帖子数 +1
        Runnable increment = () -> {
            try {
                String key = "post:count:" + LocalDate.now();
                stringRedisTemplate.opsForValue().increment(key);
                stringRedisTemplate.expire(key, 7, TimeUnit.DAYS);
            } catch (RuntimeException failure) { log.warn("帖子计数缓存更新失败"); }
        };
        if (org.springframework.transaction.support.TransactionSynchronizationManager.isSynchronizationActive()) {
            org.springframework.transaction.support.TransactionSynchronizationManager.registerSynchronization(new org.springframework.transaction.support.TransactionSynchronization() {
                @Override public void afterCommit() { increment.run(); }
            });
        } else increment.run();

        log.info("保存帖子结束:{}", postID);
    }

    public List<Post> findPostIds(Long PostId) {
        PostExample postExample = new PostExample();
        PostExample.Criteria criteria = postExample.createCriteria();
        criteria.andIdEqualTo(PostId);
        return postMapper.selectByExample(postExample);
    }

    public List<PostResp> findAll(String view, String categoryCode) {
        log.info("查找全部数据开始");
        String normalizedView = "LATEST".equalsIgnoreCase(view) ? "LATEST" : "RECOMMENDED";
        String normalizedCategory = categoryCode == null || categoryCode.isBlank() ? null : categoryCode;
        if (normalizedCategory != null) {
            postCategoryService.requireEnabled(normalizedCategory);
        }
        return postMapperCust.findAll(normalizedView, normalizedCategory);
    }

    public List<PostResp> searchPostsByKeyword(PostSearchReq req) {
        log.info("检索内容开始:{}", req);

        List<PostResp> list = postMapperCust.searchPostsByKeyword(req.getKeyword());
        log.info("检索内容结束:{}", list);
        return list;
    }

    public PageResp<PostUserResp> selectPostDetailsByUserId(PageReq pageReq) {
        log.info("用户检索内容开始:{}", LoginMemberContext.getId());

        // 开启分页
        PageHelper.startPage(pageReq.getPage(), pageReq.getSize());

        List<PostUserResp> list = postMapperCust.selectPostDetailsByUserId(LoginMemberContext.getId());

        // 构造分页信息
        PageInfo<PostUserResp> pageInfo = new PageInfo<>(list);

        PageResp<PostUserResp> pageResp = new PageResp<>();
        pageResp.setTotal(pageInfo.getTotal());
        pageResp.setPage(list);

        log.info("用户检索内容结束:{}", LoginMemberContext.getId());
        return pageResp;
    }

    /**
     * 根据userid查询所有该用户信息 */
    public List<PostResp> selectPostDetailsByPostId(UserPostQueryReq req) {
        log.info("查询用户信息开始:{},当前用户:{}", req.getUserid(),LoginMemberContext.getId());
        List<PostResp> list = postMapperCust.UserPostQuery(Long.valueOf(req.getUserid()));
        log.info("查询用户信息结束:{},当前用户:{}", req.getUserid(),LoginMemberContext.getId());
        return list;

    }

    /**
     * 根据userid查询所有该用户信息 */
    public List<PostResp> listFavoritePostsByUserId(UserPostQueryReq req) {
        log.info("查询用户收藏信息开始:{},当前用户:{}", req.getUserid(),LoginMemberContext.getId());
        List<PostResp> list = postMapperCust.listFavoritePostsByUserId(Long.valueOf(req.getUserid()));
        log.info("查询用户收藏信息结束:{},当前用户:{}", req.getUserid(),LoginMemberContext.getId());
        return list;

    }

    @Transactional
    public boolean del(DelPostReq req) {
        var member = LoginMemberContext.getMember();
        if (member == null || member.getId() == null || req == null || req.getPostId() == null) {
            return false;
        }
        Long postId = req.getPostId();
        int updated = postMapperCust.updateStatusForAuthor(postId, member.getId(), PostStatusEnum.DELETE.getCode());
        if (updated == 0) {
            return false;
        }
        eventPublisher.publishEvent(new PublicPostDeleted(postId));
        return true;
    }

    /**
     * 查询帖子总数 */
    public StatisticResp getPostCount(){
        StatisticResp statisticResp = new StatisticResp();

        PostExample postExample = new PostExample();
        PostExample.Criteria criteria = postExample.createCriteria();
        criteria.andStatusEqualTo(PostStatusEnum.OPEN.getCode());

        long totalPostCount = postMapper.countByExample(postExample);
        statisticResp.setPostCount(totalPostCount);

        return statisticResp;
    }

    public StatisticResp selectDailyPostCountLast30Days(){
        StatisticResp statisticResp = new StatisticResp();

        List<StatisticDateResp> statisticResps = postMapperCust.selectDailyPostCountLast30Days();
        statisticResp.setSelectDailyPostCountLast30Days(userFollowService.fill30(statisticResps));

        return statisticResp;
    }
}
