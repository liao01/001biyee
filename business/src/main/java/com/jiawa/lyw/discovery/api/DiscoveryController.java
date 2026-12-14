package com.jiawa.lyw.discovery.api;

import com.jiawa.lyw.discovery.application.DiscoverySearch;
import com.jiawa.lyw.discovery.application.DiscoveryIndex;
import com.jiawa.lyw.discovery.domain.DiscoveryKind;
import com.jiawa.lyw.resp.CommonResp;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.RequestBody;

@RestController
public class DiscoveryController {
    public record CursorRequest(String cursor) { }
    private final ObjectProvider<DiscoverySearch> search;

    public DiscoveryController(ObjectProvider<DiscoverySearch> search) { this.search = search; }

    @GetMapping("/web/discovery/types")
    public CommonResp<java.util.List<DiscoveryKind.Option>> types() { return new CommonResp<>(DiscoveryKind.options()); }

    @DeleteMapping("/web/discovery/cursor")
    public ResponseEntity<Void> closeCursor(@RequestBody CursorRequest request) {
        var service = search.getIfAvailable();
        if (service == null) return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).build();
        try {
            service.closeCursor(request.cursor());
            return ResponseEntity.noContent().header(HttpHeaders.CACHE_CONTROL, "no-store").build();
        } catch (IllegalArgumentException invalid) {
            return ResponseEntity.badRequest().header(HttpHeaders.CACHE_CONTROL, "no-store").build();
        } catch (IllegalStateException unavailable) {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).header(HttpHeaders.CACHE_CONTROL, "no-store").build();
        }
    }

    @GetMapping("/web/discovery")
    public ResponseEntity<CommonResp<DiscoverySearch.Page>> search(
            @RequestParam String type, @RequestParam(defaultValue = "") String keyword,
            @RequestParam(required = false) String cursor, @RequestParam(defaultValue = "20") int limit) {
        var service = search.getIfAvailable();
        if (service == null) return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).build();
        try {
            return ResponseEntity.ok().header(HttpHeaders.CACHE_CONTROL, "no-store")
                    .body(new CommonResp<>(service.search(type, keyword, cursor, limit)));
        } catch (DiscoveryIndex.SnapshotExpired expired) {
            return ResponseEntity.status(HttpStatus.GONE).header(HttpHeaders.CACHE_CONTROL, "no-store").build();
        } catch (IllegalArgumentException invalid) {
            return ResponseEntity.badRequest().header(HttpHeaders.CACHE_CONTROL, "no-store").build();
        } catch (IllegalStateException unavailable) {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).header(HttpHeaders.CACHE_CONTROL, "no-store").build();
        }
    }
}
