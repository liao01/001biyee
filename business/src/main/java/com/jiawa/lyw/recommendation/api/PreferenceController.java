package com.jiawa.lyw.recommendation.api;

import com.jiawa.lyw.identity.application.CurrentMemberProvider;
import com.jiawa.lyw.recommendation.application.PreferenceService;
import com.jiawa.lyw.recommendation.domain.TravelPreferences;
import com.jiawa.lyw.resp.CommonResp;
import java.util.Arrays;
import java.util.List;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/web/recommendations/preferences")
public class PreferenceController {
    private final PreferenceService preferences;
    private final CurrentMemberProvider member;
    public PreferenceController(PreferenceService preferences, CurrentMemberProvider member) {
        this.preferences = preferences; this.member = member;
    }

    @GetMapping
    public ResponseEntity<CommonResp<TravelPreferences>> get() { return ok(preferences.get(member.memberId())); }

    @GetMapping("/choices")
    public ResponseEntity<CommonResp<List<Choice>>> choices() {
        member.memberId();
        return ok(Arrays.stream(TravelPreferences.Pace.values()).map(pace -> new Choice(pace.name(), pace.label())).toList());
    }

    @PutMapping
    public ResponseEntity<CommonResp<TravelPreferences>> save(@RequestBody TravelPreferences request) {
        preferences.save(member.memberId(), request);
        return ok(preferences.get(member.memberId()));
    }

    private static <T> ResponseEntity<CommonResp<T>> ok(T content) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(new CommonResp<>(content));
    }
    public record Choice(String value, String label) { }
}
