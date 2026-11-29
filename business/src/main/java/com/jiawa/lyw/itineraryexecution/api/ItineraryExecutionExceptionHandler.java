package com.jiawa.lyw.itineraryexecution.api;

import com.jiawa.lyw.identity.domain.IdentityException;
import com.jiawa.lyw.itinerary.domain.ItineraryException;
import com.jiawa.lyw.itineraryexpense.domain.ExpenseException;
import com.jiawa.lyw.resp.CommonResp;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@Order(Ordered.HIGHEST_PRECEDENCE)
@RestControllerAdvice(assignableTypes = ItineraryExecutionController.class)
public class ItineraryExecutionExceptionHandler {
    @ExceptionHandler(ItineraryException.class)
    public ResponseEntity<CommonResp<Void>> notFound() {
        return failure(404, "行程不存在");
    }

    @ExceptionHandler(IdentityException.class)
    public ResponseEntity<CommonResp<Void>> unauthenticated() {
        return failure(401, "请先登录");
    }

    @ExceptionHandler({IllegalArgumentException.class, HttpMessageNotReadableException.class, ExpenseException.class})
    public ResponseEntity<CommonResp<Void>> invalid() {
        return failure(400, "执行记录信息无效");
    }

    @ExceptionHandler(IllegalStateException.class)
    public ResponseEntity<CommonResp<Void>> conflict() {
        return failure(409, "执行命令冲突");
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<CommonResp<Void>> unavailable() {
        return failure(500, "执行记录服务暂时不可用");
    }

    private static ResponseEntity<CommonResp<Void>> failure(int status, String message) {
        var response = new CommonResp<Void>();
        response.setSuccess(false);
        response.setMessage(message);
        return ResponseEntity.status(status).cacheControl(CacheControl.noStore()).body(response);
    }
}
