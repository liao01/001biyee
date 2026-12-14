package com.jiawa.lyw.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jiawa.lyw.config.StorageProperties;
import com.jiawa.lyw.enums.PostStatusEnum;
import com.jiawa.lyw.moderation.application.*;
import com.jiawa.lyw.travelogue.application.PublishedTravelogueCommand;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.nio.file.*;
import java.util.*;

@Service
public class CommunityReportSource implements ReportSource {
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    private final ModerationVisibility visibility;
    private final ObjectProvider<PublishedTravelogueCommand> links;
    private final ObjectProvider<PostModerationService> posts;
    private final ObjectProvider<StorageProperties> storage;
    private final ApplicationEventPublisher events;

    public CommunityReportSource(JdbcTemplate jdbc, ObjectMapper json, ModerationVisibility visibility,
            ObjectProvider<PublishedTravelogueCommand> links, ObjectProvider<PostModerationService> posts,
            ObjectProvider<StorageProperties> storage, ApplicationEventPublisher events) {
        this.jdbc = jdbc;
        this.json = json;
        this.visibility = visibility;
        this.links = links;
        this.posts = posts;
        this.storage = storage;
        this.events = events;
    }
    private record LegacyPost(String category, List<String> images) {}
    private record Post(long author, String title, String content, String category, String status) {}

    public boolean supports(Surface surface) { return surface == Surface.POST || surface == Surface.COMMENT; }

    private Post lockPost(long id) { return post(id, true); }

    private Post post(long id, boolean lock) {
        return jdbc.query("SELECT user_id,title,content,category_code,status FROM post WHERE id=?" + (lock ? " FOR UPDATE" : ""),
                (r,n)->new Post(r.getLong(1),Objects.toString(r.getString(2),""),r.getString(3),r.getString(4),r.getString(5)),
                id).stream().findFirst().orElseThrow(IllegalStateException::new);
    }

    private List<String> paths(long id) { return paths(id, true); }

    private List<String> paths(long id, boolean lock) {
        return jdbc.query("SELECT image_url FROM post_image WHERE post_id=? ORDER BY seq,id" + (lock ? " FOR UPDATE" : ""),
                (r,n)->Objects.toString(r.getString(1),""),id);
    }

    private Evidence comment(long id, boolean requireVisible) { return comment(id, requireVisible, true); }

    private Evidence comment(long id, boolean requireVisible, boolean lock) {
        var parent = jdbc.query("SELECT post_id FROM comment WHERE id=?", (r,n)->r.getLong(1),id)
                .stream().findFirst().orElseThrow(IllegalStateException::new);
        if (!PostStatusEnum.OPEN.getCode().equals(post(parent, lock).status())) throw new IllegalStateException();
        var result = jdbc.query("SELECT user_id,content,moderation_version FROM comment WHERE id=? AND post_id=?" + (lock ? " FOR UPDATE" : ""),
                (r,n)->new Evidence(ContentRiskService.Kind.COMMENT,Long.toString(id),r.getLong(1),r.getLong(3),
                        "评论",r.getString(2),null,parent.toString()), id,parent).stream().findFirst().orElseThrow(IllegalStateException::new);
        if (requireVisible && !visibility.hiddenComments(Map.of(result.target(),
                new ModerationVisibility.CommentVersion(result.content(),result.version()))).isEmpty())
            throw new IllegalStateException("评论不可见");
        return result;
    }

    public Evidence readPublic(Surface surface, String publicId) { return publicEvidence(surface, publicId, false); }

    public Evidence lockPublic(Surface surface, String publicId) { return publicEvidence(surface, publicId, true); }

    private Evidence publicEvidence(Surface surface, String publicId, boolean lock) {
        long id = Long.parseLong(publicId);
        if (surface==Surface.COMMENT) return comment(id,true,lock);
        var post = post(id, lock);
        if (!PostStatusEnum.OPEN.getCode().equals(post.status())) throw new IllegalStateException("帖子不可见");
        UUID command = links.getObject().findByPost(id).orElse(null);
        var kind = command==null ? ContentRiskService.Kind.POST : ContentRiskService.Kind.TRAVELOGUE;
        try {
            return new Evidence(kind,publicId,post.author(),0,post.title(),text(post),command,
                    json.writeValueAsString(new LegacyPost(post.category(),paths(id, lock))));
        } catch (com.fasterxml.jackson.core.JsonProcessingException e) { throw new IllegalStateException(); }
    }

    private String text(Post post) {
        return post.content()==null || post.content().isBlank() ? "（无正文）" : post.content();
    }

    private LegacyPost legacyPost(ModerationReviewService.Case entry) {
        try { return json.readValue(entry.candidatePayload().substring(LEGACY.length()), LegacyPost.class); }
        catch (com.fasterxml.jackson.core.JsonProcessingException e) { throw new IllegalStateException(); }
    }

    public void applyLegacy(ModerationReviewService.Case entry, ModerationReviewService.Action action, ModerationPermit permit) {
        permit.require(entry,action);
        var candidate = entry.candidate();
        long id = Long.parseLong(entry.target());
        if (candidate.kind()==ContentRiskService.Kind.COMMENT) {
            var current = comment(id,false);
            if (current.author()!=candidate.authorId() || current.version()!=entry.sourceVersion()
                    || !current.content().equals(candidate.content()) || !(LEGACY+current.legacyData()).equals(entry.candidatePayload()))
                throw new IllegalStateException("评论版本已变化");
            return; // The common visibility projection hides this exact version.
        }
        var current = lockPost(id);
        String expected = switch (entry.state()) {
            case RESTRICTED -> PostStatusEnum.GRASS.getCode();
            case DELETED -> PostStatusEnum.DELETE.getCode();
            default -> PostStatusEnum.OPEN.getCode();
        };
        if (!expected.equals(current.status()) || candidate.authorId()!=current.author() || !candidate.title().equals(current.title())
                || !candidate.content().equals(text(current)) || !legacyPost(entry).equals(new LegacyPost(current.category(),paths(id))))
            throw new IllegalStateException("公开内容已变化");
        String next = switch (action) {
            case APPROVE -> PostStatusEnum.OPEN.getCode();
            case RESTRICT -> PostStatusEnum.GRASS.getCode();
            case DELETE -> PostStatusEnum.DELETE.getCode();
        };
        if (!expected.equals(next) && jdbc.update("UPDATE post SET status=? WHERE id=? AND status=?",next,id,expected)!=1)
            throw new IllegalStateException();
        if (action!=ModerationReviewService.Action.APPROVE) events.publishEvent(new PublicPostDeleted(id));
    }

    public int images(ModerationReviewService.Case entry) {
        if (entry.candidate().kind()!=ContentRiskService.Kind.POST) return 0;
        return ReportSource.legacy(entry) ? legacyPost(entry).images().size() : posts.getObject().attachmentCount(entry);
    }

    public ModerationTarget.Attachment image(ModerationReviewService.Case entry, int index) {
        if (index<0 || index>=images(entry)) throw new IllegalArgumentException();
        if (!ReportSource.legacy(entry)) return posts.getObject().reportedImage(entry,index);
        var url=legacyPost(entry).images().get(index);
        if (!url.matches("/uploads/[A-Za-z0-9_-]{1,195}\\.(?i:png|jpg|jpeg|gif|webp)")) throw new IllegalStateException();
        Path file=storage.getObject().postsDir().resolve(url.substring("/uploads/".length()));
        String suffix=url.substring(url.lastIndexOf('.')+1).toLowerCase(Locale.ROOT);
        String mime="image/"+(suffix.equals("jpg")?"jpeg":suffix);
        try (var input=Files.newInputStream(file,LinkOption.NOFOLLOW_LINKS)) {
            byte[] bytes=input.readNBytes(PostImageInput.MAX_BYTES+1);
            if (bytes.length>PostImageInput.MAX_BYTES) throw new IllegalStateException();
            PostImageInput.decode("data:"+mime+";base64,"+Base64.getEncoder().encodeToString(bytes));
            return new ModerationTarget.Attachment(mime,bytes);
        } catch (java.io.IOException e) { throw new IllegalStateException("历史图片不可用"); }
    }
}
