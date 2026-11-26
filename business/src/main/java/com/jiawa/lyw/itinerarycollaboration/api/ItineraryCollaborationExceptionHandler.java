package com.jiawa.lyw.itinerarycollaboration.api;

import com.jiawa.lyw.identity.domain.IdentityException;
import com.jiawa.lyw.itinerary.domain.ItineraryException;
import com.jiawa.lyw.itinerarycollaboration.domain.CollaborationError;
import com.jiawa.lyw.itinerarycollaboration.domain.CollaborationException;
import com.jiawa.lyw.resp.CommonResp;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

@Order(Ordered.HIGHEST_PRECEDENCE)
@RestControllerAdvice(assignableTypes = ItineraryCollaborationController.class)
public class ItineraryCollaborationExceptionHandler {
    @ExceptionHandler(CollaborationException.class)
    public ResponseEntity<CommonResp<ItineraryCollaborationHttpModels.ErrorContent>> collaborationFailure(
            CollaborationException exception
    ) {
        int status = switch (exception.error()) {
            case OWNER_OPERATION_REQUIRED -> 403;
            case INVITATION_NOT_FOUND, NOTIFICATION_NOT_FOUND -> 404;
            case IDEMPOTENCY_CONFLICT -> 409;
            default -> 400;
        };
        return failure(status, exception.error().name(), safeMessage(exception.error()));
    }

    @ExceptionHandler(IdentityException.class)
    public ResponseEntity<CommonResp<ItineraryCollaborationHttpModels.ErrorContent>> unauthenticated() {
        return failure(401, null, "请先登录");
    }

    @ExceptionHandler(ItineraryException.class)
    public ResponseEntity<CommonResp<ItineraryCollaborationHttpModels.ErrorContent>> itineraryFailure() {
        return failure(404, null, "行程不存在");
    }

    @ExceptionHandler({
            MethodArgumentNotValidException.class,
            HttpMessageNotReadableException.class,
            MethodArgumentTypeMismatchException.class,
            NullPointerException.class
    })
    public ResponseEntity<CommonResp<ItineraryCollaborationHttpModels.ErrorContent>> invalidRequest() {
        return failure(400, "INVALID_REQUEST", "请求参数不正确");
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<CommonResp<ItineraryCollaborationHttpModels.ErrorContent>> unexpectedFailure() {
        return failure(500, null, "行程协作服务暂时不可用，请稍后重试");
    }

    private static ResponseEntity<CommonResp<ItineraryCollaborationHttpModels.ErrorContent>> failure(
            int status,
            String errorCode,
            String message
    ) {
        CommonResp<ItineraryCollaborationHttpModels.ErrorContent> response = new CommonResp<>(
                errorCode == null ? null : new ItineraryCollaborationHttpModels.ErrorContent(errorCode)
        );
        response.setSuccess(false);
        response.setMessage(message);
        return ResponseEntity.status(status).header(HttpHeaders.CACHE_CONTROL, "no-store").body(response);
    }

    private static String safeMessage(CollaborationError error) {
        return switch (error) {
            case OWNER_OPERATION_REQUIRED -> "只有行程负责人可以执行此操作";
            case INVITATION_NOT_FOUND -> "邀请不存在";
            case NOTIFICATION_NOT_FOUND -> "通知不存在";
            case INVITEE_NOT_ELIGIBLE -> "受邀会员不可用";
            case MEMBER_ALREADY_ACTIVE -> "会员已是行程成员";
            case MEMBER_NOT_ACTIVE, TRANSFER_TARGET_NOT_ACTIVE -> "目标会员尚未接受邀请";
            case IDEMPOTENCY_CONFLICT -> "命令已被其他请求使用";
            default -> "行程协作请求无效";
        };
    }
}
