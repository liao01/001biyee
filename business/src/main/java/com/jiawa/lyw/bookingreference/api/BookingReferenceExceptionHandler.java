package com.jiawa.lyw.bookingreference.api;

import com.jiawa.lyw.bookingreference.domain.BookingReferenceError;
import com.jiawa.lyw.bookingreference.domain.BookingReferenceException;
import com.jiawa.lyw.identity.domain.IdentityException;
import com.jiawa.lyw.itinerary.domain.ItineraryException;
import com.jiawa.lyw.resp.CommonResp;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

@Slf4j
@Order(Ordered.HIGHEST_PRECEDENCE)
@RestControllerAdvice(assignableTypes = BookingReferenceController.class)
public class BookingReferenceExceptionHandler {
    @ExceptionHandler(BookingReferenceException.class)
    public ResponseEntity<CommonResp<BookingReferenceHttpModels.ErrorContent>> bookingReferenceFailure(
            BookingReferenceException exception
    ) {
        int status = switch (exception.error()) {
            case REFERENCE_DAY_NOT_FOUND -> 404;
            case IDEMPOTENCY_CONFLICT -> 409;
            case PROVIDER_UNAVAILABLE -> 503;
            default -> 400;
        };
        return failure(status, exception.error(), safeMessage(exception.error()));
    }

    @ExceptionHandler(ItineraryException.class)
    public ResponseEntity<CommonResp<BookingReferenceHttpModels.ErrorContent>> itineraryFailure(
            ItineraryException exception
    ) {
        return switch (exception.error()) {
            case ITINERARY_NOT_FOUND, ITINERARY_DAY_NOT_FOUND, ITINERARY_ITEM_NOT_FOUND ->
                    failure(404, BookingReferenceError.REFERENCE_DAY_NOT_FOUND, "行程或日程日不存在");
            case VERSION_CONFLICT -> failure(409, BookingReferenceError.IDEMPOTENCY_CONFLICT, "行程已被更新，请重新加载");
            case IDEMPOTENCY_CONFLICT -> failure(409, BookingReferenceError.IDEMPOTENCY_CONFLICT, "预订确认命令冲突");
            default -> failure(400, BookingReferenceError.INVALID_REFERENCE, "预订参考请求无效");
        };
    }

    @ExceptionHandler(IdentityException.class)
    public ResponseEntity<CommonResp<BookingReferenceHttpModels.ErrorContent>> unauthenticated() {
        return failure(401, null, "请先登录");
    }

    @ExceptionHandler({
            HttpMessageNotReadableException.class,
            MethodArgumentTypeMismatchException.class,
            IllegalArgumentException.class,
            NullPointerException.class
    })
    public ResponseEntity<CommonResp<BookingReferenceHttpModels.ErrorContent>> invalidRequest() {
        return failure(400, BookingReferenceError.INVALID_REFERENCE, "请求参数不正确");
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<CommonResp<BookingReferenceHttpModels.ErrorContent>> unexpected(Exception exception) {
        log.error("预订参考请求失败 type={}", exception.getClass().getSimpleName());
        return failure(500, null, "预订参考服务暂时不可用，请稍后重试");
    }

    private static ResponseEntity<CommonResp<BookingReferenceHttpModels.ErrorContent>> failure(
            int status,
            BookingReferenceError error,
            String message
    ) {
        CommonResp<BookingReferenceHttpModels.ErrorContent> response = new CommonResp<>(
                error == null ? null : new BookingReferenceHttpModels.ErrorContent(error.name())
        );
        response.setSuccess(false);
        response.setMessage(message);
        return ResponseEntity.status(status).header(HttpHeaders.CACHE_CONTROL, "no-store").body(response);
    }

    private static String safeMessage(BookingReferenceError error) {
        return switch (error) {
            case INVALID_SEARCH_QUERY -> "预订检索条件无效";
            case INVALID_REFERENCE -> "预订参考信息无效";
            case INVALID_CANDIDATE_TOKEN -> "预订候选无效";
            case REFERENCE_DAY_NOT_FOUND -> "行程或日程日不存在";
            case PROVIDER_UNAVAILABLE -> "预订参考服务暂不可用";
            case IDEMPOTENCY_CONFLICT -> "预订确认命令冲突";
        };
    }
}
