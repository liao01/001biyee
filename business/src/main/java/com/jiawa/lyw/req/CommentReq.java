package com.jiawa.lyw.req;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

import java.util.Date;
import java.util.UUID;
import jakarta.validation.constraints.Size;

@Data
public class CommentReq {
    private Long id;

    private Long postId;

    private Long userId;

    private Long parentId;

    private Date createTime;
    @jakarta.validation.constraints.NotNull(message = "请求标识不能为空")
    private UUID commandId;
    @NotBlank(message = "内容不能为空")
    @Size(max = 500, message = "评论不能超过500字")
    private String content;
}
