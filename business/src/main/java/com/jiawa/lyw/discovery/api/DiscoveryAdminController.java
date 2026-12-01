package com.jiawa.lyw.discovery.api;

import com.jiawa.lyw.discovery.application.DiscoveryRebuild;
import com.jiawa.lyw.resp.CommonResp;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class DiscoveryAdminController {
    private final ObjectProvider<DiscoveryRebuild> rebuild;
    public DiscoveryAdminController(ObjectProvider<DiscoveryRebuild> rebuild) { this.rebuild = rebuild; }

    @PostMapping("/admin/discovery/rebuild")
    public ResponseEntity<CommonResp<Void>> rebuild() {
        var service = rebuild.getIfAvailable();
        if (service == null) return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).build();
        try {
            service.rebuild();
            return ResponseEntity.ok(new CommonResp<>());
        } catch (IllegalStateException unavailable) {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).build();
        }
    }
}
