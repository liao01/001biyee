package com.jiawa.lyw.recommendation.api;

import com.jiawa.lyw.identity.domain.IdentityException;
import com.jiawa.lyw.resp.CommonResp;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@Order(Ordered.HIGHEST_PRECEDENCE)
@RestControllerAdvice(assignableTypes = {PreferenceController.class, RecommendationController.class})
public final class PreferenceExceptionHandler {
    @ExceptionHandler(IdentityException.class)
    public ResponseEntity<CommonResp<Void>> unauthenticated() { return failure(401, "请先登录"); }
    @ExceptionHandler({IllegalArgumentException.class, HttpMessageNotReadableException.class})
    public ResponseEntity<CommonResp<Void>> invalid() { return failure(400, "旅行偏好无效"); }
    @ExceptionHandler(Exception.class)
    public ResponseEntity<CommonResp<Void>> unavailable() { return failure(500, "旅行偏好暂时不可用"); }

    private static ResponseEntity<CommonResp<Void>> failure(int status, String message) {
        var response = new CommonResp<Void>(); response.setSuccess(false); response.setMessage(message);
        return ResponseEntity.status(status).cacheControl(CacheControl.noStore()).body(response);
    }
}
