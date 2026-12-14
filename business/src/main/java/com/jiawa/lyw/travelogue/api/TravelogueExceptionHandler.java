package com.jiawa.lyw.travelogue.api;

import com.jiawa.lyw.identity.domain.IdentityException;
import com.jiawa.lyw.itinerary.domain.ItineraryException;
import com.jiawa.lyw.resp.CommonResp;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@Order(Ordered.HIGHEST_PRECEDENCE)
@RestControllerAdvice(assignableTypes = TravelogueController.class)
public class TravelogueExceptionHandler {
    @ExceptionHandler(IdentityException.class)
    ResponseEntity<CommonResp<Void>> unauthorized() { return failure(401, "请先登录"); }
    @ExceptionHandler(ItineraryException.class)
    ResponseEntity<CommonResp<Void>> missing() { return failure(404, "行程不存在"); }
    @ExceptionHandler({IllegalArgumentException.class, HttpMessageNotReadableException.class, com.jiawa.lyw.exception.BusinessException.class})
    ResponseEntity<CommonResp<Void>> invalid() { return failure(400, "游记请求无效"); }
    @ExceptionHandler({IllegalStateException.class, org.springframework.dao.DuplicateKeyException.class})
    ResponseEntity<CommonResp<Void>> conflict() { return failure(409, "游记请求冲突或服务暂不可用"); }
    @ExceptionHandler(Exception.class)
    ResponseEntity<CommonResp<Void>> unavailable() { return failure(500, "游记服务暂时不可用"); }

    private static ResponseEntity<CommonResp<Void>> failure(int status, String message) {
        var response = new CommonResp<Void>();
        response.setSuccess(false);
        response.setMessage(message);
        return ResponseEntity.status(status).cacheControl(CacheControl.noStore()).body(response);
    }
}
