package com.jiawa.lyw.controller.admin;

import com.jiawa.lyw.req.DelPostReq;
import com.jiawa.lyw.req.PageReq;
import com.jiawa.lyw.resp.CommonResp;
import com.jiawa.lyw.resp.PageResp;
import com.jiawa.lyw.resp.PostCategoryResp;
import com.jiawa.lyw.resp.PostUserResp;
import com.jiawa.lyw.service.PostCategoryService;
import com.jiawa.lyw.service.PostService;
import jakarta.annotation.Resource;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/admin/post")
public class PostAdminController {
    @Resource
    private PostService postService;
    @Resource
    private PostCategoryService postCategoryService;

    @GetMapping("/searchPage")
    public CommonResp<PageResp<PostUserResp>> searchPage(@Valid PageReq req, String keyword, String categoryCode) {
        return new CommonResp<>(postService.searchForAdmin(req, keyword, categoryCode));
    }

    @GetMapping("/categories")
    public CommonResp<List<PostCategoryResp>> categories() {
        return new CommonResp<>(postCategoryService.listEnabled());
    }

    @PostMapping("/del")
    public CommonResp<Object> delete(@Valid @RequestBody DelPostReq req) {
        postService.deleteByAdmin(req);
        return new CommonResp<>();
    }
}
