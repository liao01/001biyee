package com.jiawa.lyw.recommendation.api;

import com.jiawa.lyw.identity.application.CurrentMemberProvider;
import com.jiawa.lyw.recommendation.application.RecommendationService;
import com.jiawa.lyw.resp.CommonResp;
import java.util.List;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/web/recommendations")
public class RecommendationController {
    private final RecommendationService recommendations;
    private final CurrentMemberProvider member;
    public RecommendationController(RecommendationService recommendations, CurrentMemberProvider member) {
        this.recommendations = recommendations; this.member = member;
    }

    @GetMapping
    public ResponseEntity<CommonResp<Response>> list(@RequestParam(defaultValue = "30") int limit) {
        var items = recommendations.recommend(member.memberId(), limit).stream().map(result -> {
            var item = result.candidate();
            return new Item(item.type(), item.id(), item.title(), item.sourceTitle(), result.reasons());
        }).toList();
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(new CommonResp<>(new Response(items, "公开内容暂未提供可比较的预算")));
    }

    public record Item(String type, String id, String title, String sourceTitle, List<String> reasons) { }
    public record Response(List<Item> items, String budgetNotice) { }
}
